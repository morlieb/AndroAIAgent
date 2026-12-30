package de.androaiagent.app.android

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import de.androaiagent.app.MainActivity
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.device.DeviceTelemetry
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.TimeZone

object NotificationChannels {
    const val TIMERS = "androaiagent_timers_alarm"
    const val CRON = "androaiagent_cron_briefing"
    const val GENERAL = "androaiagent_general"

    fun ensureCreated(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(TIMERS, "Timer Alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Exact alarms for countdown timers"
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CRON, "Cron & Daily Briefings", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Scheduled briefings, reconciliation alerts & reminders"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(GENERAL, "Agent Notifications", NotificationManager.IMPORTANCE_LOW).apply {
                description = "General status and tool notifications"
            }
        )
    }
}

class AndroidSystemBridge(private val context: Context) {
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false

    fun getTelemetry(): DeviceTelemetry {
        val bmIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bmIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bmIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val tempTenths = bmIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = if (tempTenths > 0) tempTenths / 10.0 else Double.NaN
        val plugged = bmIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) pm.currentThermalStatus else 0
        val ignoringBat = pm.isIgnoringBatteryOptimizations(context.packageName)

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alarmMgr.canScheduleExactAlarms() else true

        val calRead = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val calWrite = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

        return DeviceTelemetry(
            batteryPercent = pct,
            temperatureC = tempC,
            isCharging = plugged != 0,
            thermalStatus = thermalStatus,
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            availRamMb = memInfo.availMem / (1024L * 1024L),
            ignoringBatteryOpt = ignoringBat,
            canExactAlarms = canExact,
            hasCalendarRead = calRead,
            hasCalendarWrite = calWrite,
            hasNotifications = hasNotif,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        )
    }

    fun showNotification(channelId: String, notifId: Int, title: String, content: String) {
        NotificationChannels.ensureCreated(context)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.take(100))
            .setContentText(content.take(300))
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.take(1000)))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, builder.build())
    }

    fun readClipboard(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
    }

    fun writeClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("AndroAIAgent", text))
    }

    fun speak(text: String, lang: String) {
        val locale = if (lang == "en") Locale.US else Locale.GERMANY
        val engine = tts
        if (engine != null && ttsReady) {
            engine.language = locale
            engine.speak(text.take(600), TextToSpeech.QUEUE_FLUSH, null, "pp_${System.currentTimeMillis()}")
            return
        }
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = locale
                tts?.speak(text.take(600), TextToSpeech.QUEUE_FLUSH, null, "pp_init")
            }
        }
    }

    fun readAndroidCalendarEvents(daysAhead: Int = 14): List<SimpleEvent> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val out = mutableListOf<SimpleEvent>()
        val nowMs = System.currentTimeMillis()
        val endMs = nowMs + daysAhead.coerceIn(1, 90) * 86_400_000L
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION
        )
        runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ? AND ${CalendarContract.Events.DELETED} = 0",
                arrayOf(nowMs.toString(), endMs.toString()),
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { c ->
                while (c.moveToNext() && out.size < 60) {
                    val id = c.getLong(0).toString()
                    val title = c.getString(1) ?: continue
                    val dtStart = c.getLong(2)
                    val dtEnd = c.getLong(3).takeIf { it > dtStart } ?: (dtStart + 3_600_000L)
                    val loc = c.getString(4) ?: ""
                    val desc = c.getString(5) ?: ""
                    val sIso = java.time.Instant.ofEpochMilli(dtStart).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().take(16)
                    val eIso = java.time.Instant.ofEpochMilli(dtEnd).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().take(16)
                    out.add(SimpleEvent("android-$id", title, sIso, eIso, loc, desc, "android"))
                }
            }
        }
        return out
    }

    fun writeAndroidCalendarEvent(title: String, startIso: String, endIso: String, location: String, description: String): Pair<Boolean, String> {
        val startDt = Reconciler.parseDateTime(startIso) ?: return false to "Invalid startIso"
        val endDt = Reconciler.parseDateTime(endIso) ?: startDt.plusHours(1)
        val zone = java.time.ZoneId.systemDefault()
        val beginMs = startDt.atZone(zone).toInstant().toEpochMilli()
        val endMs = endDt.atZone(zone).toInstant().toEpochMilli()

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            val calId = findPrimaryCalendarId()
            if (calId != null) {
                val cv = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calId)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.DESCRIPTION, description)
                    put(CalendarContract.Events.EVENT_LOCATION, location)
                    put(CalendarContract.Events.DTSTART, beginMs)
                    put(CalendarContract.Events.DTEND, endMs)
                    put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                }
                val uri = runCatching { context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, cv) }.getOrNull()
                if (uri != null) return true to "Saved to Android Calendar ($uri)"
            }
        }

        // Fallback: open Calendar app pre-filled via ACTION_INSERT intent
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true to "Opened Android Calendar Intent"
        }.getOrElse { false to (it.message ?: "Calendar intent failed") }
    }

    private fun findPrimaryCalendarId(): Long? {
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                null
            )?.use { c -> if (c.moveToFirst()) return c.getLong(0) }
        }
        return null
    }

    fun launchNativeClockTimer(durationSeconds: Int, label: String, skipUi: Boolean = true): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, durationSeconds.coerceIn(1, 86400))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun launchNativeAlarm(hour: Int, minute: Int, label: String, skipUi: Boolean = true): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(intent) }.isFailure) {
            openAppDetailsSettings()
        }
    }

    fun openHyperOsAutostartSettings() {
        val miuiIntent = Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(miuiIntent) }.isFailure) {
            openAppDetailsSettings()
        }
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        openAppDetailsSettings()
    }

    fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun extractTextFromUri(uri: Uri, filename: String): String {
        val lower = filename.lowercase()
        return if (lower.endsWith(".pdf")) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream).use { doc ->
                        PDFTextStripper().getText(doc)
                    }
                } ?: ""
            }.getOrElse { "[PDF extraction failed: ${it.message}]" }
        } else {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
                } ?: ""
            }.getOrElse { "[Read failed: ${it.message}]" }
        }
    }

    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
    }
}
