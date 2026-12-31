package de.androaiagent.app.core.nextcloud

import android.util.Base64
import de.androaiagent.app.core.security.NetworkFirewall
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class NextcloudConfig(
    val serverUrl: String,
    val username: String,
    val appPassword: String,
    val basePath: String = "AndroAIAgent"
)

data class NextcloudResult(val ok: Boolean, val message: String, val httpCode: Int = 0)

/**
 * Minimal, dependency-free Nextcloud WebDAV client (HttpURLConnection, Basic
 * Auth with an app password). Every request is passed through NetworkFirewall
 * first — the same guard used for all outbound agent HTTP.
 */
class NextcloudClient(private val config: NextcloudConfig, private val firewallMode: () -> Pair<de.androaiagent.app.core.security.NetworkMode, Boolean>) {

    private val propfindBody = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
  <d:prop>
    <d:displayname/><d:getcontentlength/><d:getlastmodified/><d:resourcetype/>
    <oc:fileid/><oc:size/>
  </d:prop>
</d:propfind>"""

    private fun guard(url: String): NextcloudResult? {
        val (mode, hasKey) = firewallMode()
        val verdict = NetworkFirewall.validate(url, mode, hasKey)
        if (!verdict.allowed) return NextcloudResult(false, "Firewall blockiert Nextcloud-Zugriff: ${verdict.reason}")
        return null
    }

    private fun authHeader(): String {
        val raw = "${config.username}:${config.appPassword}".toByteArray(Charsets.UTF_8)
        return "Basic ${Base64.encodeToString(raw, Base64.NO_WRAP)}"
    }

    private fun open(method: String, url: String): HttpURLConnection? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.setRequestProperty("Authorization", authHeader())
        conn.setRequestProperty("Depth", "0")
        conn.setRequestProperty("Accept", "application/xml, */*")
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        return conn
    }

    fun checkStatus(): NextcloudResult {
        if (config.serverUrl.isBlank() || config.username.isBlank() || config.appPassword.isBlank()) {
            return NextcloudResult(false, "Nextcloud nicht konfiguriert (Server, Nutzer, App-Passwort fehlen).")
        }
        if (!NextcloudPaths.isValidServerUrl(config.serverUrl)) {
            return NextcloudResult(false, "Ungültige Nextcloud-URL: '${config.serverUrl}'.")
        }
        val url = NextcloudPaths.davUrl(config.serverUrl, config.username, "")
        guard(url)?.let { return it }
        return try {
            val conn = open("PROPFIND", url) ?: return NextcloudResult(false, "Verbindung fehlgeschlagen.")
            conn.setRequestProperty("Depth", "0")
            conn.doInput = true
            conn.outputStream.use { it.write(propfindBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.inputStream?.use { it.readBytes() } ?: conn.errorStream?.use { it.readBytes() }
            if (code == 207) NextcloudResult(true, "Nextcloud erreichbar: ${config.serverUrl} (Nutzer '${config.username}')", code)
            else NextcloudResult(false, "Nextcloud antwortet mit HTTP $code — Zugangsdaten/App-Passwort prüfen.", code)
        } catch (e: Exception) {
            NextcloudResult(false, "Nextcloud nicht erreichbar: ${e.message}", 0)
        }
    }

    fun listRemote(remotePath: String): Pair<List<RemoteFileEntry>, NextcloudResult> {
        val url = NextcloudPaths.davUrl(config.serverUrl, config.username, remotePath)
        guard(url)?.let { return emptyList<RemoteFileEntry>() to it }
        return try {
            val conn = open("PROPFIND", url) ?: return emptyList<RemoteFileEntry>() to NextcloudResult(false, "Verbindung fehlgeschlagen.")
            conn.setRequestProperty("Depth", "1")
            conn.doInput = true
            conn.outputStream.use { it.write(propfindBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val xml = (conn.inputStream?.use { it.readBytes() } ?: conn.errorStream?.use { it.readBytes() }
                ?: ByteArray(0)).toString(Charsets.UTF_8)
            if (code == 207) {
                val entries = NextcloudPaths.parsePropfind(xml)
                    .map { it.copy(displayName = it.displayName.ifBlank { it.href.substringBefore('?').substringAfterLast('/') }) }
                entries to NextcloudResult(true, "${entries.size} Einträge in '/$remotePath'.", code)
            } else {
                emptyList<RemoteFileEntry>() to NextcloudResult(false, "PROPFIND HTTP $code für '/$remotePath'.", code)
            }
        } catch (e: Exception) {
            emptyList<RemoteFileEntry>() to NextcloudResult(false, "Listung fehlgeschlagen: ${e.message}", 0)
        }
    }

    /** Create every parent folder of [remotePath] (MKCOL chain; 405 = already exists). */
    fun ensureFolders(remotePath: String): NextcloudResult {
        val segments = remotePath.trim().trim('/').split('/').filter { it.isNotBlank() }
        var current = ""
        for (segment in segments) {
            current = if (current.isEmpty()) segment else "$current/$segment"
            val url = NextcloudPaths.davUrl(config.serverUrl, config.username, current)
            guard(url)?.let { return it }
            try {
                val conn = open("MKCOL", url) ?: return NextcloudResult(false, "MKCOL-Verbindung fehlgeschlagen für '$current'.")
                val code = conn.responseCode
                conn.errorStream?.use { it.readBytes() }
                if (code != 201 && code != 405) {
                    return NextcloudResult(false, "Ordner '$current' konnte nicht erstellt werden (HTTP $code).", code)
                }
            } catch (e: Exception) {
                return NextcloudResult(false, "Ordner '$current' fehlgeschlagen: ${e.message}", 0)
            }
        }
        return NextcloudResult(true, "Ordner bereit: /$remotePath")
    }

    fun uploadFile(remotePath: String, source: File, mimeType: String): NextcloudResult {
        val url = NextcloudPaths.davUrl(config.serverUrl, config.username, remotePath)
        guard(url)?.let { return it }
        return try {
            val conn = open("PUT", url) ?: return NextcloudResult(false, "PUT-Verbindung fehlgeschlagen.")
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", mimeType.ifBlank { "application/octet-stream" })
            conn.setRequestProperty("Content-Length", source.length().toString())
            source.inputStream().use { input -> conn.outputStream.use { output -> input.copyTo(output, bufferSize = 16 * 1024) } }
            val code = conn.responseCode
            conn.errorStream?.use { it.readBytes() }
            if (code == 201 || code == 204) NextcloudResult(true, "Hochgeladen: /$remotePath (${source.length()} Bytes)", code)
            else NextcloudResult(false, "Upload HTTP $code für '/$remotePath'.", code)
        } catch (e: Exception) {
            NextcloudResult(false, "Upload fehlgeschlagen: ${e.message}", 0)
        }
    }

    fun uploadText(remotePath: String, text: String, mimeType: String = "application/json"): NextcloudResult {
        val url = NextcloudPaths.davUrl(config.serverUrl, config.username, remotePath)
        guard(url)?.let { return it }
        return try {
            val bytes = text.toByteArray(Charsets.UTF_8)
            val conn = open("PUT", url) ?: return NextcloudResult(false, "PUT-Verbindung fehlgeschlagen.")
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", mimeType)
            conn.setRequestProperty("Content-Length", bytes.size.toString())
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            conn.errorStream?.use { it.readBytes() }
            if (code == 201 || code == 204) NextcloudResult(true, "Metadaten hochgeladen: /$remotePath", code)
            else NextcloudResult(false, "Metadaten-Upload HTTP $code.", code)
        } catch (e: Exception) {
            NextcloudResult(false, "Metadaten-Upload fehlgeschlagen: ${e.message}", 0)
        }
    }

    /** Download a remote file and return (size, MD5) — the authoritative verification. */
    fun downloadAndHash(remotePath: String): Pair<Long, String> {
        val url = NextcloudPaths.davUrl(config.serverUrl, config.username, remotePath)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Authorization", authHeader())
        conn.connectTimeout = 20_000
        conn.readTimeout = 120_000
        val digest = java.security.MessageDigest.getInstance("MD5")
        var total = 0L
        conn.inputStream.use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                digest.update(buffer, 0, n)
                total += n
            }
        }
        return total to digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun propfindOne(remotePath: String): Pair<RemoteFileEntry?, NextcloudResult> {
        val url = NextcloudPaths.davUrl(config.serverUrl, config.username, remotePath)
        guard(url)?.let { return null to it }
        return try {
            val conn = open("PROPFIND", url) ?: return null to NextcloudResult(false, "Verbindung fehlgeschlagen.")
            conn.setRequestProperty("Depth", "0")
            conn.doInput = true
            conn.outputStream.use { it.write(propfindBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val xml = (conn.inputStream?.use { it.readBytes() } ?: conn.errorStream?.use { it.readBytes() }
                ?: ByteArray(0)).toString(Charsets.UTF_8)
            if (code == 207) NextcloudPaths.parsePropfind(xml).firstOrNull() to NextcloudResult(true, "Gefunden: /$remotePath", code)
            else null to NextcloudResult(false, "PROPFIND HTTP $code für '/$remotePath'.", code)
        } catch (e: Exception) {
            null to NextcloudResult(false, "Prüfung fehlgeschlagen: ${e.message}", 0)
        }
    }

    companion object {
        fun fromSettings(serverUrl: String, username: String, appPassword: String, basePath: String): NextcloudConfig =
            NextcloudConfig(serverUrl.trim().trimEnd('/'), username.trim(), appPassword, basePath.ifBlank { "AndroAIAgent" })
    }
}
