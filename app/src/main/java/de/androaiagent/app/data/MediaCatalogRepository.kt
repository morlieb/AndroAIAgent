package de.androaiagent.app.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlin.math.abs

data class MediaCatalogItem(
    val mediaId: Long,
    val contentUri: String,
    val mediaType: String, // "image" | "video"
    val displayName: String,
    val bucketName: String = "",
    val relativePath: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val dateTakenMs: Long = 0L,
    val cameraModel: String = "",
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val locationLabel: String = "",
    val faceCount: Int = 0,
    val sharpness: Double = 0.0,
    val dhash: String = "",
    val category: String = "",
    val tags: String = "",
    val aiSummary: String = "",
    val customAlbum: String = "",
    val visionAnalyzed: Boolean = false,
    val indexedAtMs: Long = System.currentTimeMillis()
)

data class MediaCatalogStats(
    val totalCount: Int = 0,
    val imageCount: Int = 0,
    val videoCount: Int = 0,
    val visionCount: Int = 0,
    val albumCount: Int = 0,
    val categoryCounts: Map<String, Int> = emptyMap()
)

/**
 * Pure-Kotlin perceptual hashing, ISO-6709 GPS parsing, album sanitization,
 * and offline visual heuristic classification (100% JVM-testable).
 */
object MediaVisualClassifier {

