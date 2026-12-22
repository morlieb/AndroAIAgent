package de.androaiagent.app.core.i18n

object I18n {
    private val deCues = setOf(
        "der", "die", "das", "ein", "eine", "einen", "einem", "einer", "und", "oder", "aber", "nicht",
        "bitte", "danke", "hallo", "guten", "ich", "du", "wir", "mein", "meine", "meinen", "für", "mit",
        "von", "auf", "aus", "bei", "nach", "über", "stelle", "stell", "setze", "starte", "erstelle",
        "schreibe", "merke", "speichere", "suche", "zeige", "liste", "lösche", "brich", "abbrechen",
        "stoppe", "notiz", "notizen", "minute", "minuten", "sekunde", "sekunden", "stunde", "stunden",
        "wecker", "welche", "was", "wie", "wann", "wo", "heute", "morgen", "jetzt", "dann", "dazu",
        "namens", "titel", "inhalt", "anhängen", "ergänze", "hinzu", "termin", "termine", "kalender",
        "aufgabe", "aufgaben", "abgleichen", "abgleich", "dokument", "dokumente", "frist", "fristen",
        "gewohnheit", "erinnere", "akku", "temperatur", "wieviel", "rechne", "umrechnen", "woche"
    )

    private val enCues = setOf(
        "the", "a", "an", "and", "or", "but", "not", "please", "thanks", "hello", "hi", "hey",
        "my", "your", "our", "for", "with", "from", "about", "into", "set", "start", "create", "make",
        "write", "save", "remember", "take", "search", "find", "show", "list", "cancel", "stop",
        "delete", "append", "add", "check", "note", "notes", "minute", "minutes", "second", "seconds",
        "hour", "hours", "called", "named", "titled", "what", "which", "when", "where", "how",
        "running", "active", "today", "tomorrow", "now", "then", "event", "events", "calendar",
        "appointment", "todo", "todos", "task", "tasks", "reconcile", "compare", "document", "docs",
        "deadline", "habit", "remind", "battery", "temperature", "calculate", "convert", "week"
    )

    private val wordRegex = Regex("[a-zA-ZäöüÄÖÜß]+")

    fun detectLanguage(text: String, defaultLang: String = "de"): String {
        if (text.isBlank()) return if (defaultLang == "en") "en" else "de"
        val lowered = text.lowercase()
        var deScore = if (lowered.any { it in "äöüß" }) 2 else 0
        var enScore = 0
        for (m in wordRegex.findAll(lowered)) {
            val w = m.value
            if (w in deCues) deScore++
            if (w in enCues) enScore++
        }
        return when {
            deScore > enScore -> "de"
            enScore > deScore -> "en"
            defaultLang == "en" -> "en"
            else -> "de"
        }
    }

