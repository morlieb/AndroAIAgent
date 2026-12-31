package de.androaiagent.app.tools

import android.content.Context
import de.androaiagent.app.android.AndroidSystemBridge
import de.androaiagent.app.android.DeviceControlAdapter
import de.androaiagent.app.android.NotificationChannels
import de.androaiagent.app.android.TimerAlarmScheduler
import de.androaiagent.app.core.agent.CronParser
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.agent.SafeMathEvaluator
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.device.DeviceProfiles
import de.androaiagent.app.core.i18n.I18n
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.data.AgentRepositories
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object BuiltInTools {
    fun registerAll(
        context: Context,
        registry: ToolRegistry,
        repos: AgentRepositories,
        android: AndroidSystemBridge,
        combinedEventsProvider: (Int) -> List<SimpleEvent>,
        dailyBriefingProvider: (String) -> String,
        syncAndroidCalendarProvider: () -> Boolean,
        defaultCalendarIdProvider: () -> Long = { -1L },
        deviceControl: DeviceControlAdapter? = null
    ) {
        // ─── TIMERS ───────────────────────────────────────────────────────
        registry.register(
            ToolSpec(
                name = "set_timer",
                category = "timer",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Startet AlarmManager-Timer (duration_seconds, label).",
                descriptionEn = "Starts an AlarmManager countdown timer (duration_seconds, label).",
                params = listOf(
                    ToolParam("duration_seconds", "integer", required = true, minInt = 1, maxInt = 86400),
                    ToolParam("label", "string", defaultValue = "", maxLength = 100)
                ),
                keywordsDe = listOf("timer", "wecker", "countdown", "minute", "minuten", "sekunde", "stunde", "stelle", "starte", "tee", "pasta"),
                keywordsEn = listOf("timer", "countdown", "minute", "minutes", "second", "hour", "set", "start", "tea", "pasta"),
                previewBuilder = { args, lang ->
                    val dur = (args["duration_seconds"] as? Int) ?: 60
                    val lbl = (args["label"] as? String).orEmpty().ifBlank { "Timer" }
                    val exp = LocalDateTime.now().plusSeconds(dur.toLong()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    if (lang == "de") "Timer stellen\n  Dauer: ${I18n.formatDuration(dur)}\n  Läuft ab: $exp\n  Label: $lbl"
                    else "Set timer\n  Duration: ${I18n.formatDuration(dur)}\n  Expires: $exp\n  Label: $lbl"
                },
                handler = { args, lang ->
                    val dur = (args["duration_seconds"] as? Int) ?: 60
                    val lbl = (args["label"] as? String).orEmpty()
                    val (item, undoId) = repos.timers.create(dur, lbl, lang)
                    TimerAlarmScheduler.schedule(context, item)
                    val exp = Instant.ofEpochMilli(item.expiresAtMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    ToolResult(true, I18n.t(lang, "timer_set_ok", "label" to item.label, "duration" to I18n.formatDuration(dur), "expires" to exp, "id" to item.id), undoId = undoId)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "list_timers",
                category = "timer",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Zeigt aktive, abgelaufene oder abgebrochene Timer.",
                descriptionEn = "Lists active, fired, or cancelled timers.",
                params = listOf(ToolParam("status", "string", enumValues = listOf("active", "fired", "cancelled", "all"), defaultValue = "active")),
                keywordsDe = listOf("timer", "zeige", "liste", "aktive", "laufende", "restzeit"),
                keywordsEn = listOf("timer", "timers", "list", "show", "active", "running"),
                handler = { args, lang ->
                    val st = (args["status"] as? String) ?: "active"
                    val list = repos.timers.list(st)
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "timer_none"))
                    else {
                        val now = System.currentTimeMillis()
                        val lines = list.map {
                            val rem = ((it.expiresAtMs - now) / 1000L).coerceAtLeast(0L).toInt()
                            "- [${it.id}] ${it.label} · ${I18n.formatDuration(rem)} (${it.status})"
                        }
                        ToolResult(true, lines.joinToString("\n"))
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "cancel_timer",
                category = "timer",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Bricht einen aktiven Timer per ID, Label oder 'latest' ab.",
                descriptionEn = "Cancels an active timer by ID, label, or 'latest'.",
                params = listOf(ToolParam("timer_id", "string", required = true, maxLength = 100)),
                keywordsDe = listOf("timer", "abbrechen", "stoppe", "lösche", "cancel"),
                keywordsEn = listOf("timer", "cancel", "stop", "delete", "abort"),
                handler = { args, lang ->
                    val ref = args["timer_id"].toString()
                    val (ok, item, msg) = repos.timers.cancel(ref, lang)
                    if (ok && item != null) TimerAlarmScheduler.cancel(context, item.id)
                    ToolResult(ok, msg)
                }
            )
        )

        // ─── NOTES ────────────────────────────────────────────────────────
        registry.register(
            ToolSpec(
                name = "create_note",
                category = "notes",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Erstellt eine lokale Markdown-Notiz (title, content, tags?).",
                descriptionEn = "Creates a sandboxed Markdown note (title, content, tags?).",
                params = listOf(
                    ToolParam("title", "string", required = true, maxLength = 140),
                    ToolParam("content", "string", required = true, maxLength = 4000),
                    ToolParam("tags", "string", defaultValue = "", maxLength = 200)
                ),
                keywordsDe = listOf("notiz", "erstelle", "schreibe", "speichere", "merke", "einkauf", "idee"),
                keywordsEn = listOf("note", "create", "write", "save", "remember", "memo", "idea"),
                previewBuilder = { args, lang ->
                    val title = args["title"].toString()
                    val content = args["content"].toString().take(300)
                    if (lang == "de") "Neue Notiz erstellen\n  Titel: $title\n  Inhalt:\n    $content"
                    else "Create new note\n  Title: $title\n  Content:\n    $content"
                },
                handler = { args, lang ->
                    val (item, undoId) = repos.notes.create(args["title"].toString(), args["content"].toString(), (args["tags"] as? String).orEmpty())
                    ToolResult(true, I18n.t(lang, "note_created_ok", "title" to item.title, "id" to item.id), undoId = undoId)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "append_note",
                category = "notes",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Hängt Text an bestehende Notiz an (note_ref, content).",
                descriptionEn = "Appends text to an existing note (note_ref, content).",
                params = listOf(
                    ToolParam("note_ref", "string", required = true, maxLength = 140),
                    ToolParam("content", "string", required = true, maxLength = 2000)
                ),
                keywordsDe = listOf("anhängen", "ergänze", "hinzu", "notiz", "erweitere"),
                keywordsEn = listOf("append", "add", "update", "note"),
                handler = { args, lang ->
                    val (ok, _, msg) = repos.notes.append(args["note_ref"].toString(), args["content"].toString(), lang)
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "search_notes",
                category = "notes",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Volltextsuche in Notizen (query).",
                descriptionEn = "Full-text search across notes (query).",
                params = listOf(
                    ToolParam("query", "string", required = true, maxLength = 140),
                    ToolParam("limit", "integer", minInt = 1, maxInt = 15, defaultValue = 5)
                ),
                keywordsDe = listOf("suche", "finde", "notiz", "notizen", "rezept", "nachsehen"),
                keywordsEn = listOf("search", "find", "lookup", "check", "note", "notes", "recipe"),
                handler = { args, lang ->
                    val hits = repos.notes.search(args["query"].toString(), (args["limit"] as? Int) ?: 5)
                    if (hits.isEmpty()) ToolResult(true, I18n.t(lang, "note_none"))
                    else ToolResult(true, hits.joinToString("\n") { "- [${it.id}] ${it.title}: ${it.content.replace('\n', ' ').take(150)}" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "list_notes",
                category = "notes",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Listet aktuelle Notizen.",
                descriptionEn = "Lists recent notes.",
                params = listOf(ToolParam("limit", "integer", minInt = 1, maxInt = 30, defaultValue = 10)),
                keywordsDe = listOf("zeige", "liste", "notizen", "alle"),
                keywordsEn = listOf("list", "show", "notes", "all"),
                handler = { args, lang ->
                    val list = repos.notes.list((args["limit"] as? Int) ?: 10)
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "note_none"))
                    else ToolResult(true, list.joinToString("\n") { "- [${it.id}] ${it.title}: ${it.content.replace('\n', ' ').take(100)}" })
                }
            )
        )

        // ─── TODOS & RECONCILIATION ───────────────────────────────────────
        registry.register(
            ToolSpec(
                name = "add_todo",
                category = "todos",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Fügt Todo hinzu (title, due_date?, priority?, category?).",
                descriptionEn = "Adds a todo item (title, due_date?, priority?, category?).",
                params = listOf(
                    ToolParam("title", "string", required = true, maxLength = 160),
                    ToolParam("due_date", "string", defaultValue = "", maxLength = 20),
                    ToolParam("priority", "string", enumValues = listOf("low", "medium", "high"), defaultValue = "medium"),
                    ToolParam("category", "string", defaultValue = "", maxLength = 60)
                ),
                keywordsDe = listOf("todo", "aufgabe", "task", "liste", "erledigen", "frist"),
                keywordsEn = listOf("todo", "task", "add", "due", "deadline"),
                previewBuilder = { args, lang ->
                    if (lang == "de") "Todo anlegen\n  Titel: ${args["title"]}\n  Fällig: ${(args["due_date"] as? String).orEmpty().ifBlank { "-" }}\n  Priorität: ${args["priority"] ?: "medium"}"
                    else "Add todo\n  Title: ${args["title"]}\n  Due: ${(args["due_date"] as? String).orEmpty().ifBlank { "-" }}\n  Priority: ${args["priority"] ?: "medium"}"
                },
                handler = { args, lang ->
                    val (item, undoId) = repos.todos.add(
                        args["title"].toString(),
                        (args["due_date"] as? String).orEmpty(),
                        (args["priority"] as? String) ?: "medium",
                        (args["category"] as? String).orEmpty()
                    )
                    ToolResult(true, I18n.t(lang, "todo_added_ok", "title" to item.title, "due" to item.dueDate.ifBlank { "-" }, "priority" to item.priority, "id" to item.id), undoId = undoId)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "list_todos",
                category = "todos",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Listet offene oder erledigte Todos.",
                descriptionEn = "Lists open or done todos.",
                params = listOf(ToolParam("status", "string", enumValues = listOf("open", "done", "all"), defaultValue = "open")),
                keywordsDe = listOf("todo", "todos", "aufgabe", "aufgaben", "offen", "zeige", "liste"),
                keywordsEn = listOf("todo", "todos", "task", "tasks", "open", "list", "show"),
                handler = { args, lang ->
                    val list = repos.todos.list((args["status"] as? String) ?: "open")
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "todo_none"))
                    else ToolResult(true, list.joinToString("\n") { "- [${it.id}] [${if (it.status == "done") "x" else " "}] ${it.title} (p:${it.priority}, due:${it.dueDate.ifBlank { "-" }})" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "complete_todo",
                category = "todos",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Markiert ein Todo als erledigt (todo_ref).",
                descriptionEn = "Marks a todo as done (todo_ref).",
                params = listOf(ToolParam("todo_ref", "string", required = true, maxLength = 160)),
                keywordsDe = listOf("todo", "erledigt", "abhaken", "fertig", "aufgabe"),
                keywordsEn = listOf("todo", "done", "complete", "finish", "check"),
                handler = { args, lang ->
                    val (ok, _, msg) = repos.todos.update(args["todo_ref"].toString(), status = "done", lang = lang)
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "update_todo",
                category = "todos",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Aktualisiert Frist/Priorität/Status eines Todos.",
                descriptionEn = "Updates due date/priority/status of a todo.",
                params = listOf(
                    ToolParam("todo_ref", "string", required = true, maxLength = 160),
                    ToolParam("due_date", "string", maxLength = 20),
                    ToolParam("priority", "string", enumValues = listOf("low", "medium", "high")),
                    ToolParam("status", "string", enumValues = listOf("open", "done"))
                ),
                keywordsDe = listOf("todo", "ändere", "aktualisiere", "verschiebe", "priorität"),
                keywordsEn = listOf("todo", "update", "reschedule", "priority"),
                handler = { args, lang ->
                    val (ok, _, msg) = repos.todos.update(
                        args["todo_ref"].toString(),
                        status = args["status"] as? String,
                        dueDate = args["due_date"] as? String,
                        priority = args["priority"] as? String,
                        lang = lang
                    )
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "reconcile_todos",
                category = "todos",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Gleicht Todos × Kalender × Dokumente auf Fristen & Konflikte ab.",
                descriptionEn = "Reconciles Todos × Calendar × Documents for deadlines & conflicts.",
                params = listOf(ToolParam("days_ahead", "integer", minInt = 1, maxInt = 90, defaultValue = 14)),
                keywordsDe = listOf("abgleich", "abgleichen", "vergleiche", "konflikt", "todos", "termine", "dokumente"),
                keywordsEn = listOf("reconcile", "compare", "conflict", "todos", "calendar", "documents"),
                handler = { args, lang ->
                    val days = (args["days_ahead"] as? Int) ?: 14
                    val report = Reconciler.reconcile(
                        openTodos = repos.todos.list("open").map { it.toSimple() },
                        allTodos = repos.todos.list("all").map { it.toSimple() },
                        events = combinedEventsProvider(days),
                        docDeadlines = repos.docs.allDeadlines(),
                        daysAhead = days,
                        lang = lang
                    )
                    ToolResult(true, report.summary)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "auto_plan_day",
                category = "todos",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Ordnet offene Todos intelligent freien Zeitfenstern eines Tages zu.",
                descriptionEn = "Maps open todos into free calendar slots for a given date.",
                params = listOf(ToolParam("date_str", "string", defaultValue = "", maxLength = 20)),
                keywordsDe = listOf("tagesplan", "plane", "tag", "auto", "zeitfenster"),
                keywordsEn = listOf("plan", "day", "schedule", "auto", "slots"),
                handler = { args, lang ->
                    val dayStr = (args["date_str"] as? String).orEmpty().ifBlank { LocalDate.now().toString() }
                    val day = runCatching { LocalDate.parse(dayStr) }.getOrDefault(LocalDate.now())
                    val plan = Reconciler.autoPlanDay(day, repos.todos.list("open").map { it.toSimple() }, combinedEventsProvider(3), lang)
                    if (plan.isEmpty()) ToolResult(true, if (lang == "de") "Keine offenen ungeplanten Todos für $day." else "No unscheduled todos for $day.")
                    else ToolResult(true, plan.joinToString("\n") { "- ${it.second.label}: [${it.first.priority}] ${it.first.title}" })
                }
            )
        )

        // ─── CALENDAR (Local + Google / Exchange / CalDAV via CalendarContract) ──
        registry.register(
            ToolSpec(
                name = "list_calendars",
                category = "calendar",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Listet alle verfügbaren Android-/Google-/Exchange-/CalDAV-Kalenderkonten mit ID & Schreibrecht.",
                descriptionEn = "Lists all available Android/Google/Exchange/CalDAV calendar accounts with ID and write access.",
                params = emptyList(),
                keywordsDe = listOf("kalender", "google", "konten", "liste", "account"),
                keywordsEn = listOf("calendars", "google", "accounts", "list"),
                handler = { _, lang ->
                    val cals = android.listAndroidCalendars()
                    if (cals.isEmpty()) {
                        ToolResult(true, if (lang == "en") "No synced calendars found (check READ_CALENDAR permission)." else "Keine synchronisierten Kalender gefunden (READ_CALENDAR prüfen).")
                    } else {
                        val defId = defaultCalendarIdProvider()
                        val lines = cals.map { c ->
                            val flags = buildList {
                                add(c.providerLabel.uppercase())
                                if (c.isPrimary) add("PRIMARY")
                                if (c.id == defId) add("DEFAULT")
                                add(if (c.writable) "RW" else "RO")
                            }.joinToString(",")
                            "- [id=${c.id}] ${c.displayName} (${c.accountName.ifBlank { "-" }}) [$flags]"
                        }
                        ToolResult(true, lines.joinToString("\n"))
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "create_calendar_event",
                category = "calendar",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Erstellt Kalendereintrag (auch Google Kalender, RRULE, Ganztägig, Erinnerung, Gäste).",
                descriptionEn = "Creates calendar event (incl. Google Calendar, RRULE, all-day, reminder, attendees).",
                params = listOf(
                    ToolParam("title", "string", required = true, maxLength = 140),
                    ToolParam("start_iso", "string", required = true, maxLength = 30),
                    ToolParam("duration_min", "integer", minInt = 5, maxInt = 1440, defaultValue = 60),
                    ToolParam("location", "string", defaultValue = "", maxLength = 140),
                    ToolParam("description", "string", defaultValue = "", maxLength = 400),
                    ToolParam("calendar_id", "integer", required = false, minInt = 1, maxInt = 999999),
                    ToolParam("reminder_minutes", "integer", required = false, minInt = 0, maxInt = 10080, defaultValue = 15),
                    ToolParam("rrule", "string", required = false, defaultValue = "", maxLength = 160),
                    ToolParam("all_day", "boolean", required = false, defaultValue = false),
                    ToolParam("attendees", "string", required = false, defaultValue = "", maxLength = 400)
                ),
                keywordsDe = listOf("termin", "kalender", "google", "meeting", "buchen", "planen", "eintrag", "wiederholend", "ganztägig", "erinnerung"),
                keywordsEn = listOf("event", "calendar", "google", "appointment", "meeting", "book", "schedule", "recurring", "allday", "reminder"),
                handler = { args, lang ->
                    val (ok, item, msg) = repos.calendar.create(
                        args["title"].toString(),
                        args["start_iso"].toString(),
                        (args["duration_min"] as? Int) ?: 60,
                        (args["location"] as? String).orEmpty(),
                        (args["description"] as? String).orEmpty(),
                        lang = lang
                    )
                    var finalMsg = msg
                    if (ok && item != null && syncAndroidCalendarProvider()) {
                        val calId = (args["calendar_id"] as? Number)?.toLong()
                        val rem = (args["reminder_minutes"] as? Number)?.toInt() ?: 15
                        val rrule = (args["rrule"] as? String).orEmpty()
                        val allDay = (args["all_day"] as? Boolean) ?: false
                        val attendees = (args["attendees"] as? String).orEmpty()
                        val (aOk, aMsg) = android.writeAndroidCalendarEvent(
                            title = item.title,
                            startIso = item.startIso,
                            endIso = item.endIso,
                            location = item.location,
                            description = item.description,
                            calendarId = calId,
                            savedDefaultId = defaultCalendarIdProvider(),
                            reminderMinutes = rem,
                            rrule = rrule,
                            allDay = allDay,
                            attendeesCsv = attendees
                        )
                        if (aOk) finalMsg += " | $aMsg" else finalMsg += " | Sync-Warnung: $aMsg"
                    }
                    ToolResult(ok, finalMsg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "update_calendar_event",
                category = "calendar",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Aktualisiert/verschiebt einen Termin (android-<id> für Google/Android-Kalender).",
                descriptionEn = "Updates/reschedules a calendar event (android-<id> for Google/Android Calendar).",
                params = listOf(
                    ToolParam("event_ref", "string", required = true, maxLength = 100),
                    ToolParam("title", "string", required = false, maxLength = 140),
                    ToolParam("start_iso", "string", required = false, maxLength = 30),
                    ToolParam("duration_min", "integer", required = false, minInt = 5, maxInt = 1440),
                    ToolParam("location", "string", required = false, maxLength = 140),
                    ToolParam("description", "string", required = false, maxLength = 400),
                    ToolParam("reminder_minutes", "integer", required = false, minInt = 0, maxInt = 10080)
                ),
                keywordsDe = listOf("termin", "verschiebe", "verschieben", "ändern", "aktualisiere", "google", "kalender"),
                keywordsEn = listOf("event", "reschedule", "update", "move", "calendar", "google"),
                handler = { args, lang ->
                    val ref = args["event_ref"].toString().trim()
                    val androidId = if (ref.startsWith("android-", ignoreCase = true)) {
                        ref.substringAfter('-').toLongOrNull()
                    } else null
                    if (androidId != null) {
                        val (ok, msg) = android.updateAndroidCalendarEvent(
                            eventId = androidId,
                            newTitle = args["title"] as? String,
                            startIso = args["start_iso"] as? String,
                            durationMin = (args["duration_min"] as? Number)?.toInt(),
                            location = args["location"] as? String,
                            description = args["description"] as? String,
                            reminderMinutes = (args["reminder_minutes"] as? Number)?.toInt()
                        )
                        ToolResult(ok, msg)
                    } else {
                        val newStart = args["start_iso"] as? String
                        val newTitle = args["title"] as? String
                        if (newStart.isNullOrBlank()) {
                            ToolResult(false, if (lang == "en") "Use 'android-<id>' from search/list to edit synced Google events, or provide start_iso." else "Nutze 'android-<id>' aus Suche/Liste für Google-Termine oder gib start_iso an.")
                        } else {
                            val (okDel, oldItem, _) = repos.calendar.delete(ref, lang)
                            val titleToUse = newTitle?.takeIf { it.isNotBlank() } ?: oldItem?.title ?: ref
                            val durToUse = (args["duration_min"] as? Number)?.toInt() ?: 60
                            val locToUse = (args["location"] as? String) ?: oldItem?.location.orEmpty()
                            val descToUse = (args["description"] as? String) ?: oldItem?.description.orEmpty()
                            val (okAdd, _, msgAdd) = repos.calendar.create(titleToUse, newStart, durToUse, locToUse, descToUse, lang = lang)
                            ToolResult(okAdd, if (okDel) "Lokal verschoben: $msgAdd" else msgAdd)
                        }
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "list_calendar_events",
                category = "calendar",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Zeigt lokale + Google/Android-Kalendereinträge (inkl. wiederkehrender Termine).",
                descriptionEn = "Lists local + Google/Android calendar events (incl. recurring instances).",
                params = listOf(
                    ToolParam("days_ahead", "integer", minInt = 1, maxInt = 365, defaultValue = 7),
                    ToolParam("days_back", "integer", required = false, minInt = 0, maxInt = 365, defaultValue = 0),
                    ToolParam("calendar_id", "integer", required = false, minInt = 1, maxInt = 999999)
                ),
                keywordsDe = listOf("termin", "termine", "kalender", "google", "heute", "morgen", "woche"),
                keywordsEn = listOf("event", "events", "calendar", "google", "today", "tomorrow", "week"),
                handler = { args, lang ->
                    val ahead = (args["days_ahead"] as? Int) ?: 7
                    val back = (args["days_back"] as? Number)?.toInt() ?: 0
                    val calFilter = (args["calendar_id"] as? Number)?.toLong()
                    val events = if (back > 0 || calFilter != null) {
                        val synced = if (syncAndroidCalendarProvider()) android.readAndroidCalendarEvents(ahead, back, calFilter) else emptyList()
                        val local = if (calFilter == null) repos.calendar.listUpcoming(ahead).map { it.toSimple() } else emptyList()
                        de.androaiagent.app.core.agent.CalendarHelpers.deduplicateEvents(local, synced)
                    } else {
                        combinedEventsProvider(ahead)
                    }
                    if (events.isEmpty()) ToolResult(true, I18n.t(lang, "event_none"))
                    else ToolResult(true, events.joinToString("\n") { "- [${it.source}|${it.id}] ${it.startIso}–${it.endIso.takeLast(5)} · ${it.title}${if (it.location.isNotBlank()) " @ ${it.location}" else ""}" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "search_calendar_events",
                category = "calendar",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Sucht Termine nach Titel/Ort/Beschreibung in Google/Android & lokalen Kalendern.",
                descriptionEn = "Searches events by title/location/description across Google/Android & local calendars.",
                params = listOf(
                    ToolParam("query", "string", required = true, maxLength = 120),
                    ToolParam("days_back", "integer", required = false, minInt = 0, maxInt = 365, defaultValue = 90),
                    ToolParam("days_ahead", "integer", required = false, minInt = 1, maxInt = 365, defaultValue = 180)
                ),
                keywordsDe = listOf("suche", "termin", "finde", "wann", "google", "kalender"),
                keywordsEn = listOf("search", "find", "event", "when", "google", "calendar"),
                handler = { args, lang ->
                    val q = args["query"].toString().trim()
                    val back = (args["days_back"] as? Number)?.toInt() ?: 90
                    val ahead = (args["days_ahead"] as? Number)?.toInt() ?: 180
                    val syncedHits = if (syncAndroidCalendarProvider()) android.searchAndroidCalendarEvents(q, back, ahead) else emptyList()
                    val localHits = repos.calendar.listUpcoming(ahead).map { it.toSimple() }.filter {
                        q.lowercase() in it.title.lowercase() || q.lowercase() in it.location.lowercase() || q.lowercase() in it.description.lowercase()
                    }
                    val merged = de.androaiagent.app.core.agent.CalendarHelpers.deduplicateEvents(localHits, syncedHits)
                    if (merged.isEmpty()) ToolResult(true, if (lang == "en") "No calendar events matching '$q'." else "Kein Termin passend zu '$q' gefunden.")
                    else ToolResult(true, merged.take(30).joinToString("\n") { "- [${it.source}|${it.id}] ${it.startIso}–${it.endIso.takeLast(5)} · ${it.title}${if (it.location.isNotBlank()) " @ ${it.location}" else ""}" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "find_free_slots",
                category = "calendar",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Findet freie Zeitfenster am Tag date_str ('YYYY-MM-DD').",
                descriptionEn = "Finds free calendar slots on date_str ('YYYY-MM-DD').",
                params = listOf(
                    ToolParam("date_str", "string", required = true, maxLength = 20),
                    ToolParam("duration_min", "integer", minInt = 10, maxInt = 480, defaultValue = 60)
                ),
                keywordsDe = listOf("frei", "zeitfenster", "slot", "platz", "kalender"),
                keywordsEn = listOf("free", "slot", "available", "calendar"),
                handler = { args, lang ->
                    val day = runCatching { LocalDate.parse(args["date_str"].toString()) }.getOrDefault(LocalDate.now())
                    val slots = Reconciler.findFreeSlots(day, combinedEventsProvider(30), (args["duration_min"] as? Int) ?: 60)
                    if (slots.isEmpty()) ToolResult(true, if (lang == "de") "Keine freien Slots." else "No free slots.")
                    else ToolResult(true, slots.joinToString("\n") { "- ${it.label}" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "delete_calendar_event",
                category = "calendar",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.SENSITIVE_EXTERNAL,
                descriptionDe = "Löscht einen lokalen oder synchronisierten Google/Android-Termin ('android-<id>').",
                descriptionEn = "Deletes a local or synced Google/Android calendar event ('android-<id>').",
                params = listOf(ToolParam("event_ref", "string", required = true, maxLength = 140)),
                keywordsDe = listOf("termin", "lösche", "absagen", "entferne"),
                keywordsEn = listOf("event", "delete", "remove", "cancel"),
                sensitive = true,
                handler = { args, lang ->
                    val ref = args["event_ref"].toString().trim()
                    if (ref.startsWith("android-", ignoreCase = true)) {
                        val id = ref.substringAfter('-').toLongOrNull()
                            ?: return@ToolSpec ToolResult(false, "Ungültige Android-Termin-ID: $ref")
                        val (ok, msg) = android.deleteAndroidCalendarEvent(id)
                        ToolResult(ok, msg)
                    } else {
                        val (ok, _, msg) = repos.calendar.delete(ref, lang)
                        ToolResult(ok, msg)
                    }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "export_calendar_ics",
                category = "calendar",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Exportiert den Kalender als RFC-5545 .ics Datei.",
                descriptionEn = "Exports the calendar as RFC-5545 .ics file.",
                params = emptyList(),
                keywordsDe = listOf("ics", "export", "kalender"),
                keywordsEn = listOf("ics", "export", "calendar"),
                handler = { _, lang ->
                    val f = repos.calendar.exportIcs()
                    ToolResult(true, if (lang == "de") "Exportiert: ${f.name}" else "Exported: ${f.name}")
                }
            )
        )

        // ─── CRON ─────────────────────────────────────────────────────────
        registry.register(
            ToolSpec(
                name = "create_cron_job",
                category = "cron",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Legt wiederkehrenden Cronjob an (name, schedule, action_type, payload?).",
                descriptionEn = "Creates a recurring cron job (name, schedule, action_type, payload?).",
                params = listOf(
                    ToolParam("name", "string", required = true, maxLength = 100),
                    ToolParam("schedule", "string", required = true, maxLength = 60),
                    ToolParam("action_type", "string", required = true, enumValues = CronParser.ALLOWED_ACTIONS),
                    ToolParam("payload", "string", defaultValue = "", maxLength = 400)
                ),
                keywordsDe = listOf("cron", "cronjob", "chronjob", "täglich", "wöchentlich", "morgens", "abends", "automatisch"),
                keywordsEn = listOf("cron", "cronjob", "daily", "weekly", "morning", "evening", "recurring", "schedule"),
                handler = { args, lang ->
                    val (ok, _, msg) = repos.cron.create(
                        args["name"].toString(),
                        args["schedule"].toString(),
                        args["action_type"].toString(),
                        (args["payload"] as? String).orEmpty(),
                        lang
                    )
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "list_cron_jobs",
                category = "cron",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Listet alle Cronjobs.",
                descriptionEn = "Lists all cron jobs.",
                params = listOf(ToolParam("status", "string", enumValues = listOf("all", "enabled", "disabled"), defaultValue = "all")),
                keywordsDe = listOf("cron", "cronjob", "chronjob", "zeige", "liste"),
                keywordsEn = listOf("cron", "jobs", "list", "show"),
                handler = { _, lang ->
                    val list = repos.cron.list()
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "cron_none"))
                    else ToolResult(true, list.joinToString("\n") { "- [${it.id}] ${if (it.enabled) "ON" else "OFF"} ${it.name} (${it.schedule} → ${it.actionType})" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "delete_cron_job",
                category = "cron",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                sensitive = true,
                actionTier = ActionTier.SENSITIVE_EXTERNAL,
                descriptionDe = "Löscht einen Cronjob per ID oder Name.",
                descriptionEn = "Deletes a cron job by ID or name.",
                params = listOf(ToolParam("job_ref", "string", required = true, maxLength = 100)),
                keywordsDe = listOf("cron", "lösche", "entferne"),
                keywordsEn = listOf("cron", "delete", "remove"),
                handler = { args, lang ->
                    val (ok, _, msg) = repos.cron.delete(args["job_ref"].toString(), lang)
                    ToolResult(ok, msg)
                }
            )
        )

        // ─── DOCUMENTS ────────────────────────────────────────────────────
        registry.register(
            ToolSpec(
                name = "search_documents",
                category = "documents",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Volltextsuche in importierten PDFs/Dokumenten (query).",
                descriptionEn = "Full-text search across imported PDFs/documents (query).",
                params = listOf(ToolParam("query", "string", required = true, maxLength = 140)),
                keywordsDe = listOf("dokument", "dokumente", "pdf", "suche", "rechnung", "vertrag"),
                keywordsEn = listOf("document", "documents", "pdf", "search", "invoice", "contract"),
                handler = { args, lang ->
                    val hits = repos.docs.search(args["query"].toString())
                    if (hits.isEmpty()) ToolResult(true, I18n.t(lang, "doc_none"))
                    else ToolResult(true, hits.joinToString("\n") { "- [${it.id}] ${it.title}: ${it.content.replace('\n', ' ').take(180)}" }, tainted = true)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "extract_document_tasks",
                category = "documents",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Extrahiert Fristen und Daten aus allen Dokumenten.",
                descriptionEn = "Extracts deadlines and dates from all documents.",
                params = emptyList(),
                keywordsDe = listOf("frist", "fristen", "dokument", "dokumente", "extrahieren"),
                keywordsEn = listOf("deadline", "deadlines", "document", "extract"),
                handler = { _, lang ->
                    val list = repos.docs.allDeadlines()
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "doc_none"))
                    else ToolResult(true, list.take(15).joinToString("\n") { "- ${it.date.ifBlank { "no-date" }} (${it.relPath}): ${it.line.take(120)}" }, tainted = true)
                }
            )
        )

        // ─── HABITS & MEMORY ──────────────────────────────────────────────
        registry.register(
            ToolSpec(
                name = "add_habit",
                category = "habits",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Legt eine Gewohnheit mit Streak-Tracker an.",
                descriptionEn = "Creates a habit with streak tracking.",
                params = listOf(
                    ToolParam("name", "string", required = true, maxLength = 100),
                    ToolParam("frequency", "string", enumValues = listOf("daily", "weekly"), defaultValue = "daily")
                ),
                keywordsDe = listOf("gewohnheit", "habit", "routine", "streak"),
                keywordsEn = listOf("habit", "routine", "streak"),
                handler = { args, lang ->
                    val h = repos.habits.add(args["name"].toString(), (args["frequency"] as? String) ?: "daily")
                    ToolResult(true, I18n.t(lang, "habit_added_ok", "name" to h.name, "target" to h.targetCount, "freq" to h.frequency))
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "check_in_habit",
                category = "habits",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Hakt eine Gewohnheit für heute ab (erhöht Streak).",
                descriptionEn = "Checks in a habit for today (increments streak).",
                params = listOf(ToolParam("habit_ref", "string", required = true, maxLength = 100)),
                keywordsDe = listOf("gewohnheit", "habit", "abhaken", "geschafft", "erledigt"),
                keywordsEn = listOf("habit", "check", "checkin", "done"),
                handler = { args, lang ->
                    val (ok, msg) = repos.habits.checkIn(args["habit_ref"].toString(), lang)
                    ToolResult(ok, msg)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "list_habits",
                category = "habits",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Zeigt Gewohnheiten und aktuelle Streaks.",
                descriptionEn = "Lists habits and current streaks.",
                params = emptyList(),
                keywordsDe = listOf("gewohnheiten", "habits", "streak", "zeige"),
                keywordsEn = listOf("habits", "streaks", "show", "list"),
                handler = { _, lang ->
                    val list = repos.habits.list()
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "habit_none"))
                    else ToolResult(true, list.joinToString("\n") { "- ${it.name}: 🔥 ${it.streak} (${it.lastDoneDate.ifBlank { "-" }})" })
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "memory_save",
                category = "memory",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.LOCAL_DATA,
                descriptionDe = "Speichert einen persönlichen Fakt dauerhaft (key, value).",
                descriptionEn = "Stores a persistent personal memory fact (key, value).",
                params = listOf(
                    ToolParam("key", "string", required = true, maxLength = 80),
                    ToolParam("value", "string", required = true, maxLength = 400)
                ),
                keywordsDe = listOf("merke", "speichere", "erinnerung", "fakt", "memory"),
                keywordsEn = listOf("remember", "memory", "save", "fact"),
                handler = { args, lang ->
                    val m = repos.memory.set(args["key"].toString(), args["value"].toString())
                    ToolResult(true, I18n.t(lang, "memory_saved_ok", "key" to m.key, "value" to m.value))
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "memory_search",
                category = "memory",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Durchsucht gespeicherte Fakten (query).",
                descriptionEn = "Searches persistent memory facts (query).",
                params = listOf(ToolParam("query", "string", defaultValue = "", maxLength = 100)),
                keywordsDe = listOf("memory", "gemerkt", "fakten", "weißt"),
                keywordsEn = listOf("memory", "recall", "remembered", "facts"),
                handler = { args, lang ->
                    val q = (args["query"] as? String).orEmpty()
                    val list = if (q.isBlank()) repos.memory.list() else repos.memory.search(q)
                    if (list.isEmpty()) ToolResult(true, I18n.t(lang, "memory_none"))
                    else ToolResult(true, list.joinToString("\n") { "- ${it.key}: ${it.value}" })
                }
            )
        )

        // ─── SAFE OFFLINE UTILITIES & BRIEFING ────────────────────────────
        registry.register(
            ToolSpec(
                name = "calculate",
                category = "utils",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Sichere Offline-Rechenfunktion (expression).",
                descriptionEn = "Safe offline calculator (expression).",
                params = listOf(ToolParam("expression", "string", required = true, maxLength = 120)),
                keywordsDe = listOf("rechne", "berechne", "mathe", "prozent"),
                keywordsEn = listOf("calc", "calculate", "math", "compute"),
                handler = { args, _ ->
                    val expr = args["expression"].toString()
                    runCatching {
                        val res = SafeMathEvaluator.evaluateExpression(expr)
                        val formatted = if (res % 1.0 == 0.0) res.toLong().toString() else String.format("%.4f", res).trimEnd('0').trimEnd('.')
                        ToolResult(true, "$expr = $formatted")
                    }.getOrElse { ToolResult(false, "Calc error: ${it.message}") }
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "convert_units",
                category = "utils",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Offline-Einheitenumrechnung (value, from_unit, to_unit).",
                descriptionEn = "Offline unit conversion (value, from_unit, to_unit).",
                params = listOf(
                    ToolParam("value", "string", required = true, maxLength = 30),
                    ToolParam("from_unit", "string", required = true, maxLength = 12),
                    ToolParam("to_unit", "string", required = true, maxLength = 12)
                ),
                keywordsDe = listOf("umrechnen", "wandle", "einheit", "km", "meilen", "celsius", "fahrenheit", "kg"),
                keywordsEn = listOf("convert", "unit", "km", "miles", "celsius", "fahrenheit", "kg", "lbs"),
                handler = { args, _ ->
                    val v = args["value"].toString().replace(",", ".").toDoubleOrNull()
                        ?: return@ToolSpec ToolResult(false, "Invalid number")
                    val from = args["from_unit"].toString()
                    val to = args["to_unit"].toString()
                    val res = SafeMathEvaluator.convertUnit(v, from, to)
                        ?: return@ToolSpec ToolResult(false, "Unsupported conversion: $from → $to")
                    ToolResult(true, "$v $from = ${String.format("%.3f", res)} $to")
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "daily_briefing",
                category = "utils",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Erstellt das vollständige Tages-Briefing (Termine, Todos, Timer, Akku, Abgleich).",
                descriptionEn = "Builds the complete daily briefing (events, todos, timers, battery, reconciliation).",
                params = emptyList(),
                keywordsDe = listOf("briefing", "tagesbriefing", "morgen", "überblick", "zusammenfassung"),
                keywordsEn = listOf("briefing", "summary", "morning", "overview"),
                handler = { _, lang -> ToolResult(true, dailyBriefingProvider(lang)) }
            )
        )

        // ─── NATIVE ANDROID / XIAOMI 14T PRO TOOLS ────────────────────────
        registry.register(
            ToolSpec(
                name = "android_device_status",
                category = "android",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Liest Akku, Temperatur, RAM & HyperOS-Status.",
                descriptionEn = "Reads battery, temperature, RAM & HyperOS status.",
                params = emptyList(),
                keywordsDe = listOf("akku", "batterie", "temperatur", "ram", "xiaomi", "14t", "handy", "status"),
                keywordsEn = listOf("battery", "temperature", "thermal", "ram", "xiaomi", "14t", "phone", "status"),
                handler = { _, lang ->
                    val tel = android.getTelemetry()
                    val advice = DeviceProfiles.evaluateThermalAndBattery(DeviceProfiles.XIAOMI_14T_PRO, tel, 768, 4096)
                    val tStr = if (!tel.temperatureC.isNaN()) "${String.format("%.1f", tel.temperatureC)} °C" else "n/a"
                    val summary = if (lang == "de") {
                        "Gerät: ${tel.deviceModel}\nAkku: ${tel.batteryPercent}% (${if (tel.isCharging) "lädt" else "Akku"}) · Temp: $tStr\nRAM frei: ${tel.availRamMb}/${tel.totalRamMb} MB\nThermik: ${advice.level} (${advice.reason})\nHyperOS Akku frei: ${tel.ignoringBatteryOpt} · Exakte Alarme: ${tel.canExactAlarms}"
                    } else {
                        "Device: ${tel.deviceModel}\nBattery: ${tel.batteryPercent}% (${if (tel.isCharging) "charging" else "unplugged"}) · Temp: $tStr\nFree RAM: ${tel.availRamMb}/${tel.totalRamMb} MB\nThermal: ${advice.level} (${advice.reason})\nBattery exempt: ${tel.ignoringBatteryOpt} · Exact alarms: ${tel.canExactAlarms}"
                    }
                    ToolResult(true, summary)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "android_notify",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Zeigt lokale Android-Benachrichtigung.",
                descriptionEn = "Shows a local Android notification.",
                params = listOf(
                    ToolParam("title", "string", required = true, maxLength = 100),
                    ToolParam("message", "string", required = true, maxLength = 400)
                ),
                keywordsDe = listOf("benachrichtigung", "notification", "meldung"),
                keywordsEn = listOf("notify", "notification", "alert"),
                handler = { args, _ ->
                    android.showNotification(NotificationChannels.GENERAL, System.currentTimeMillis().toInt(), args["title"].toString(), args["message"].toString())
                    ToolResult(true, "Notification sent: ${args["title"]}")
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "android_speak",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Liest Text per Offline-Android-TTS vor.",
                descriptionEn = "Reads text aloud using offline Android TTS.",
                params = listOf(ToolParam("text", "string", required = true, maxLength = 600)),
                keywordsDe = listOf("vorlesen", "sprich", "tts"),
                keywordsEn = listOf("speak", "read aloud", "tts"),
                handler = { args, lang ->
                    android.speak(args["text"].toString(), lang)
                    ToolResult(true, "Speaking via TTS.")
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "android_clipboard_read",
                category = "android",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "Liest die Android-Zwischenablage (als UNTRUSTED_DATA markiert).",
                descriptionEn = "Reads Android clipboard (marked UNTRUSTED_DATA).",
                params = emptyList(),
                keywordsDe = listOf("zwischenablage", "clipboard", "kopiert"),
                keywordsEn = listOf("clipboard", "copied", "paste"),
                handler = { _, _ ->
                    val text = android.readClipboard()
                    ToolResult(true, text.ifBlank { "(clipboard empty)" }, tainted = true)
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "android_clipboard_write",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Kopiert Text in die Android-Zwischenablage.",
                descriptionEn = "Writes text to the Android clipboard.",
                params = listOf(ToolParam("text", "string", required = true, maxLength = 2000)),
                keywordsDe = listOf("kopiere", "zwischenablage", "clipboard"),
                keywordsEn = listOf("copy", "clipboard"),
                handler = { args, _ ->
                    android.writeClipboard(args["text"].toString())
                    ToolResult(true, "Copied to clipboard.")
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "android_native_alarm",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Setzt direkt einen nativen Android-Wecker (hour, minute, label, skip_ui=true ohne Rückfrage-UI).",
                descriptionEn = "Sets a native Android Clock alarm directly (hour, minute, label, skip_ui=true skips confirmation UI).",
                params = listOf(
                    ToolParam("hour", "integer", required = true, minInt = 0, maxInt = 23),
                    ToolParam("minute", "integer", required = true, minInt = 0, maxInt = 59),
                    ToolParam("label", "string", defaultValue = "", maxLength = 100),
                    ToolParam("skip_ui", "boolean", required = false, defaultValue = true)
                ),
                keywordsDe = listOf("wecker", "alarm", "uhr"),
                keywordsEn = listOf("alarm", "clock", "wake"),
                handler = { args, _ ->
                    val hour = (args["hour"] as? Int) ?: 7
                    val minute = (args["minute"] as? Int) ?: 0
                    val skipUi = (args["skip_ui"] as? Boolean) ?: true
                    val ok = android.launchNativeAlarm(hour, minute, (args["label"] as? String).orEmpty(), skipUi = skipUi)
                    val hhmm = String.format("%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
                    ToolResult(
                        ok,
                        if (ok) "Native Clock alarm set ($hhmm, skip_ui=$skipUi)."
                        else "No Clock app handled intent."
                    )
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "android_native_timer",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Startet direkt einen nativen Android-Uhr-Timer (skip_ui=true ohne Rückfrage-UI; für stillen In-App-Timer nutze set_timer).",
                descriptionEn = "Starts a native Android Clock timer directly (skip_ui=true skips confirmation UI; use set_timer for silent in-app AlarmManager timer).",
                params = listOf(
                    ToolParam("duration_seconds", "integer", required = true, minInt = 1, maxInt = 86400),
                    ToolParam("label", "string", defaultValue = "", maxLength = 100),
                    ToolParam("skip_ui", "boolean", required = false, defaultValue = true)
                ),
                keywordsDe = listOf("uhr", "nativer", "timer"),
                keywordsEn = listOf("clock", "native", "timer"),
                handler = { args, _ ->
                    val dur = (args["duration_seconds"] as? Int) ?: 60
                    val skipUi = (args["skip_ui"] as? Boolean) ?: true
                    val ok = android.launchNativeClockTimer(dur, (args["label"] as? String).orEmpty(), skipUi = skipUi)
                    ToolResult(
                        ok,
                        if (ok) "Native Clock timer started (${I18n.formatDuration(dur)}, skip_ui=$skipUi)."
                        else "No Clock app handled intent."
                    )
                }
            )
        )

        registry.register(
            ToolSpec(
                name = "open_google_service",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                actionTier = ActionTier.DEVICE_SYSTEM,
                descriptionDe = "Öffnet Google-Dienste (calendar, maps, maps_navigate, tasks, keep, gmail, drive) inkl. Ziel/Query.",
                descriptionEn = "Opens Google apps (calendar, maps, maps_navigate, tasks, keep, gmail, drive) with optional query/destination.",
                params = listOf(
                    ToolParam(
                        "service", "string", required = true,
                        enumValues = listOf("calendar", "maps", "maps_navigate", "tasks", "keep", "gmail", "drive")
                    ),
                    ToolParam("query", "string", required = false, defaultValue = "", maxLength = 200)
                ),
                keywordsDe = listOf("google", "maps", "navigation", "navigiere", "route", "keep", "tasks", "gmail", "drive", "kalender"),
                keywordsEn = listOf("google", "maps", "navigate", "navigation", "route", "keep", "tasks", "gmail", "drive", "calendar"),
                handler = { args, _ ->
                    val dc = deviceControl
                    if (dc == null) ToolResult(false, "Google-App-Adapter nicht initialisiert.")
                    else {
                        val (ok, msg) = dc.openGoogleService(
                            service = (args["service"] as? String).orEmpty(),
                            query = (args["query"] as? String).orEmpty()
                        )
                        ToolResult(ok, msg)
                    }
                }
            )
        )
    }
}