    /** Computes a 64-bit difference hash (16 hex chars) from a 9x8 grayscale luma array. */
    fun computeDHashFromLuma(luma9x8: FloatArray): String {
        if (luma9x8.size < 72) return ""
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val rowOffset = y * 9
            for (x in 0 until 8) {
                if (luma9x8[rowOffset + x] > luma9x8[rowOffset + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return java.lang.Long.toUnsignedString(hash, 16).padStart(16, '0')
    }

    fun hammingDistanceHex(hexA: String, hexB: String): Int {
        if (hexA.length != 16 || hexB.length != 16) return 64
        val a = runCatching { java.lang.Long.parseUnsignedLong(hexA, 16) }.getOrNull() ?: return 64
        val b = runCatching { java.lang.Long.parseUnsignedLong(hexB, 16) }.getOrNull() ?: return 64
        return java.lang.Long.bitCount(a xor b)
    }

    private val iso6709Regex = Regex("^([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)")

    fun parseIso6709Location(raw: String?): Pair<Double, Double>? {
        val s = raw?.trim()?.trimEnd('/') ?: return null
        val m = iso6709Regex.find(s) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (abs(lat) > 90.0 || abs(lon) > 180.0 || (lat == 0.0 && lon == 0.0)) return null
        return lat to lon
    }

    fun sanitizeAlbumName(raw: String): String {
        val cleaned = raw
            .replace("..", "")
            .replace('/', '_')
            .replace('\\', '_')
            .replace(Regex("[\\p{Cntrl}:*?\"<>|]"), "")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '_', '.', '-')
            .take(48)
        return cleaned.ifBlank { "Sortiert" }
    }

    fun classifyFromFeatures(
        isVideo: Boolean,
        bucketName: String,
        mimeType: String,
        width: Int,
        height: Int,
        faceCount: Int,
        avgLuma: Float,
        highLumaRatio: Float,
        avgSat: Float,
        skyBlueRatio: Float,
        greenRatio: Float,
        warmRatio: Float,
        sharpness: Double
    ): Pair<String, List<String>> {
        val bLower = bucketName.lowercase()
        val tags = linkedSetOf<String>()
        if (isVideo) tags.add("video") else tags.add("foto")
        if (faceCount > 0) tags.add(if (faceCount == 1) "portrait" else "gruppe")
        if (sharpness > 0.0 && sharpness < 35.0) tags.add("unscharf")
        if (mimeType.contains("png", true)) tags.add("png")

        val isScreenshot = !isVideo && (
            "screenshot" in bLower || "bildschirm" in bLower || "screen" in bLower
        )
        if (isScreenshot) {
            tags.add("screenshot")
            return "Screenshots" to tags.toList()
        }

        val isPanorama = !isVideo && width > 0 && height > 0 && (width.toFloat() / height.toFloat()) >= 2.2f
        if (isPanorama) {
            tags.add("panorama")
            return "Panorama" to tags.toList()
        }

        val isDocument = !isVideo && highLumaRatio >= 0.45f && avgSat <= 0.16f && avgLuma >= 0.62f
        if (isDocument) {
            tags.add("dokument")
            tags.add("text")
            return "Dokumente & Belege" to tags.toList()
        }

        if (faceCount >= 1) {
            tags.add("menschen")
            return "Personen & Porträts" to tags.toList()
        }

        if (avgLuma in 0.001f..0.24f) {
            tags.add("nacht")
            tags.add("dunkel")
            return "Nachtaufnahmen" to tags.toList()
        }

        if (skyBlueRatio >= 0.18f || greenRatio >= 0.24f) {
            if (skyBlueRatio >= 0.18f) tags.add("himmel")
            if (greenRatio >= 0.24f) tags.add("natur")
            return "Natur & Landschaft" to tags.toList()
        }

        if (warmRatio >= 0.30f && avgSat >= 0.30f) {
            tags.add("warm")
            tags.add("essen_oder_sonnenuntergang")
        }

        if (isVideo) return "Videos" to tags.toList()
        return "Fotos" to tags.toList()
    }
}

class MediaCatalogRepository(private val db: AgentDatabase) {

    fun upsert(item: MediaCatalogItem) {
        val wdb = db.writableDatabase
        // Preserve existing AI vision summary & custom album when re-scanning metadata
        val existing = getById(item.mediaId)
        val finalAlbum = item.customAlbum.ifBlank { existing?.customAlbum.orEmpty() }
        val finalVision = item.visionAnalyzed || (existing?.visionAnalyzed == true)
        val finalSummary = item.aiSummary.ifBlank { existing?.aiSummary.orEmpty() }
        val finalCategory = if (existing?.visionAnalyzed == true && !item.visionAnalyzed && existing.category.isNotBlank()) {
            existing.category
        } else item.category
        val finalTags = if (existing?.visionAnalyzed == true && !item.visionAnalyzed && existing.tags.isNotBlank()) {
            existing.tags
        } else item.tags

        val cv = ContentValues().apply {
            put("media_id", item.mediaId)
            put("content_uri", item.contentUri)
            put("media_type", item.mediaType)
            put("display_name", item.displayName)
            put("bucket_name", item.bucketName)
            put("relative_path", item.relativePath)
            put("mime_type", item.mimeType)
            put("size_bytes", item.sizeBytes)
            put("width", item.width)
            put("height", item.height)
            put("duration_ms", item.durationMs)
            put("date_taken_ms", item.dateTakenMs)
            put("camera_model", item.cameraModel)
            if (item.gpsLat != null) put("gps_lat", item.gpsLat) else putNull("gps_lat")
            if (item.gpsLon != null) put("gps_lon", item.gpsLon) else putNull("gps_lon")
            put("location_label", item.locationLabel)
            put("face_count", item.faceCount)
            put("sharpness", item.sharpness)
            put("dhash", item.dhash)
            put("category", finalCategory)
            put("tags", finalTags)
            put("ai_summary", finalSummary)
            put("custom_album", finalAlbum)
            put("vision_analyzed", if (finalVision) 1 else 0)
            put("indexed_at_ms", item.indexedAtMs)
        }
        wdb.insertWithOnConflict("media_catalog", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getById(mediaId: Long): MediaCatalogItem? {
        return db.readableDatabase.rawQuery(
            "SELECT * FROM media_catalog WHERE media_id = ?",
            arrayOf(mediaId.toString())
        ).use { c -> if (c.moveToFirst()) readRow(c) else null }
    }

    fun getByIds(ids: List<Long>): List<MediaCatalogItem> {
        if (ids.isEmpty()) return emptyList()
        val placeholders = ids.joinToString(",") { "?" }
        val args = ids.map { it.toString() }.toTypedArray()
        val out = mutableListOf<MediaCatalogItem>()
        db.readableDatabase.rawQuery(
            "SELECT * FROM media_catalog WHERE media_id IN ($placeholders) ORDER BY date_taken_ms DESC",
            args
        ).use { c ->
            while (c.moveToNext()) out.add(readRow(c))
        }
        return out
    }

    fun search(
        query: String = "",
        category: String = "",
        mediaType: String = "all",
        location: String = "",
        camera: String = "",
        album: String = "",
        dateFromMs: Long = 0L,
        dateToMs: Long = 0L,
        minFaces: Int = 0,
        onlyBlurry: Boolean = false,
        limit: Int = 25
    ): List<MediaCatalogItem> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (mediaType == "image" || mediaType == "video") {
            clauses.add("media_type = ?")
            args.add(mediaType)
        }
        if (category.isNotBlank()) {
            clauses.add("LOWER(category) LIKE ?")
            args.add("%${category.trim().lowercase()}%")
        }
        if (location.isNotBlank()) {
            clauses.add("LOWER(location_label) LIKE ?")
            args.add("%${location.trim().lowercase()}%")
        }
        if (camera.isNotBlank()) {
            clauses.add("LOWER(camera_model) LIKE ?")
            args.add("%${camera.trim().lowercase()}%")
        }
        if (album.isNotBlank()) {
            clauses.add("LOWER(custom_album) LIKE ?")
            args.add("%${album.trim().lowercase()}%")
        }
        if (dateFromMs > 0L) {
            clauses.add("date_taken_ms >= ?")
            args.add(dateFromMs.toString())
        }
        if (dateToMs > 0L) {
            clauses.add("date_taken_ms <= ?")
            args.add(dateToMs.toString())
        }
        if (minFaces > 0) {
            clauses.add("face_count >= ?")
            args.add(minFaces.toString())
        }
        if (onlyBlurry) {
            clauses.add("sharpness > 0 AND sharpness < 35.0")
        }
        if (query.isNotBlank()) {
            val q = "%${query.trim().lowercase()}%"
            clauses.add("(LOWER(display_name) LIKE ? OR LOWER(tags) LIKE ? OR LOWER(ai_summary) LIKE ? OR LOWER(category) LIKE ? OR LOWER(bucket_name) LIKE ? OR LOWER(location_label) LIKE ?)")
            repeat(6) { args.add(q) }
        }

        val where = if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")
        val sql = "SELECT * FROM media_catalog $where ORDER BY date_taken_ms DESC LIMIT ${limit.coerceIn(1, 100)}"
        val out = mutableListOf<MediaCatalogItem>()
        db.readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(readRow(c))
        }
        return out
    }

    fun listUnanalyzedVision(limit: Int = 5): List<MediaCatalogItem> {
        val out = mutableListOf<MediaCatalogItem>()
        db.readableDatabase.rawQuery(
            "SELECT * FROM media_catalog WHERE vision_analyzed = 0 ORDER BY date_taken_ms DESC LIMIT ${limit.coerceIn(1, 10)}",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(readRow(c))
        }
        return out
    }

    fun updateVisionResult(mediaId: Long, category: String, tags: String, aiSummary: String) {
        val cv = ContentValues().apply {
            if (category.isNotBlank()) put("category", category.trim().take(60))
            if (tags.isNotBlank()) put("tags", tags.trim().take(300))
            if (aiSummary.isNotBlank()) put("ai_summary", aiSummary.trim().take(500))
            put("vision_analyzed", 1)
        }
        db.writableDatabase.update("media_catalog", cv, "media_id = ?", arrayOf(mediaId.toString()))
    }

    fun assignAlbum(mediaIds: List<Long>, albumName: String, extraTags: String = ""): Int {
        val safeAlbum = MediaVisualClassifier.sanitizeAlbumName(albumName)
        var updated = 0
        val wdb = db.writableDatabase
        for (id in mediaIds) {
            val cur = getById(id) ?: continue
            val mergedTags = (cur.tags.split(',').map { it.trim() } + extraTags.split(',').map { it.trim() })
                .filter { it.isNotEmpty() }.distinct().joinToString(", ")
            val cv = ContentValues().apply {
                put("custom_album", safeAlbum)
                put("tags", mergedTags.take(300))
            }
            updated += wdb.update("media_catalog", cv, "media_id = ?", arrayOf(id.toString()))
        }
        return updated
    }

    fun removeIds(mediaIds: List<Long>): Int {
        if (mediaIds.isEmpty()) return 0
        val placeholders = mediaIds.joinToString(",") { "?" }
        return db.writableDatabase.delete("media_catalog", "media_id IN ($placeholders)", mediaIds.map { it.toString() }.toTypedArray())
    }

    fun findDuplicateGroups(maxHamming: Int = 6, limit: Int = 10): List<List<MediaCatalogItem>> {
        val all = mutableListOf<MediaCatalogItem>()
        db.readableDatabase.rawQuery(
            "SELECT * FROM media_catalog WHERE LENGTH(dhash) = 16 ORDER BY date_taken_ms DESC LIMIT 400",
            null
        ).use { c ->
            while (c.moveToNext()) all.add(readRow(c))
        }
        val used = mutableSetOf<Long>()
        val groups = mutableListOf<List<MediaCatalogItem>>()
        for (i in all.indices) {
            val base = all[i]
            if (base.mediaId in used) continue
            val cluster = mutableListOf(base)
            for (j in i + 1 until all.size) {
                val cand = all[j]
                if (cand.mediaId in used) continue
                if (MediaVisualClassifier.hammingDistanceHex(base.dhash, cand.dhash) <= maxHamming) {
                    cluster.add(cand)
                }
            }
            if (cluster.size >= 2) {
                cluster.forEach { used.add(it.mediaId) }
                groups.add(cluster)
                if (groups.size >= limit) break
            }
        }
        return groups
    }

    fun findBlurry(maxSharpness: Double = 35.0, limit: Int = 15): List<MediaCatalogItem> {
        val out = mutableListOf<MediaCatalogItem>()
        db.readableDatabase.rawQuery(
            "SELECT * FROM media_catalog WHERE media_type = 'image' AND sharpness > 0 AND sharpness <= ? ORDER BY sharpness ASC LIMIT ${limit.coerceIn(1, 50)}",
            arrayOf(maxSharpness.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(readRow(c))
        }
        return out
    }

    fun stats(): MediaCatalogStats {
        var total = 0
        var images = 0
        var videos = 0
        var vision = 0
        val albums = mutableSetOf<String>()
        val cats = linkedMapOf<String, Int>()
        db.readableDatabase.rawQuery(
            "SELECT media_type, category, custom_album, vision_analyzed FROM media_catalog",
            null
        ).use { c ->
            while (c.moveToNext()) {
                total++
                if (c.getString(0) == "video") videos++ else images++
                val cat = c.getString(1).orEmpty().ifBlank { "Sonstiges" }
                cats[cat] = (cats[cat] ?: 0) + 1
                val alb = c.getString(2).orEmpty()
                if (alb.isNotBlank()) albums.add(alb)
                if (c.getInt(3) == 1) vision++
            }
        }
        return MediaCatalogStats(total, images, videos, vision, albums.size, cats)
    }

    private fun readRow(c: Cursor): MediaCatalogItem {
        fun idx(col: String) = c.getColumnIndexOrThrow(col)
        val latIdx = idx("gps_lat")
        val lonIdx = idx("gps_lon")
        return MediaCatalogItem(
            mediaId = c.getLong(idx("media_id")),
            contentUri = c.getString(idx("content_uri")).orEmpty(),
            mediaType = c.getString(idx("media_type")).orEmpty(),
            displayName = c.getString(idx("display_name")).orEmpty(),
            bucketName = c.getString(idx("bucket_name")).orEmpty(),
            relativePath = c.getString(idx("relative_path")).orEmpty(),
            mimeType = c.getString(idx("mime_type")).orEmpty(),
            sizeBytes = c.getLong(idx("size_bytes")),
            width = c.getInt(idx("width")),
            height = c.getInt(idx("height")),
            durationMs = c.getLong(idx("duration_ms")),
            dateTakenMs = c.getLong(idx("date_taken_ms")),
            cameraModel = c.getString(idx("camera_model")).orEmpty(),
            gpsLat = if (c.isNull(latIdx)) null else c.getDouble(latIdx),
            gpsLon = if (c.isNull(lonIdx)) null else c.getDouble(lonIdx),
            locationLabel = c.getString(idx("location_label")).orEmpty(),
            faceCount = c.getInt(idx("face_count")),
            sharpness = c.getDouble(idx("sharpness")),
            dhash = c.getString(idx("dhash")).orEmpty(),
            category = c.getString(idx("category")).orEmpty(),
            tags = c.getString(idx("tags")).orEmpty(),
            aiSummary = c.getString(idx("ai_summary")).orEmpty(),
            customAlbum = c.getString(idx("custom_album")).orEmpty(),
            visionAnalyzed = c.getInt(idx("vision_analyzed")) == 1,
            indexedAtMs = c.getLong(idx("indexed_at_ms"))
        )
    }
}
