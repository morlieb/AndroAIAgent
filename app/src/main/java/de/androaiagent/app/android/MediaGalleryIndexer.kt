package de.androaiagent.app.android

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.location.Geocoder
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import de.androaiagent.app.data.MediaCatalogItem
import de.androaiagent.app.data.MediaCatalogRepository
import de.androaiagent.app.data.MediaVisualClassifier
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.round

data class GalleryScanSummary(
    val scannedImages: Int,
    val scannedVideos: Int,
    val skippedError: Int,
    val categories: Map<String, Int>
)

/**
 * Pure-Android MediaStore + ExifInterface + FaceDetector + MediaMetadataRetriever gallery indexer.
 * Zero native .so dependencies -> 100% 16-KB page alignment compliant.
 * Never performs silent deletion: only exposes createSystemTrashPendingIntent() (30-day Android Trash).
 */
class MediaGalleryIndexer(private val context: Context) {

    private val geoCache = linkedMapOf<String, String>()

    fun hasGalleryPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasMediaLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun scanAndIndex(
        repo: MediaCatalogRepository,
        limit: Int = 60,
        mediaType: String = "all",
        sinceDays: Int = 0,
        analyzeVisual: Boolean = true
    ): GalleryScanSummary {
        var imgCount = 0
        var vidCount = 0
        var errors = 0
        val catCounts = linkedMapOf<String, Int>()
        val cutoffMs = if (sinceDays > 0) System.currentTimeMillis() - sinceDays * 86_400_000L else 0L
        val halfLimit = if (mediaType == "all") (limit.coerceIn(1, 250) * 3 / 4).coerceAtLeast(1) else limit.coerceIn(1, 250)
        val vidLimit = if (mediaType == "all") (limit.coerceIn(1, 250) - halfLimit).coerceAtLeast(1) else limit.coerceIn(1, 250)

        if (mediaType == "all" || mediaType == "image") {
            val (ok, err) = scanImages(repo, halfLimit, cutoffMs, analyzeVisual, catCounts)
            imgCount = ok
            errors += err
        }
        if (mediaType == "all" || mediaType == "video") {
            val (ok, err) = scanVideos(repo, vidLimit, cutoffMs, analyzeVisual, catCounts)
            vidCount = ok
            errors += err
        }
        return GalleryScanSummary(imgCount, vidCount, errors, catCounts)
    }

