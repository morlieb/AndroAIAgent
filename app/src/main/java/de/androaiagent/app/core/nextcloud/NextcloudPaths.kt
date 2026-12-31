package de.androaiagent.app.core.nextcloud

import de.androaiagent.app.data.MediaCatalogItem
import org.json.JSONObject
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Pure, Android-free Nextcloud path / metadata helpers (unit-testable). */

data class RemoteFileEntry(
    val href: String,
    val displayName: String,
    val isCollection: Boolean,
    val contentLength: Long? = null,
    val lastModified: String? = null
)

object NextcloudPaths {

    fun normalizeServerUrl(raw: String): String =
        raw.trim().trimEnd('/').ifBlank { "" }

    fun isValidServerUrl(raw: String): Boolean {
        val u = normalizeServerUrl(raw)
        return (u.startsWith("https://") || u.startsWith("http://")) && u.contains('.')
    }

    /** Date folder for sorting: <base>/<yyyy>/<MM>/<category|album|unclassified> */
    fun remoteFolder(
        basePath: String,
        item: MediaCatalogItem,
        sortBy: String = "category",
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val dt = Instant.ofEpochMilli(if (item.dateTakenMs > 0L) item.dateTakenMs else nowMs)
            .atZone(ZoneId.systemDefault())
        val year = dt.format(DateTimeFormatter.ofPattern("yyyy"))
        val month = dt.format(DateTimeFormatter.ofPattern("MM"))
        val group = when (sortBy.lowercase()) {
            "album" -> item.customAlbum.ifBlank { item.category.ifBlank { "unclassified" } }
            "date" -> "all"
            else -> item.category.ifBlank { item.customAlbum.ifBlank { "unclassified" } }
        }
        val safeBase = basePath.trim().trim('/').ifBlank { "AndroAIAgent" }
        val safeGroup = sanitizeSegment(group)
        return "$safeBase/$year/$month/$safeGroup"
    }

    /**
     * Recognizable, collision-proof remote file name:
     * `2026-12-31_143022_IMG_1234_a1b2c3d4.jpg` (date + original stem + MD5 prefix).
     */
    fun recognizableFilename(item: MediaCatalogItem, md5Hex: String): String {
        val dt = Instant.ofEpochMilli(if (item.dateTakenMs > 0L) item.dateTakenMs else System.currentTimeMillis())
            .atZone(ZoneId.systemDefault())
        val stamp = dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"))
        val stem = item.displayName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40)
        val ext = item.displayName.substringAfterLast('.', "").lowercase()
        val suffix = md5Hex.take(8).ifBlank { item.mediaId.toString(16) }
        return buildString {
            append(stamp)
            if (stem.isNotBlank()) append("_").append(stem)
            append("_").append(suffix)
            if (ext.isNotBlank()) append(".").append(ext)
        }
    }

    fun sanitizeSegment(segment: String): String =
        segment.trim().replace(Regex("[^A-Za-z0-9 _-]+"), "_").trim().replace(" ", "_").take(48)
            .ifBlank { "unclassified" }

    fun davUrl(serverUrl: String, username: String, remotePath: String): String {
        val base = normalizeServerUrl(serverUrl)
        val encoded = remotePath.trim().trim('/').split('/').filter { it.isNotBlank() }
            .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "$base/remote.php/dav/files/${URLEncoder.encode(username, "UTF-8")}/$encoded"
    }

    /** Precise analysis sidecar shipped next to every uploaded image (`<image>.json`). */
    fun sidecarJson(
        item: MediaCatalogItem,
        remotePath: String,
        md5Hex: String,
        sizeBytes: Long,
        uploadedAtMs: Long = System.currentTimeMillis()
    ): String {
        return JSONObject().apply {
            put("source", "AndroAIAgent")
            put("uploaded_at_ms", uploadedAtMs)
            put("remote_path", remotePath)
            put("media_id", item.mediaId)
            put("display_name", item.displayName)
            put("mime_type", item.mimeType)
            put("size_bytes", sizeBytes)
            put("md5", md5Hex)
            put("date_taken_ms", item.dateTakenMs)
            put("width", item.width)
            put("height", item.height)
            put("camera_model", item.cameraModel)
            put("gps_lat", if (item.gpsLat != null) item.gpsLat else JSONObject.NULL)
            put("gps_lon", if (item.gpsLon != null) item.gpsLon else JSONObject.NULL)
            put("location_label", item.locationLabel)
            put("face_count", item.faceCount)
            put("sharpness", item.sharpness)
            put("dhash", item.dhash)
            put("category", item.category)
            put("tags", item.tags)
            put("ai_summary", item.aiSummary)
            put("custom_album", item.customAlbum)
            put("vision_analyzed", item.visionAnalyzed)
        }.toString(2)
    }

    fun md5Hex(stream: InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(8192)
        while (true) {
            val n = stream.read(buffer)
            if (n <= 0) break
            digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Minimal PROPFIND (Depth 1) parser: extracts href, displayname, collection
     * flag and content-length per <D:response>. Namespace-agnostic (matches local
     * and d: prefixes) and tolerant of entity-encoded hrefs.
     */
    fun parsePropfind(xml: String): List<RemoteFileEntry> {
        val responses = Regex("<[^>]*response>(.*?)</[^>]*response>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[1] }.toList()
        return responses.mapNotNull { block ->
            val href = Regex("<[^>]*href>(.*?)</[^>]*href>", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.trim()?.replace("&amp;", "&") ?: return@mapNotNull null
            val displayName = Regex("<[^>]*displayname>(.*?)</[^>]*displayname>", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.trim().orEmpty()
            val isCollection = Regex("<[^>]*resourcetype>\\s*<[^>]*collection", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(block)
            val length = Regex("<[^>]*getcontentlength>(\\d+)</[^>]*getcontentlength>", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.toLongOrNull()
            RemoteFileEntry(href, displayName, isCollection, length)
        }
    }

    /** Strip the leading server prefix from a DAV href, returning the remote path. */
    fun hrefToRemotePath(href: String, serverUrl: String, username: String): String {
        val marker = "/remote.php/dav/files/${encode(username)}/"
        val decoded = URLDecoder.decode(href, "UTF-8").replace("%20", " ")
        val idx = decoded.indexOf(marker)
        return if (idx >= 0) decoded.substring(idx + marker.length).trim('/') else href
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
