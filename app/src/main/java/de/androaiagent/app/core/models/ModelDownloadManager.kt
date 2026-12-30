package de.androaiagent.app.core.models

import android.content.Context
import android.net.Uri
import android.os.StatFs
import de.androaiagent.app.core.security.FileSandbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

data class DownloadProgress(
    val active: Boolean = false,
    val statusText: String = "",
    val displayName: String = "",
    val filename: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedMBps: Double = 0.0,
    val etaSeconds: Long = 0L,
    val error: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * Resumable HTTPS GGUF downloader with strict HF redirect validation,
 * Accept-Encoding: identity + X-Linked-Size / Content-Range size resolution,
 * HTTP Range resume (.part -> atomic rename), free-space check, and SAF import.
 */
class ModelDownloadManager(
    private val context: Context,
    private val workspaceRoot: File
) {
    val modelsDir: File = File(workspaceRoot, "models").apply { mkdirs() }
    private val _progress = MutableStateFlow(DownloadProgress())
    val progress: StateFlow<DownloadProgress> = _progress.asStateFlow()
    private val cancelled = AtomicBoolean(false)

    private data class ResolvedConnection(
        val conn: HttpURLConnection,
        val linkedSize: Long
    )

    fun cancelActiveDownload() {
        cancelled.set(true)
    }

    fun availableStorageBytes(): Long {
        return runCatching {
            val stat = StatFs(modelsDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    suspend fun downloadGguf(
        repoId: String,
        filename: String,
        displayName: String,
        hfToken: String = "",
        expectedSizeBytes: Long = 0L,
        onProgressNotify: ((DownloadProgress) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        cancelled.set(false)
        val cleanName = filename.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val finalFile = FileSandbox.resolveSafe(workspaceRoot, "models/$cleanName")
        val partFile = FileSandbox.resolveSafe(workspaceRoot, "models/$cleanName.part")

        if (finalFile.exists() && finalFile.length() > 1024 * 1024) {
            return@withContext finalFile
        }

        val initialUrl = HuggingFaceHub.resolveDownloadUrl(repoId, filename)
        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        _progress.value = DownloadProgress(
            active = true,
            statusText = "Verbinde mit Hugging Face…",
            displayName = displayName,
            filename = cleanName,
            downloadedBytes = existingBytes,
            totalBytes = expectedSizeBytes
        )
        onProgressNotify?.invoke(_progress.value)

        try {
            val resolved = openValidatedConnection(initialUrl, hfToken, existingBytes)
            val conn = resolved.conn
            try {
                val status = conn.responseCode
                if (status == 416) {
                    partFile.delete()
                    existingBytes = 0L
                    conn.disconnect()
                    return@withContext downloadGguf(repoId, filename, displayName, hfToken, expectedSizeBytes, onProgressNotify)
                }
                if (status !in setOf(200, 206)) {
                    val hint = if (status == 401 || status == 403) " (HF Token erforderlich oder Repo-Pfad ungültig)" else ""
                    error("Download HTTP $status$hint")
                }

                val isResuming = (status == 206 && existingBytes > 0L)
                if (!isResuming) existingBytes = 0L

                val contentRangeTotal = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                val contentLen = conn.contentLengthLong
                val totalBytes = when {
                    contentRangeTotal > 0L -> contentRangeTotal
                    contentLen > 0L -> existingBytes + contentLen
                    resolved.linkedSize > 0L -> resolved.linkedSize
                    expectedSizeBytes > 0L -> expectedSizeBytes
                    else -> 0L
                }

                val free = availableStorageBytes()
                if (totalBytes > 0L && free > 0L && (totalBytes - existingBytes) + 256L * 1024 * 1024 > free) {
                    error("Nicht genügend Speicherplatz (benötigt ${(totalBytes / 1_073_741_824.0).let { String.format("%.1f", it) }} GB)")
                }

                var downloaded = existingBytes
                val startedMs = System.currentTimeMillis()
                var lastUiEmitMs = 0L
                var lastNotifEmitMs = 0L
                val buf = ByteArray(128 * 1024) // 128 KiB buffer for Wi-Fi 7 throughput on Xiaomi 14T Pro

                val startSnap = DownloadProgress(
                    active = true,
                    statusText = if (isResuming) "Setze fort…" else "Lädt herunter…",
                    displayName = displayName,
                    filename = cleanName,
                    downloadedBytes = downloaded,
                    totalBytes = totalBytes
                )
                _progress.value = startSnap
                onProgressNotify?.invoke(startSnap)

                conn.inputStream.use { input ->
                    FileOutputStream(partFile, isResuming).use { output ->
                        while (true) {
                            if (cancelled.get()) {
                                throw InterruptedException("Download pausiert (fortsetzbar)")
                            }
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUiEmitMs >= 200L) {
                                val elapsedSec = ((now - startedMs) / 1000.0).coerceAtLeast(0.15)
                                val bytesThisRun = (downloaded - existingBytes).coerceAtLeast(0L)
                                val mbps = (bytesThisRun / 1_048_576.0) / elapsedSec
                                val effectiveTotal = if (totalBytes >= downloaded) totalBytes else downloaded
                                val eta = if (effectiveTotal > downloaded && mbps > 0.05) {
                                    ((effectiveTotal - downloaded) / (mbps * 1_048_576.0)).toLong()
                                } else 0L
                                val snap = DownloadProgress(
                                    active = true,
                                    statusText = "Lädt herunter…",
                                    displayName = displayName,
                                    filename = cleanName,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedMBps = mbps,
                                    etaSeconds = eta
                                )
                                _progress.value = snap
                                lastUiEmitMs = now
                                if (now - lastNotifEmitMs >= 800L) {
                                    onProgressNotify?.invoke(snap)
                                    lastNotifEmitMs = now
                                }
                            }
                        }
                        output.flush()
                    }
                }

                _progress.value = _progress.value.copy(
                    statusText = "Prüfe GGUF-Header…",
                    downloadedBytes = downloaded,
                    totalBytes = if (totalBytes > 0L) totalBytes else downloaded
                )

                // Verify GGUF magic header ("GGUF") before atomic rename
                val magic = ByteArray(4)
                partFile.inputStream().use { it.read(magic) }
                if (String(magic, Charsets.US_ASCII) != "GGUF") {
                    partFile.delete()
                    error("Ungültige Datei (kein GGUF-Header — evtl. gated Repo oder Token nötig)")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                _progress.value = DownloadProgress(active = false)
                finalFile
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            _progress.value = DownloadProgress(active = false, error = e.message)
            throw e
        }
    }

    private fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return 0L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash + 1 >= header.length) return 0L
        return header.substring(slash + 1).trim().toLongOrNull() ?: 0L
    }

    private fun openValidatedConnection(startUrl: String, hfToken: String, rangeOffset: Long): ResolvedConnection {
        var currentUrl = startUrl
        var linkedSize = 0L
        for (hop in 0 until 6) {
            require(HuggingFaceUrlValidator.isAllowed(currentUrl)) {
                "Blocked redirect to untrusted host: $currentUrl"
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 45_000
                // Disable transparent gzip on Android so Content-Length is preserved for exact % progress
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "AndroAIAgent/2.0 (Android; Xiaomi14TPro)")
                // Only send HF Bearer token to huggingface.co itself, never leak to CDN redirect hosts
                if (hfToken.isNotBlank() && URL(currentUrl).host.endsWith("huggingface.co", true)) {
                    setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
                }
                if (rangeOffset > 0L) {
                    setRequestProperty("Range", "bytes=$rangeOffset-")
                }
            }
            val status = conn.responseCode
            val xLinked = conn.getHeaderField("X-Linked-Size")?.trim()?.toLongOrNull() ?: 0L
            if (xLinked > 0L) linkedSize = xLinked
            if (status in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location") ?: error("Redirect without Location")
                val resolved = URL(URL(currentUrl), loc).toString()
                conn.disconnect()
                currentUrl = resolved
                continue
            }
            return ResolvedConnection(conn, linkedSize)
        }
        error("Too many redirects while downloading model")
    }

    suspend fun importLocalGguf(uri: Uri, displayName: String): File = withContext(Dispatchers.IO) {
        val cleanName = displayName.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".gguf", true)) it else "$it.gguf" }
        val finalFile = FileSandbox.resolveSafe(workspaceRoot, "models/$cleanName")
        val partFile = FileSandbox.resolveSafe(workspaceRoot, "models/$cleanName.part")
        _progress.value = DownloadProgress(active = true, statusText = "Importiere lokal…", displayName = "Import $displayName", filename = cleanName)
        try {
            val buf = ByteArray(256 * 1024)
            var copied = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        output.write(buf, 0, n)
                        copied += n
                        _progress.value = _progress.value.copy(downloadedBytes = copied)
                    }
                }
            } ?: error("Cannot read selected file")

            val magic = ByteArray(4)
            partFile.inputStream().use { it.read(magic) }
            if (String(magic, Charsets.US_ASCII) != "GGUF") {
                partFile.delete()
                error("Selected file is not a valid GGUF model")
            }
            if (finalFile.exists()) finalFile.delete()
            partFile.renameTo(finalFile)
            _progress.value = DownloadProgress(active = false)
            finalFile
        } catch (e: Exception) {
            partFile.delete()
            _progress.value = DownloadProgress(active = false, error = e.message)
            throw e
        }
    }
}