    private fun scanImages(
        repo: MediaCatalogRepository,
        limit: Int,
        cutoffMs: Long,
        analyzeVisual: Boolean,
        catCounts: MutableMap<String, Int>
    ): Pair<Int, Int> {
        var ok = 0
        var err = 0
        val proj = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED
        )
        val sel = if (cutoffMs > 0L) "${MediaStore.Images.Media.DATE_MODIFIED} >= ?" else null
        val selArgs = if (cutoffMs > 0L) arrayOf((cutoffMs / 1000L).toString()) else null
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                proj,
                sel,
                selArgs,
                "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_MODIFIED} DESC"
            )?.use { c ->
                while (c.moveToNext() && ok < limit) {
                    try {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty().ifBlank { "image_$id.jpg" }
                        val bucket = c.getString(2).orEmpty()
                        val relPath = c.getString(3).orEmpty()
                        val mime = c.getString(4).orEmpty()
                        val size = c.getLong(5)
                        val width = c.getInt(6)
                        val height = c.getInt(7)
                        val dateTaken = c.getLong(8).takeIf { it > 0L } ?: (c.getLong(9) * 1000L)
                        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

                        val exifUri = if (hasMediaLocationPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
                        } else uri

                        var camera = ""
                        var lat: Double? = null
                        var lon: Double? = null
                        runCatching {
                            context.contentResolver.openInputStream(exifUri)?.use { stream ->
                                val exif = ExifInterface(stream)
                                val make = exif.getAttribute(ExifInterface.TAG_MAKE).orEmpty().trim()
                                val model = exif.getAttribute(ExifInterface.TAG_MODEL).orEmpty().trim()
                                camera = listOf(make, model).filter { it.isNotEmpty() }.joinToString(" ").take(60)
                                exif.latLong?.let { ll ->
                                    if (ll.size == 2) {
                                        lat = ll[0]
                                        lon = ll[1]
                                    }
                                }
                            }
                        }

                        val locLabel = if (lat != null && lon != null) resolveLocation(lat!!, lon!!) else ""
                        var faceCount = 0
                        var sharpness = 0.0
                        var dhash = ""
                        var category = "Fotos"
                        var tags = listOf("foto")

                        if (analyzeVisual) {
                            val bmp = decodeSampledBitmap(uri, maxDim = 160)
                            if (bmp != null) {
                                try {
                                    val stats = analyzeBitmapFeatures(bmp)
                                    faceCount = stats.faceCount
                                    sharpness = stats.sharpness
                                    dhash = stats.dhash
                                    val cls = MediaVisualClassifier.classifyFromFeatures(
                                        isVideo = false,
                                        bucketName = bucket,
                                        mimeType = mime,
                                        width = if (width > 0) width else bmp.width,
                                        height = if (height > 0) height else bmp.height,
                                        faceCount = faceCount,
                                        avgLuma = stats.avgLuma,
                                        highLumaRatio = stats.highLumaRatio,
                                        avgSat = stats.avgSat,
                                        skyBlueRatio = stats.skyBlueRatio,
                                        greenRatio = stats.greenRatio,
                                        warmRatio = stats.warmRatio,
                                        sharpness = sharpness
                                    )
                                    category = cls.first
                                    tags = cls.second
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }

                        repo.upsert(
                            MediaCatalogItem(
                                mediaId = id,
                                contentUri = uri.toString(),
                                mediaType = "image",
                                displayName = name,
                                bucketName = bucket,
                                relativePath = relPath,
                                mimeType = mime,
                                sizeBytes = size,
                                width = width,
                                height = height,
                                durationMs = 0L,
                                dateTakenMs = dateTaken,
                                cameraModel = camera,
                                gpsLat = lat,
                                gpsLon = lon,
                                locationLabel = locLabel,
                                faceCount = faceCount,
                                sharpness = sharpness,
                                dhash = dhash,
                                category = category,
                                tags = tags.joinToString(", "),
                                indexedAtMs = System.currentTimeMillis()
                            )
                        )
                        catCounts[category] = (catCounts[category] ?: 0) + 1
                        ok++
                    } catch (_: Exception) {
                        err++
                    }
                }
            }
        }
        return ok to err
    }

    private fun scanVideos(
        repo: MediaCatalogRepository,
        limit: Int,
        cutoffMs: Long,
        analyzeVisual: Boolean,
        catCounts: MutableMap<String, Int>
    ): Pair<Int, Int> {
        var ok = 0
        var err = 0
        val proj = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.RELATIVE_PATH,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_TAKEN,
            MediaStore.Video.Media.DATE_MODIFIED
        )
        val sel = if (cutoffMs > 0L) "${MediaStore.Video.Media.DATE_MODIFIED} >= ?" else null
        val selArgs = if (cutoffMs > 0L) arrayOf((cutoffMs / 1000L).toString()) else null
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                proj,
                sel,
                selArgs,
                "${MediaStore.Video.Media.DATE_TAKEN} DESC, ${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            )?.use { c ->
                while (c.moveToNext() && ok < limit) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty().ifBlank { "video_$id.mp4" }
                        val bucket = c.getString(2).orEmpty()
                        val relPath = c.getString(3).orEmpty()
                        val mime = c.getString(4).orEmpty()
                        val size = c.getLong(5)
                        var width = c.getInt(6)
                        var height = c.getInt(7)
                        var duration = c.getLong(8)
                        val dateTaken = c.getLong(9).takeIf { it > 0L } ?: (c.getLong(10) * 1000L)
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)

                        var lat: Double? = null
                        var lon: Double? = null
                        var faceCount = 0
                        var sharpness = 0.0
                        var dhash = ""
                        var category = "Videos"
                        var tags = listOf("video")

                        runCatching {
                            retriever.setDataSource(context, uri)
                            if (duration <= 0L) {
                                duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                            }
                            if (width <= 0) width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                            if (height <= 0) height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                            val isoLoc = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                            MediaVisualClassifier.parseIso6709Location(isoLoc)?.let { (la, lo) ->
                                lat = la
                                lon = lo
                            }
                            if (analyzeVisual) {
                                val frame = retriever.getFrameAtTime(minOf(1_000_000L, duration * 500L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                if (frame != null) {
                                    val scaled = scaleBitmap(frame, 160)
                                    if (scaled !== frame) frame.recycle()
                                    try {
                                        val stats = analyzeBitmapFeatures(scaled)
                                        faceCount = stats.faceCount
                                        sharpness = stats.sharpness
                                        dhash = stats.dhash
                                        val cls = MediaVisualClassifier.classifyFromFeatures(
                                            isVideo = true,
                                            bucketName = bucket,
                                            mimeType = mime,
                                            width = width,
                                            height = height,
                                            faceCount = faceCount,
                                            avgLuma = stats.avgLuma,
                                            highLumaRatio = stats.highLumaRatio,
                                            avgSat = stats.avgSat,
                                            skyBlueRatio = stats.skyBlueRatio,
                                            greenRatio = stats.greenRatio,
                                            warmRatio = stats.warmRatio,
                                            sharpness = sharpness
                                        )
                                        category = cls.first
                                        tags = cls.second
                                    } finally {
                                        scaled.recycle()
                                    }
                                }
                            }
                        }

                        val locLabel = if (lat != null && lon != null) resolveLocation(lat!!, lon!!) else ""
                        repo.upsert(
                            MediaCatalogItem(
                                mediaId = id,
                                contentUri = uri.toString(),
                                mediaType = "video",
                                displayName = name,
                                bucketName = bucket,
                                relativePath = relPath,
                                mimeType = mime,
                                sizeBytes = size,
                                width = width,
                                height = height,
                                durationMs = duration,
                                dateTakenMs = dateTaken,
                                cameraModel = "",
                                gpsLat = lat,
                                gpsLon = lon,
                                locationLabel = locLabel,
                                faceCount = faceCount,
                                sharpness = sharpness,
                                dhash = dhash,
                                category = category,
                                tags = tags.joinToString(", "),
                                indexedAtMs = System.currentTimeMillis()
                            )
                        )
                        catCounts[category] = (catCounts[category] ?: 0) + 1
                        ok++
                    } catch (_: Exception) {
                        err++
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }
        }
        return ok to err
    }

    private data class VisualStats(
        val faceCount: Int,
        val avgLuma: Float,
        val highLumaRatio: Float,
        val avgSat: Float,
        val skyBlueRatio: Float,
        val greenRatio: Float,
        val warmRatio: Float,
        val sharpness: Double,
        val dhash: String
    )

    private fun analyzeBitmapFeatures(rawBmp: Bitmap): VisualStats {
        val w = rawBmp.width.coerceAtLeast(1)
        val h = rawBmp.height.coerceAtLeast(1)
        val total = (w * h).toFloat()
        val pixels = IntArray(w * h)
        rawBmp.getPixels(pixels, 0, w, 0, 0, w, h)

        var lumaSum = 0f
        var highLuma = 0
        var satSum = 0f
        var skyBlue = 0
        var green = 0
        var warm = 0
        val hsv = FloatArray(3)
        val luma = FloatArray(w * h)

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            val y = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            luma[i] = y
            lumaSum += y
            if (y >= 0.78f) highLuma++
            Color.RGBToHSV(r, g, b, hsv)
            satSum += hsv[1]
            val hue = hsv[0]
            if (hsv[1] >= 0.22f && hue in 190f..255f && y >= 0.35f) skyBlue++
            if (hsv[1] >= 0.18f && hue in 65f..165f) green++
            if (hsv[1] >= 0.25f && (hue <= 48f || hue >= 330f)) warm++
        }

        // Laplacian variance for blur/sharpness estimation
        var lapSum = 0.0
        var lapSqSum = 0.0
        var lapCount = 0
        if (w >= 3 && h >= 3) {
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val v = (4f * luma[row + x] - luma[row + x - 1] - luma[row + x + 1] - luma[row - w + x] - luma[row + w + x]) * 255f
                    lapSum += v
                    lapSqSum += v * v
                    lapCount++
                }
            }
        }
        val sharpness = if (lapCount > 0) {
            val mean = lapSum / lapCount
            (lapSqSum / lapCount) - (mean * mean)
        } else 0.0

        // 9x8 downsampled luma for dHash
        val small = Bitmap.createScaledBitmap(rawBmp, 9, 8, true)
        val sPixels = IntArray(72)
        small.getPixels(sPixels, 0, 9, 0, 0, 9, 8)
        if (small !== rawBmp) small.recycle()
        val luma9x8 = FloatArray(72) { idx ->
            val p = sPixels[idx]
            0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
        }
        val dhash = MediaVisualClassifier.computeDHashFromLuma(luma9x8)

        // Face detection requires RGB_565 and even width
        var faceCount = 0
        runCatching {
            val evenW = if (w % 2 == 0) w else (w - 1).coerceAtLeast(2)
            val rgb565 = rawBmp.copy(Bitmap.Config.RGB_565, false)
            val faceBmp = if (rgb565.width != evenW) Bitmap.createBitmap(rgb565, 0, 0, evenW, h) else rgb565
            try {
                val faces = arrayOfNulls<FaceDetector.Face>(5)
                faceCount = FaceDetector(faceBmp.width, faceBmp.height, 5).findFaces(faceBmp, faces)
            } finally {
                if (faceBmp !== rgb565) faceBmp.recycle()
                rgb565.recycle()
            }
        }

        return VisualStats(
            faceCount = faceCount,
            avgLuma = lumaSum / total,
            highLumaRatio = highLuma / total,
            avgSat = satSum / total,
            skyBlueRatio = skyBlue / total,
            greenRatio = green / total,
            warmRatio = warm / total,
            sharpness = sharpness,
            dhash = dhash
        )
    }

    fun encodeThumbnailBase64(contentUri: String, isVideo: Boolean, maxDim: Int = 768): String? {
        val uri = runCatching { Uri.parse(contentUri) }.getOrNull() ?: return null
        val bmp = if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {
                    val s = scaleBitmap(it, maxDim)
                    if (s !== it) it.recycle()
                    s
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            decodeSampledBitmap(uri, maxDim)
        } ?: return null

        return try {
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Non-destructive copy into Scoped Storage album folder (Pictures|Movies/AndroAIAgent/<Album>).
     * Original media file is NEVER modified or deleted.
     */
    fun copyMediaToAlbumFolder(item: MediaCatalogItem, safeAlbumName: String): Pair<Boolean, String> {
        val isVideo = item.mediaType == "video"
        val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relPath = if (isVideo) "Movies/AndroAIAgent/$safeAlbumName" else "Pictures/AndroAIAgent/$safeAlbumName"
        val srcUri = runCatching { Uri.parse(item.contentUri) }.getOrNull() ?: return false to "Ungültige URI."
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType.ifBlank { if (isVideo) "video/mp4" else "image/jpeg" })
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val destUri = context.contentResolver.insert(collection, cv) ?: return false to "Konnte Ziel-Datei nicht anlegen."
        return try {
            context.contentResolver.openInputStream(srcUri)?.use { input ->
                context.contentResolver.openOutputStream(destUri)?.use { output ->
                    input.copyTo(output)
                } ?: return false to "Ausgabe-Stream fehlgeschlagen."
            } ?: return false to "Quell-Stream nicht lesbar."
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(destUri, done, null, null)
            }
            true to "Kopie erstellt unter $relPath/${item.displayName} (Original unberührt)."
        } catch (e: Exception) {
            runCatching { context.contentResolver.delete(destUri, null, null) }
            false to "Kopieren fehlgeschlagen: ${e.message}"
        }
    }

    /**
     * Layer 5 of the Anti-Delete Fortress: delegates to Android's native 30-day Trash dialog.
     * Returns null on API < 30 so silent permanent delete is NEVER possible.
     */
    fun createSystemTrashPendingIntent(uris: List<Uri>): PendingIntent? {
        if (uris.isEmpty()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { MediaStore.createTrashRequest(context.contentResolver, uris, true) }.getOrNull()
        } else {
            null
        }
    }

    private fun resolveLocation(lat: Double, lon: Double): String {
        val key = "${round(lat * 50.0) / 50.0},${round(lon * 50.0) / 50.0}"
        geoCache[key]?.let { return it }
        if (!Geocoder.isPresent()) return ""
        val label = runCatching {
            @Suppress("DEPRECATION")
            val hits = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
            val a = hits?.firstOrNull()
            listOfNotNull(a?.locality ?: a?.subAdminArea, a?.countryName)
                .filter { it.isNotBlank() }
                .joinToString(", ")
                .take(80)
        }.getOrDefault("")
        if (label.isNotBlank()) geoCache[key] = label
        return label
    }

    private fun decodeSampledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while ((bounds.outWidth / sample) > maxDim * 2 || (bounds.outHeight / sample) > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null
            val scaled = scaleBitmap(decoded, maxDim)
            if (scaled !== decoded) decoded.recycle()
            scaled
        }.getOrNull()
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= maxDim) return src
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val nw = (src.width * ratio).toInt().coerceAtLeast(1)
        val nh = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }
}
