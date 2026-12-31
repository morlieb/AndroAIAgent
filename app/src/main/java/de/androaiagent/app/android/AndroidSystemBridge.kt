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
import android.content.ContentUris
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
import de.androaiagent.app.core.agent.CalendarAccountInfo
import de.androaiagent.app.core.agent.CalendarHelpers
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.device.DeviceTelemetry
import de.androaiagent.app.core.voice.SpeechTextSanitizer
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
        val cleaned = SpeechTextSanitizer.cleanForSpeech(text, lang)
        val chunks = SpeechTextSanitizer.splitIntoChunks(cleaned, maxChunkChars = 280)
        if (chunks.isEmpty()) return
        val engine = tts
        if (engine != null && ttsReady) {
            engine.language = locale
            chunks.forEachIndexed { idx, chunk ->
                val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                engine.speak(chunk, mode, null, "aaa_${System.currentTimeMillis()}_$idx")
            }
            return
        }
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = locale
                chunks.forEachIndexed { idx, chunk ->
                    val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    tts?.speak(chunk, mode, null, "aaa_init_$idx")
                }
            }
        }
    }

    fun listAndroidCalendars(): List<CalendarAccountInfo> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val out = mutableListOf<CalendarAccountInfo>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.VISIBLE,
            CalendarContract.Calendars.CALENDAR_COLOR
        )
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.ACCOUNT_TYPE} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val disp = c.getString(1).orEmpty().ifBlank { "Kalender $id" }
                    val acct = c.getString(2).orEmpty()
                    val acctType = c.getString(3).orEmpty()
                    val access = c.getInt(4)
                    val primary = c.getInt(5) == 1
                    val visible = c.getInt(6) == 1
                    val color = c.getInt(7)
                    val writable = access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                    out.add(
                        CalendarAccountInfo(
                            id = id,
                            displayName = disp,
                            accountName = acct,
                            accountType = acctType,
                            providerLabel = CalendarHelpers.classifyProvider(acctType),
                            writable = writable,
                            isPrimary = primary,
                            visible = visible,
                            color = color
                        )
                    )
                }
            }
        }
        return out
    }

    fun findPreferredCalendar(explicitId: Long? = null, savedDefaultId: Long = -1L): CalendarAccountInfo? =
        CalendarHelpers.pickPreferredCalendar(listAndroidCalendars(), explicitId, savedDefaultId)

    fun readAndroidCalendarEvents(
        daysAhead: Int = 14,
        daysBack: Int = 0,
        calendarIdFilter: Long? = null
    ): List<SimpleEvent> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val providerByCalId = listAndroidCalendars().associate { it.id to it.providerLabel }
        val out = mutableListOf<SimpleEvent>()
        val nowMs = System.currentTimeMillis()
        val beginMs = nowMs - daysBack.coerceIn(0, 365) * 86_400_000L
        val endMs = nowMs + daysAhead.coerceIn(1, 365) * 86_400_000L

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, beginMs)
        ContentUris.appendId(uriBuilder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.CALENDAR_ID
        )
        val selection = if (calendarIdFilter != null && calendarIdFilter > 0L) {
            "${CalendarContract.Instances.CALENDAR_ID} = ?"
        } else null
        val selArgs = if (calendarIdFilter != null && calendarIdFilter > 0L) {
            arrayOf(calendarIdFilter.toString())
        } else null

        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                selection,
                selArgs,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { c ->
                while (c.moveToNext() && out.size < 120) {
                    val eventId = c.getLong(0).toString()
                    val title = c.getString(1) ?: continue
                    val dtStart = c.getLong(2)
                    val dtEnd = c.getLong(3).takeIf { it > dtStart } ?: (dtStart + 3_600_000L)
                    val loc = c.getString(4) ?: ""
                    val desc = c.getString(5) ?: ""
                    val calId = c.getLong(6)
                    val provider = providerByCalId[calId] ?: "android"
                    val sIso = java.time.Instant.ofEpochMilli(dtStart).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().take(16)
                    val eIso = java.time.Instant.ofEpochMilli(dtEnd).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().take(16)
                    out.add(SimpleEvent("android-$eventId", title, sIso, eIso, loc, desc, provider))
                }
            }
        }
        return out
    }

    fun searchAndroidCalendarEvents(
        query: String,
        daysBack: Int = 90,
        daysAhead: Int = 180
    ): List<SimpleEvent> {
        val q = query.trim().lowercase()
        val all = readAndroidCalendarEvents(daysAhead = daysAhead, daysBack = daysBack)
        if (q.isEmpty()) return all.take(40)
        return all.filter { ev ->
            q in ev.title.lowercase() || q in ev.location.lowercase() || q in ev.description.lowercase()
        }.take(40)
    }

    fun writeAndroidCalendarEvent(
        title: String,
        startIso: String,
        endIso: String,
        location: String,
        description: String,
        calendarId: Long? = null,
        savedDefaultId: Long = -1L,
        reminderMinutes: Int = 15,
        rrule: String = "",
        allDay: Boolean = false,
        attendeesCsv: String = ""
    ): Pair<Boolean, String> {
        val startDt = Reconciler.parseDateTime(startIso) ?: return false to "Invalid startIso"
        val endDt = Reconciler.parseDateTime(endIso) ?: startDt.plusHours(1)
        val durationMin = java.time.Duration.between(startDt, endDt).toMinutes().coerceAtLeast(15L)

        val (beginMs, endMs, tzId) = if (allDay) {
            val utcZone = java.time.ZoneOffset.UTC
            val b = startDt.toLocalDate().atStartOfDay(utcZone).toInstant().toEpochMilli()
            val endDay = if (endDt.toLocalDate().isAfter(startDt.toLocalDate())) endDt.toLocalDate() else startDt.toLocalDate().plusDays(1)
            val e = endDay.atStartOfDay(utcZone).toInstant().toEpochMilli()
            Triple(b, e, "UTC")
        } else {
            val zone = java.time.ZoneId.systemDefault()
            Triple(
                startDt.atZone(zone).toInstant().toEpochMilli(),
                endDt.atZone(zone).toInstant().toEpochMilli(),
                TimeZone.getDefault().id
            )
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            val targetCal = findPreferredCalendar(calendarId, savedDefaultId)
            if (targetCal != null) {
                val cv = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, targetCal.id)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.DESCRIPTION, description)
                    put(CalendarContract.Events.EVENT_LOCATION, location)
                    put(CalendarContract.Events.DTSTART, beginMs)
                    put(CalendarContract.Events.EVENT_TIMEZONE, tzId)
                    if (allDay) put(CalendarContract.Events.ALL_DAY, 1)
                    if (rrule.isNotBlank()) {
                        // Android CalendarContract forbids setting DTEND together with RRULE/DURATION
                        put(CalendarContract.Events.RRULE, rrule.trim())
                        put(CalendarContract.Events.DURATION, "PT${durationMin}M")
                    } else {
                        put(CalendarContract.Events.DTEND, endMs)
                    }
                }
                val uri = runCatching { context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, cv) }.getOrNull()
                if (uri != null) {
                    val eventId = runCatching { ContentUris.parseId(uri) }.getOrDefault(-1L)
                    if (eventId > 0L) {
                        if (reminderMinutes >= 0) {
                            val rcv = ContentValues().apply {
                                put(CalendarContract.Reminders.EVENT_ID, eventId)
                                put(CalendarContract.Reminders.MINUTES, reminderMinutes.coerceIn(0, 10080))
                                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                            }
                            runCatching { context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, rcv) }
                        }
                        if (attendeesCsv.isNotBlank()) {
                            attendeesCsv.split(',', ';')
                                .map { it.trim() }
                                .filter { it.contains('@') && '.' in it.substringAfter('@') }
                                .take(20)
                                .forEach { mail ->
                                    val acv = ContentValues().apply {
                                        put(CalendarContract.Attendees.EVENT_ID, eventId)
                                        put(CalendarContract.Attendees.ATTENDEE_EMAIL, mail)
                                        put(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_REQUIRED)
                                        put(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE)
                                    }
                                    runCatching { context.contentResolver.insert(CalendarContract.Attendees.CONTENT_URI, acv) }
                                }
                        }
                    }
                    val prov = targetCal.providerLabel.replaceFirstChar { it.uppercase() }
                    val extra = buildList {
                        if (reminderMinutes >= 0) add("reminder=${reminderMinutes}m")
                        if (rrule.isNotBlank()) add("rrule=$rrule")
                        if (allDay) add("allDay")
                    }.joinToString(", ")
                    return true to "Saved to $prov Calendar '${targetCal.displayName}' (id=android-$eventId${if (extra.isNotEmpty()) ", $extra" else ""})"
                }
            }
        }

        // Fallback: open Calendar app pre-filled via ACTION_INSERT intent
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, allDay)
            if (location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            if (description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description)
            if (rrule.isNotBlank()) putExtra(CalendarContract.Events.RRULE, rrule)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true to "Opened Android Calendar Intent"
        }.getOrElse { false to (it.message ?: "Calendar intent failed") }
    }

    fun updateAndroidCalendarEvent(
        eventId: Long,
        newTitle: String? = null,
        startIso: String? = null,
        durationMin: Int? = null,
        location: String? = null,
        description: String? = null,
        reminderMinutes: Int? = null
    ): Pair<Boolean, String> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return false to "WRITE_CALENDAR Berechtigung fehlt."
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val cv = ContentValues()
        if (!newTitle.isNullOrBlank()) cv.put(CalendarContract.Events.TITLE, newTitle.trim())
        if (location != null) cv.put(CalendarContract.Events.EVENT_LOCATION, location.trim())
        if (description != null) cv.put(CalendarContract.Events.DESCRIPTION, description.trim())

        if (!startIso.isNullOrBlank()) {
            val startDt = Reconciler.parseDateTime(startIso) ?: return false to "Ungültiges start_iso: '$startIso'"
            val zone = java.time.ZoneId.systemDefault()
            val dur = (durationMin ?: 60).coerceIn(5, 1440).toLong()
            val beginMs = startDt.atZone(zone).toInstant().toEpochMilli()
            val endMs = startDt.plusMinutes(dur).atZone(zone).toInstant().toEpochMilli()
            cv.put(CalendarContract.Events.DTSTART, beginMs)
            cv.put(CalendarContract.Events.DTEND, endMs)
            cv.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        } else if (durationMin != null) {
            val curStart = runCatching {
                context.contentResolver.query(uri, arrayOf(CalendarContract.Events.DTSTART), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getLong(0) else null
                }
            }.getOrNull()
            if (curStart != null) {
                cv.put(CalendarContract.Events.DTEND, curStart + durationMin.coerceIn(5, 1440) * 60_000L)
            }
        }

        val rows = if (cv.size() > 0) {
            runCatching { context.contentResolver.update(uri, cv, null, null) }.getOrElse {
                return false to "Kalender-Update fehlgeschlagen: ${it.message}"
            }
        } else 0

        if (reminderMinutes != null && reminderMinutes >= 0) {
            runCatching {
                context.contentResolver.delete(
                    CalendarContract.Reminders.CONTENT_URI,
                    "${CalendarContract.Reminders.EVENT_ID} = ?",
                    arrayOf(eventId.toString())
                )
                val rcv = ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, reminderMinutes.coerceIn(0, 10080))
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                }
                context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, rcv)
            }
        }

        return if (rows > 0 || (reminderMinutes != null && reminderMinutes >= 0)) {
            true to "Android-/Google-Termin android-$eventId aktualisiert."
        } else {
            false to "Termin android-$eventId nicht gefunden oder nicht beschreibbar."
        }
    }

    fun deleteAndroidCalendarEvent(eventId: Long): Pair<Boolean, String> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return false to "WRITE_CALENDAR Berechtigung fehlt."
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val rows = runCatching { context.contentResolver.delete(uri, null, null) }.getOrElse {
            return false to "Löschen fehlgeschlagen: ${it.message}"
        }
        return if (rows > 0) true to "Android-/Google-Termin android-$eventId gelöscht."
        else false to "Termin android-$eventId nicht gefunden."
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
