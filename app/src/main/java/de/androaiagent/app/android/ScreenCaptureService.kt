package de.androaiagent.app.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Foreground service that owns the MediaProjection session.
 *
 * Since Android 14, `MediaProjectionManager.getMediaProjection()` throws a
 * SecurityException unless a foreground service of type
 * FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION is running — that is exactly the
 * failure seen on HyperOS. The session therefore lives here, not in a plain
 * manager, and survives the app going to the background (but not process death).
 */
class ScreenCaptureService : Service() {

    object Session {
        @Volatile var projection: MediaProjection? = null
        @Volatile var virtualDisplay: VirtualDisplay? = null
        @Volatile var imageReader: ImageReader? = null
        @Volatile var width: Int = 0
        @Volatile var height: Int = 0
        @Volatile var lastError: String? = null

        val isActive: Boolean get() = projection != null && virtualDisplay != null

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

        fun clear() {
            runCatching { virtualDisplay?.release() }
            runCatching { imageReader?.close() }
            runCatching { projection?.stop() }
            virtualDisplay = null
            imageReader = null
            projection = null
        }
    }


    companion object {
        private const val NOTIF_ID = 0x51C
        private const val CHANNEL_ID = "screen_capture"

        fun startCapture(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopCapture(context: Context) {
            context.startService(Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP
            })
        }

        const val EXTRA_RESULT_CODE = "screen_capture.result_code"
        const val EXTRA_DATA = "screen_capture.data"
        private const val ACTION_STOP = "de.androaiagent.app.action.STOP_SCREEN_CAPTURE"
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Bildschirmaufnahme",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "AndroAIAgent nimmt den Bildschirm für screen_screenshot auf."
        }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // CRITICAL: startForeground() must be called first, before anything else.
        // Android kills the app with ForegroundServiceDidNotStartInTimeException
        // if the deadline expires without it — any exception in parsing or
        // notification building beforehand would trigger exactly that crash.
        val foregroundOk = runCatching {
            ensureChannel()
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            true
        }.getOrDefault(false)
        if (!foregroundOk) {
            Session.lastError = "Foreground-Service konnte nicht gestartet werden."
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            Session.clear()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // NOTE: Activity.RESULT_OK == -1, so -1 must never be used as a
        // "missing extra" sentinel — check hasExtra() instead.
        val hasResult = intent?.hasExtra(EXTRA_RESULT_CODE) == true
        val resultCode = if (hasResult) intent.getIntExtra(EXTRA_RESULT_CODE, android.app.Activity.RESULT_OK) else android.app.Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        }
        if (!hasResult || data == null) {
            Session.lastError = "Keine Consent-Daten erhalten."
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                ?: run {
                    Session.lastError = "MediaProjectionManager nicht verfügbar."
                    stopSelf()
                    return START_NOT_STICKY
                }
            val mp = manager.getMediaProjection(resultCode, data) ?: run {
                Session.lastError = "System hat keine Aufnahme-Sitzung übergeben (Erlaubnis wurde nicht vollständig bestätigt)."
                stopSelf()
                return START_NOT_STICKY
            }
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    Session.clear()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }, Handler(Looper.getMainLooper()))
            Session.clear()
            Session.projection = mp
            getSharedPreferences("androaiagent_screen_capture", Context.MODE_PRIVATE)
                .edit().putBoolean("was_granted", true).commit()
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION") runCatching { wm.defaultDisplay.getRealMetrics(metrics) }
            if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
                val fallback = resources.displayMetrics
                metrics.widthPixels = fallback.widthPixels
                metrics.heightPixels = fallback.heightPixels
                metrics.densityDpi = fallback.densityDpi
            }
            if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
                Session.lastError = "Bildschirmgröße konnte nicht ermittelt werden."
                Session.clear()
                stopSelf()
                return START_NOT_STICKY
            }
            Session.width = metrics.widthPixels
            Session.height = metrics.heightPixels
            val reader = ImageReader.newInstance(Session.width, Session.height, PixelFormat.RGBA_8888, 2)
            Session.imageReader = reader
            val display = mp.createVirtualDisplay(
                "AndroAIAgentCapture",
                Session.width, Session.height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface, null, Handler(Looper.getMainLooper())
            )
            if (display == null) {
                Session.lastError = "createVirtualDisplay lieferte null (HyperOS blockiert ggf. virtuelle Anzeigen)."
                Session.clear()
                stopSelf()
                return START_NOT_STICKY
            }
            Session.virtualDisplay = display
            Session.lastError = null
        } catch (e: Exception) {
            Session.lastError = "${e::class.simpleName}: ${e.message}"
            Session.clear()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AndroAIAgent nimmt den Bildschirm auf")
            .setContentText("screen_screenshot ist aktiv. Tippen beendet die Aufnahme nicht — in System → Bildschirmsteuerung Schritt 2 erneut.")
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Session.clear()
        super.onDestroy()
    }
}
