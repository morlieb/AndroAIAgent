package de.androaiagent.app.android

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat

data class ContactHit(
    val name: String,
    val phone: String = "",
    val email: String = ""
)

/**
 * Gentle Stage-1 Android device & communication adapter.
 * Uses only safe APIs & prefilled Intent drafts (NEVER silent SEND_SMS, CALL_PHONE, or Accessibility clicking).
 */
class DeviceControlAdapter(private val context: Context) {

    fun hasDndAccess(): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.isNotificationPolicyAccessGranted
    }

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun setDnd(enabled: Boolean): Pair<Boolean, String> {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return false to "DND-Freigabe fehlt. Einstellungen wurden geöffnet."
        }
        return try {
            nm.setInterruptionFilter(
                if (enabled) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            true to if (enabled) "Nicht stören aktiviert (Priorität)." else "Nicht stören deaktiviert."
        } catch (e: Exception) {
            false to "DND-Fehler: ${e.message}"
        }
    }

    fun setVolume(streamName: String, percent: Int): Triple<Boolean, String, Int> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (streamName.lowercase()) {
            "ring", "klingelton" -> AudioManager.STREAM_RING
            "alarm", "wecker" -> AudioManager.STREAM_ALARM
            "notification", "benachrichtigung" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        val prev = am.getStreamVolume(stream)
        val target = ((percent.coerceIn(0, 100) / 100.0) * max).toInt().coerceIn(0, max)
        return try {
            am.setStreamVolume(stream, target, 0)
            Triple(true, "Lautstärke ($streamName) auf ${percent.coerceIn(0, 100)}% gesetzt (vorher ${(prev * 100) / max}%).", prev)
        } catch (e: SecurityException) {
            Triple(false, "Lautstärke blockiert (DND-Richtlinie): ${e.message}", prev)
        }
    }

    private val torchHandler = Handler(Looper.getMainLooper())
    private var pendingTorchOff: Runnable? = null

    fun setTorch(enabled: Boolean, durationSeconds: Int = 0): Pair<Boolean, String> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val camId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                val flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                flash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: return false to "Keine Rückkamera mit Blitz gefunden."
            pendingTorchOff?.let { torchHandler.removeCallbacks(it) }
            pendingTorchOff = null
            cm.setTorchMode(camId, enabled)
            if (enabled && durationSeconds > 0) {
                val secs = durationSeconds.coerceIn(1, 300)
                val offTask = Runnable {
                    runCatching { cm.setTorchMode(camId, false) }
                    pendingTorchOff = null
                }
                pendingTorchOff = offTask
                torchHandler.postDelayed(offTask, secs * 1000L)
                true to "Taschenlampe AN (auto-aus nach ${secs}s)."
            } else {
                true to if (enabled) "Taschenlampe AN." else "Taschenlampe AUS."
            }
        } catch (e: Exception) {
            false to "Taschenlampe nicht verfügbar: ${e.message}"
        }
    }

    fun mediaControl(action: String): Pair<Boolean, String> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (action.lowercase()) {
            "next", "weiter" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "zurück" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            true to "Medienbefehl gesendet: $action"
        } catch (e: Exception) {
            false to "Mediensteuerung fehlgeschlagen: ${e.message}"
        }
    }

    fun lookupContacts(query: String, limit: Int = 6): Pair<Boolean, List<ContactHit>> {
        if (!hasContactsPermission()) return false to emptyList()
        val q = query.trim()
        if (q.isEmpty()) return true to emptyList()
        val map = linkedMapOf<String, ContactHit>()
        val sel = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$q%")
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            sel, args, null
        )?.use { c ->
            while (c.moveToNext() && map.size < limit) {
                val name = c.getString(0)?.trim().orEmpty()
                val num = c.getString(1)?.trim().orEmpty()
                if (name.isNotBlank()) map[name] = ContactHit(name = name, phone = num)
            }
        }
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.DISPLAY_NAME, ContactsContract.CommonDataKinds.Email.ADDRESS),
            "${ContactsContract.CommonDataKinds.Email.DISPLAY_NAME} LIKE ?", args, null
        )?.use { c ->
            while (c.moveToNext() && map.size < limit) {
                val name = c.getString(0)?.trim().orEmpty()
                val mail = c.getString(1)?.trim().orEmpty()
                if (name.isNotBlank()) {
                    val prev = map[name]
                    map[name] = ContactHit(name, prev?.phone.orEmpty(), mail)
                }
            }
        }
        return true to map.values.toList()
    }

    fun draftSms(phone: String, body: String): Pair<Boolean, String> {
        val cleanedPhone = phone.filter { it.isDigit() || it == '+' }
        if (cleanedPhone.isBlank()) return false to "Ungültige Telefonnummer."
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$cleanedPhone")).apply {
            putExtra("sms_body", body.take(600))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchSafe(intent, "SMS-Entwurf geöffnet ($cleanedPhone). Bitte manuell absenden.")
    }

    fun draftEmail(to: String, subject: String, body: String): Pair<Boolean, String> {
        val cleanedTo = to.trim()
        if (!cleanedTo.contains('@')) return false to "Ungültige E-Mail-Adresse."
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$cleanedTo")).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject.take(150))
            putExtra(Intent.EXTRA_TEXT, body.take(1500))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchSafe(intent, "E-Mail-Entwurf geöffnet ($cleanedTo). Bitte manuell absenden.")
    }

    fun draftCall(phone: String): Pair<Boolean, String> {
        val cleanedPhone = phone.filter { it.isDigit() || it == '+' }
        if (cleanedPhone.isBlank()) return false to "Ungültige Telefonnummer."
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanedPhone")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchSafe(intent, "Wähltastatur mit $cleanedPhone geöffnet (kein automatischer Anruf).")
    }

    fun openWhitelistedSettings(target: String): Pair<Boolean, String> {
        val intent = when (target.lowercase()) {
            "app_info", "restricted_settings" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            "battery" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            "notification_listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            "wifi" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "hyperos_autostart" -> {
                // Xiaomi HyperOS Autostart panel with graceful fallback to App Info
                val miui = Intent().apply {
                    component = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                }
                if (miui.resolveActivity(context.packageManager) != null) miui
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            }
            else -> return false to "Unbekanntes Einstellungsziel '$target'."
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launchSafe(intent, "Einstellungen geöffnet: $target")
    }

    private fun launchSafe(intent: Intent, okMsg: String): Pair<Boolean, String> = try {
        context.startActivity(intent)
        true to okMsg
    } catch (e: Exception) {
        false to "Keine passende System-App gefunden: ${e.message}"
    }
}