    fun formatDuration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format("%02d:%02d:%02d", h, m, sec)
        else String.format("%02d:%02d", m, sec)
    }

    fun t(lang: String, key: String, vararg args: Pair<String, Any?>): String {
        val table = if (lang == "en") en else de
        var msg = table[key] ?: en[key] ?: de[key] ?: key
        for ((k, v) in args) {
            msg = msg.replace("{$k}", v?.toString() ?: "")
        }
        return msg
    }

    private val de = mapOf(
        "status_routing" to "Wähle relevante Tools ({tools})…",
        "status_fast_path" to "Fast-Path erkannt → {tool}",
        "status_thinking" to "[{step}/{max}] Modell läuft…",
        "status_thinking_tps" to "[{step}/{max}] Fertig ({tps} tok/s)",
        "status_policy" to "Prüfe Policy für '{tool}'…",
        "status_waiting_approval" to "Warte auf Freigabe für '{tool}'…",
        "status_executing" to "Führe '{tool}' aus…",
        "status_retry" to "AndroAIAgent nicht bereit ({reason}) – Retry {attempt}/{max}…",
        "status_fallback" to "Kein JSON-Schema unterstützt – wechsle auf <tool_call>-Protokoll.",
        "status_compacting" to "Kontext ~{pct}% → verdichte in Checkpoint…",
        "status_thermal" to "Thermik-/Akku-Schutz ({reason}) → Cooldown {ms}ms.",
        "policy_forbidden" to "Aktion '{tool}' durch Sicherheits-Policy blockiert: {reason}",
        "policy_offline" to "Netzwerk-Tool '{tool}' im Offline-First-Modus gesperrt.",
        "policy_invalid_args" to "Ungültige Parameter für '{tool}': {reason}",
        "policy_taint_warning" to "WARNUNG: Externe/nicht vertrauenswürdige Daten im Kontext! Bitte Parameter genau prüfen.",
        "loop_breaker" to "Endlosschleifen-Schutz: '{tool}' wurde mit identischen Parametern bereits aufgerufen. Nutze das vorhandene Ergebnis.",
        "max_steps_reached" to "Maximale Schrittzahl ({max}) erreicht. Bitte konkretisiere die Aufgabe.",
        "action_rejected" to "Aktion '{tool}' wurde abgelehnt.",
        "task_paused" to "Aufgabe '{id}' sicher pausiert (AndroAIAgent nicht erreichbar). Sobald AndroAIAgent läuft, kannst du sie fortsetzen.",
        "llm_error" to "AndroAIAgent-Fehler: {err}. Fast-Path-Aktionen (Timer, Notizen, Todos, Kalender, Abgleich, Mathe) funktionieren offline weiter.",
        "timer_set_ok" to "Timer gestartet: {label} ({duration}) · läuft ab um {expires} [ID: {id}].",
        "timer_cancelled_ok" to "Timer abgebrochen: {label} [ID: {id}].",
        "timer_not_found" to "Kein aktiver Timer gefunden für '{ref}'.",
        "timer_none" to "Keine aktiven Timer.",
        "note_created_ok" to "Notiz erstellt: '{title}' [ID: {id}].",
        "note_appended_ok" to "Notiz ergänzt: '{title}'.",
        "note_not_found" to "Keine Notiz gefunden für '{ref}'.",
        "note_none" to "Keine Notizen vorhanden.",
        "todo_added_ok" to "Todo angelegt: '{title}' (Fällig: {due}, Priorität: {priority}) [ID: {id}].",
        "todo_updated_ok" to "Todo aktualisiert: '{title}' (Status: {status}, Fällig: {due}).",
        "todo_completed_ok" to "Todo erledigt: '{title}'.",
        "todo_not_found" to "Kein Todo gefunden für '{ref}'.",
        "todo_none" to "Keine Todos gefunden.",
        "event_created_ok" to "Termin gespeichert: '{title}' · {start}–{end} [ID: {id}].",
        "event_conflict" to "Konflikt mit: {conflicts}",
        "event_deleted_ok" to "Termin gelöscht: '{title}'.",
        "event_not_found" to "Kein Termin gefunden für '{ref}'.",
        "event_none" to "Keine Termine im gewählten Zeitraum.",
        "cron_created_ok" to "Cronjob angelegt: '{name}' ({schedule} → {action}) · Nächster Lauf: {next}.",
        "cron_deleted_ok" to "Cronjob gelöscht: '{name}'.",
        "cron_toggled_ok" to "Cronjob '{name}' ist jetzt {state}.",
        "cron_not_found" to "Kein Cronjob gefunden für '{ref}'.",
        "cron_none" to "Keine Cronjobs eingerichtet.",
        "doc_none" to "Keine Dokumente indexiert.",
        "doc_not_found" to "Kein Dokument gefunden für '{ref}'.",
        "habit_added_ok" to "Gewohnheit angelegt: '{name}' (Ziel: {target}×/{freq}).",
        "habit_done_ok" to "Gewohnheit '{name}' heute abgehakt! Serie: {streak} Tage.",
        "habit_none" to "Keine Gewohnheiten angelegt.",
        "memory_saved_ok" to "Gemerkt: [{key}] = {value}",
        "memory_none" to "Keine gespeicherten Fakten.",
        "undo_ok" to "Rückgängig gemacht: {desc}",
        "undo_empty" to "Nichts zum Rückgängigmachen vorhanden.",
        "audit_ok" to "Audit-Hash-Kette integer ({count} Einträge).",
        "audit_broken" to "WARNUNG: Audit-Hash-Kette beschädigt ({count} Einträge)!",
        "share_received" to "Geteilter Inhalt wurde als UNTRUSTED_DATA geladen. Was soll ich damit tun?"
    )

    private val en = mapOf(
        "status_routing" to "Selecting tools ({tools})…",
        "status_fast_path" to "Fast-path matched → {tool}",
        "status_thinking" to "[{step}/{max}] Running model…",
        "status_thinking_tps" to "[{step}/{max}] Done ({tps} tok/s)",
        "status_policy" to "Checking policy for '{tool}'…",
        "status_waiting_approval" to "Waiting for approval for '{tool}'…",
        "status_executing" to "Executing '{tool}'…",
        "status_retry" to "AndroAIAgent busy/unavailable ({reason}) – retry {attempt}/{max}…",
        "status_fallback" to "JSON schema unsupported – switching to <tool_call> protocol.",
        "status_compacting" to "Context ~{pct}% → compacting into checkpoint…",
        "status_thermal" to "Thermal/battery guard ({reason}) → cooldown {ms}ms.",
        "policy_forbidden" to "Action '{tool}' blocked by policy: {reason}",
        "policy_offline" to "Network tool '{tool}' blocked in offline-first mode.",
        "policy_invalid_args" to "Invalid arguments for '{tool}': {reason}",
        "policy_taint_warning" to "WARNING: Untrusted external data in context! Review parameters carefully.",
        "loop_breaker" to "Loop guard: '{tool}' was already called with identical arguments. Use the existing result.",
        "max_steps_reached" to "Reached max steps ({max}). Please make the request more specific.",
        "action_rejected" to "Action '{tool}' was rejected.",
        "task_paused" to "Task '{id}' paused safely (AndroAIAgent unreachable). Resume once AndroAIAgent is back.",
        "llm_error" to "AndroAIAgent error: {err}. Fast-path actions (timers, notes, todos, calendar, reconcile, math) still work offline.",
        "timer_set_ok" to "Timer started: {label} ({duration}) · expires at {expires} [ID: {id}].",
        "timer_cancelled_ok" to "Timer cancelled: {label} [ID: {id}].",
        "timer_not_found" to "No active timer found for '{ref}'.",
        "timer_none" to "No active timers.",
        "note_created_ok" to "Note created: '{title}' [ID: {id}].",
        "note_appended_ok" to "Note updated: '{title}'.",
        "note_not_found" to "No note found for '{ref}'.",
        "note_none" to "No notes saved yet.",
        "todo_added_ok" to "Todo added: '{title}' (Due: {due}, Priority: {priority}) [ID: {id}].",
        "todo_updated_ok" to "Todo updated: '{title}' (Status: {status}, Due: {due}).",
        "todo_completed_ok" to "Todo completed: '{title}'.",
        "todo_not_found" to "No todo found for '{ref}'.",
        "todo_none" to "No todos found.",
        "event_created_ok" to "Event saved: '{title}' · {start}–{end} [ID: {id}].",
        "event_conflict" to "Conflict with: {conflicts}",
        "event_deleted_ok" to "Event deleted: '{title}'.",
        "event_not_found" to "No event found for '{ref}'.",
        "event_none" to "No events in selected range.",
        "cron_created_ok" to "Cron job created: '{name}' ({schedule} → {action}) · Next run: {next}.",
        "cron_deleted_ok" to "Cron job deleted: '{name}'.",
        "cron_toggled_ok" to "Cron job '{name}' is now {state}.",
        "cron_not_found" to "No cron job found for '{ref}'.",
        "cron_none" to "No cron jobs configured.",
        "doc_none" to "No documents indexed yet.",
        "doc_not_found" to "No document found for '{ref}'.",
        "habit_added_ok" to "Habit added: '{name}' (Target: {target}×/{freq}).",
        "habit_done_ok" to "Habit '{name}' checked in today! Streak: {streak} days.",
        "habit_none" to "No habits configured.",
        "memory_saved_ok" to "Remembered: [{key}] = {value}",
        "memory_none" to "No saved memory facts.",
        "undo_ok" to "Undone: {desc}",
        "undo_empty" to "Nothing to undo.",
        "audit_ok" to "Audit hash chain intact ({count} entries).",
        "audit_broken" to "WARNING: Audit hash chain broken ({count} entries)!",
        "share_received" to "Shared content loaded as UNTRUSTED_DATA. What would you like me to do with it?"
    )
}
