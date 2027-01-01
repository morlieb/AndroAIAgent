package de.androaiagent.app.android

import android.content.Context
import android.content.Intent
import java.io.File
import java.io.FileOutputStream

sealed interface ScreenCaptureStartResult {
    data object Started : ScreenCaptureStartResult
    data class Failed(val reason: String) : ScreenCaptureStartResult
}

/**
 * Facade over [ScreenCaptureService]: the MediaProjection session lives in a
 * foreground service of type FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION (required
 * since Android 14). This manager only starts/stops it and reads frames.
 */
class ScreenCaptureManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("androaiagent_screen_capture", Context.MODE_PRIVATE)

    val isActive: Boolean get() = ScreenCaptureService.Session.isActive

    /** True if consent was ever granted (survives process death — MediaProjection itself does not). */
    val wasGranted: Boolean get() = prefs.getBoolean("was_granted", false)

    fun createConsentIntent(): Intent? {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? android.media.projection.MediaProjectionManager
            ?: return null
        return manager.createScreenCaptureIntent()
    }

    /**
     * Starts the foreground capture service and waits briefly for the session
     * to come up, so callers get a truthful Started/Failed result.
     */
    fun start(resultCode: Int, data: Intent): ScreenCaptureStartResult {
        ScreenCaptureService.Session.lastError = null
        ScreenCaptureService.startCapture(context, resultCode, data)
        val deadline = System.currentTimeMillis() + 4000
        while (System.currentTimeMillis() < deadline) {
            if (ScreenCaptureService.Session.isActive) {
                return ScreenCaptureStartResult.Started
            }
            val error = ScreenCaptureService.Session.lastError
            if (error != null) {
                return ScreenCaptureStartResult.Failed(error)
            }
            Thread.sleep(150)
        }
        return ScreenCaptureStartResult.Failed(
            if (ScreenCaptureService.Session.lastError != null) ScreenCaptureService.Session.lastError!!
            else "Sitzung kam nicht rechtzeitig hoch (Timeout)."
        )
    }

    fun stop() {
        ScreenCaptureService.stopCapture(context)
    }

    /** Capture the current frame as JPEG bytes (max 1024 px wide), or null when no session. */
    fun captureJpeg(quality: Int = 80): ByteArray? = ScreenCaptureService.Session.captureJpeg(quality)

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
                Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
