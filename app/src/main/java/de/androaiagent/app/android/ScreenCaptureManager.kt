package de.androaiagent.app.android

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.File
import java.io.FileOutputStream

/**
 * MediaProjection screen capture: the user grants consent once via the system
 * prompt (from MainActivity); afterwards the agent can capture frames on
 * demand. Captures are downscaled to at most 1024 px wide so vision-model
 * token cost stays bounded. Without a granted session, capture() returns
 * null and tools tell the user to grant it in System → HyperOS.
 */
class ScreenCaptureManager(private val context: Context) {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var width = 0
    private var height = 0
    private val prefs = context.getSharedPreferences("androaiagent_screen_capture", Context.MODE_PRIVATE)

    val isActive: Boolean get() = projection != null && virtualDisplay != null

    /** True if consent was ever granted (survives process death — MediaProjection itself does not). */
    val wasGranted: Boolean get() = prefs.getBoolean("was_granted", false)

    fun createConsentIntent(): Intent? {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return null
        return manager.createScreenCaptureIntent()
    }

    fun start(resultCode: Int, data: Intent) {
        stop()
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return
        val mp = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull() ?: return
        projection = mp
        prefs.edit().putBoolean("was_granted", true).commit()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(metrics)
        width = metrics.widthPixels.coerceAtLeast(1)
        height = metrics.heightPixels.coerceAtLeast(1)
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = mp.createVirtualDisplay(
            "AndroAIAgentCapture",
            width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, Handler(Looper.getMainLooper())
        )
    }

    fun stop() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { projection?.stop() }
        virtualDisplay = null
        imageReader = null
        projection = null
    }

    /** Capture the current frame as JPEG bytes (max 1024 px wide), or null when no session. */
    fun captureJpeg(quality: Int = 80): ByteArray? {
        val reader = imageReader ?: return null
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val rowPadding = planes[0].rowStride - planes[0].pixelStride * width
            val bitmap = Bitmap.createBitmap(width + rowPadding / planes[0].pixelStride, height, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)
            val scaled = if (width > 1024) {
                val newH = (height * 1024.0 / width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, 1024, newH, true)
            } else bitmap
            if (scaled !== bitmap) bitmap.recycle()
            val out = java.io.ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 95), out)
            if (scaled !== bitmap) scaled.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            null
        } finally {
            image.close()
        }
    }

    fun saveLastCapture(quality: Int = 80): File? {
        val bytes = captureJpeg(quality) ?: return null
        val dir = File(context.cacheDir, "screenshots").apply { mkdirs() }
        val file = File(dir, "screen-${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { it.write(bytes) }
        return file
    }

    fun openAccessibilitySettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
