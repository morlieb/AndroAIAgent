package de.androaiagent.app.core.agent

import java.time.LocalDate

data class FastPathMatch(
    val toolName: String,
    val args: Map<String, Any>
)

object HybridDispatcher {
    private val multiStepRegex = Regex(
        "\\b(und\\s+(?:stell|setz|start|erstell|schreib|such|zeig|mach|prüf|plan|buch)|" +
            "dann\\s+|danach\\s+|anschließend\\s+|passend(?:en|e)?|" +
            "and\\s+(?:then|set|start|create|write|search|check|make|book|schedule)|" +
            "from\\s+(?:my|the)\\s+note|based\\s+on|after\\s+reading)\\b",
        RegexOption.IGNORE_CASE
    )

    private val durationPairRegex = Regex(
        "(\\d+(?:[.,]\\d+)?|eine[rn]?|ein|one|half\\s+a|a)\\s*" +
            "(stunden?|std\\.?|hours?|hrs?|h|minuten?|min\\.?|minutes?|mins?|m|sekunden?|sek\\.?|seconds?|secs?|sec|s)\\b",
        RegexOption.IGNORE_CASE
    )

    private val timerWordRegex = Regex("\\b(timer|wecker|countdown|alarm)\\b", RegexOption.IGNORE_CASE)
    private val listTimersRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:zeig(?:e)?|list(?:e)?|welche|show|check|what(?:'s|\\s+are)?)\\s+(?:mir\\s+)?(?:alle\\s+|all\\s+|meine\\s+|my\\s+|aktiven?\\s+|active\\s+|laufenden?\\s+|running\\s+)?(?:timers?|wecker)(?:\\s+(?:laufen|active|running))?\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val cancelTimerRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:brich|stoppe|stopp|lösche|cancel|stop|delete|abort)\\s+(?:den\\s+|the\\s+|my\\s+|meinen\\s+)?(?:timer|wecker)(?:\\s+(?:für|for|named|called|namens)?\\s*(.+?))?\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val listNotesRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:zeig(?:e)?|list(?:e)?|show|get)\\s+(?:mir\\s+)?(?:alle\\s+|all\\s+|meine\\s+|my\\s+)?(?:notizen|notes)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val createNoteRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:erstelle?\\s+(?:eine\\s+)?(?:neue\\s+)?notiz|neue\\s+notiz|notiz\\s+erstellen|notiere|create\\s+(?:a\\s+)?(?:new\\s+)?note|new\\s+note|take\\s+a\\s+note|write\\s+(?:a\\s+)?note)\\s*(.+?)\\s*$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val listTodosRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:zeig(?:e)?|list(?:e)?|show|get)\\s+(?:mir\\s+)?(?:alle\\s+|all\\s+|meine\\s+|my\\s+|offenen?\\s+|open\\s+)?(?:todos?|aufgaben|tasks?)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val addTodoRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:todo|aufgabe|add\\s+todo|new\\s+todo|add\\s+task|new\\s+task)\\s*[:\\-]?\\s*(.+?)\\s*$", RegexOption.IGNORE_CASE)
    private val completeTodoRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:(?:hake|markiere)\\s+(?:das\\s+todo\\s+|todo\\s+|aufgabe\\s+)?[\"“']?(.+?)[\"”']?\\s+(?:als\\s+)?(?:erledigt|fertig)(?:\\s+ab)?|(?:complete|finish|close)\\s+(?:the\\s+)?(?:todo|task)\\s+[\"“']?(.+?)[\"”']?)\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val reconcileRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:gleiche?\\s+.*?(?:todos?|aufgaben).*?(?:ab|termine|kalender|dokumente)|abgleich\\b.*?(?:todos?|termine|kalender|dokumente)|reconcile\\b.*?(?:todos?|tasks?|calendar|documents?|docs?))\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val autoPlanRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:tagesplan|plane\\s+(?:meinen\\s+)?tag|plan\\s+my\\s+day|auto[-\\s]?plan)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val briefingRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:tages[\\s-]?briefing|daily\\s+briefing|briefing|morgen[\\s-]?briefing)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val listEventsRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:zeig(?:e)?|list(?:e)?|show|check|welche)\\s+(?:mir\\s+)?(?:alle\\s+|all\\s+|meine\\s+|my\\s+)?(?:termine|kalender|events?|appointments?)(?:\\s+(?:heute|morgen|today|tomorrow))?\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val listCronRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:zeig(?:e)?|list(?:e)?|show)\\s+(?:mir\\s+)?(?:alle\\s+|all\\s+|meine\\s+|my\\s+)?(?:cronjobs?|chronjobs?|cron\\s+jobs?)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val listHabitsRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:zeig(?:e)?|list(?:e)?|show)\\s+(?:mir\\s+)?(?:alle\\s+|all\\s+|meine\\s+|my\\s+)?(?:habits?|gewohnheiten)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val deviceStatusRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:akku(?:status)?|batterie(?:status)?|battery(?:\\s+status)?|device\\s+status|handy\\s+status|temperatur)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val nowPlayingRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:was\\s+läuft(?:\\s+gerade)?|welcher\\s+(?:song|titel|track)\\s+läuft(?:\\s+gerade)?|now\\s+playing|what(?:'s|\\s+is)\\s+playing(?:\\s+right\\s+now)?)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val mediaPauseRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:musik|song|wiedergabe|video|media|music)?\\s*(?:pausier(?:e|en)?|pause)\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val mediaPlayRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:musik|song|wiedergabe|media|music)\\s+(?:fortsetzen|weiter|starten|play|resume)\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val mediaNextRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:nächste[rn]?\\s+(?:song|titel|track)|skip(?:\\s+song|\\s+track)?|next\\s+(?:song|track)|musik\\s+weiter)\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val mediaPrevRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:vorherige[rn]?\\s+(?:song|titel|track)|letzte[rn]?\\s+(?:song|titel|track)|previous\\s+(?:song|track)|prev\\s+track)\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val mediaStopRegex = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:musik|wiedergabe|media|music)\\s+(?:stopp(?:en)?|stop|aus)\\s*[.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val youtubeSearchRegex = Regex(
        "^\\s*(?:bitte\\s+|please\\s+)?(?:(?:such(?:e)?|find(?:e)?|spiel(?:e)?|öffn(?:e)?|zeig(?:e)?|search|find|play|open|watch)\\s+)?(?:auf\\s+|in\\s+|on\\s+)?(youtube\\s+music|yt\\s+music|youtube)\\s*(?:nach\\s+|for\\s+|video\\s+|song\\s+|[:\\-])?\\s*(.+?)\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val youtubeTrailingRegex = Regex(
        "^\\s*(?:bitte\\s+|please\\s+)?(?:such(?:e)?|find(?:e)?|spiel(?:e)?|öffn(?:e)?|search|find|play|watch)\\s+(?:nach\\s+|for\\s+)?(.+?)\\s+(?:auf|in|on)\\s+(youtube\\s+music|yt\\s+music|youtube)\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val spotifyLeadingRegex = Regex(
        "^\\s*(?:bitte\\s+|please\\s+)?(?:(?:such(?:e)?|find(?:e)?|spiel(?:e)?|öffn(?:e)?|search|find|play|open)\\s+)?(?:auf\\s+|in\\s+|on\\s+)?spotify\\s*(?:nach\\s+|for\\s+|song\\s+|[:\\-])?\\s*(.+?)\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val spotifyTrailingRegex = Regex(
        "^\\s*(?:bitte\\s+|please\\s+)?(?:such(?:e)?|find(?:e)?|spiel(?:e)?|öffn(?:e)?|search|find|play)\\s+(?:nach\\s+|for\\s+)?(.+?)\\s+(?:auf|in|on)\\s+spotify\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val mapsNavigateRegex = Regex(
        "^\\s*(?:bitte\\s+|please\\s+)?(?:navigier(?:e)?\\s+(?:mich\\s+)?(?:nach|zu|zum|zur)|route\\s+(?:nach|zu|zum|zur)|navigate\\s+to|directions\\s+to)\\s+(.+?)\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val fastPathQuestionGuard = Regex("\\b(wie|warum|was\\s+ist|erklär\\w*|how|why|what\\s+is|explain\\w*)\\b", RegexOption.IGNORE_CASE)
    private val mathRegex = Regex("^\\s*(?:rechne|berechne|calc(?:ulate)?)\\s*[:\\-]?\\s*([0-9+\\-*/^().,\\s%a-zA-Z]+?)\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val convertRegex = Regex("^\\s*(?:rechne|wandle|convert)\\s+(\\d+(?:[.,]\\d+)?)\\s*(km|mi|m|ft|cm|in|kg|lb|lbs|g|oz|c|f|°c|°f|k|l|gal)\\s+(?:in|to|zu)\\s+(km|mi|m|ft|cm|in|kg|lb|lbs|g|oz|c|f|°c|°f|k|l|gal)\\s*(?:um)?\\s*[?.!]*\\s*$", RegexOption.IGNORE_CASE)
    private val isoDateRegex = Regex("\\b(20\\d{2}-\\d{2}-\\d{2})\\b")
    private val deDateRegex = Regex("\\b(\\d{1,2})\\.(\\d{1,2})\\.(20\\d{2})\\b")
    private val prioRegex = Regex("\\((high|medium|low|hoch|mittel|niedrig)\\)", RegexOption.IGNORE_CASE)

    fun parseDurationSeconds(text: String): Int? {
        val lower = text.lowercase()
        if (Regex("\\b(halbe\\s+minute|half\\s+a?\\s*minute)\\b").containsMatchIn(lower)) return 30
        if (Regex("\\b(halbe\\s+stunde|half\\s+an?\\s*hour)\\b").containsMatchIn(lower)) return 1800

        var total = 0.0
        var matched = false
        for (m in durationPairRegex.findAll(lower)) {
            val rawNum = m.groupValues[1].lowercase()
            val unit = m.groupValues[2].lowercase().trimEnd('.')
            val v = when {
                rawNum in setOf("ein", "eine", "einen", "einer", "one", "a") -> 1.0
                "half" in rawNum -> 0.5
                else -> rawNum.replace(",", ".").toDoubleOrNull() ?: continue
            }
            total += when {
                unit.startsWith("h") || unit.startsWith("std") || unit.startsWith("stund") -> v * 3600.0
                unit.startsWith("m") -> v * 60.0
                unit.startsWith("s") -> v
                else -> 0.0
            }
            matched = true
        }
        return if (matched && total > 0) total.toInt().coerceIn(1, 86400) else null
    }

    private fun extractTimerLabel(text: String): String {
        var cleaned = durationPairRegex.replace(text, " ")
        cleaned = Regex("\\b(halbe\\s+minute|half\\s+a?\\s*minute|halbe\\s+stunde|half\\s+an?\\s*hour)\\b", RegexOption.IGNORE_CASE).replace(cleaned, " ")
        cleaned = cleaned.replace(Regex("\\s+"), " ").trim()

        val explicit = listOf(
            Regex("\\b(?:namens|mit\\s+label|label|called|named)\\s+[\"“']?([^\"”',.!?]{1,80})[\"”']?", RegexOption.IGNORE_CASE),
            Regex("\\b(?:für|fuer|for)\\s+[\"“']?([^\"”',.!?]{1,80})[\"”']?", RegexOption.IGNORE_CASE)
        )
        for (re in explicit) {
            val m = re.find(cleaned)
            if (m != null) {
                val cand = m.groupValues[1].trim(' ', '.', '!', '?', ':', '-')
                if (cand.isNotEmpty() && cand.lowercase() !in setOf("den", "die", "das", "the", "a", "an", "timer", "wecker")) {
                    return cand.take(80)
                }
            }
        }
        return ""
    }

    fun match(prompt: String, lang: String): FastPathMatch? {
        val text = prompt.trim()
        if (text.isEmpty() || multiStepRegex.containsMatchIn(text)) return null

        if (briefingRegex.matches(text)) return FastPathMatch("daily_briefing", emptyMap())
        if (reconcileRegex.matches(text)) return FastPathMatch("reconcile_todos", mapOf("days_ahead" to 14))
        if (autoPlanRegex.matches(text)) return FastPathMatch("auto_plan_day", mapOf("date_str" to LocalDate.now().toString()))
        if (deviceStatusRegex.matches(text)) return FastPathMatch("android_device_status", emptyMap())
        if (nowPlayingRegex.matches(text)) return FastPathMatch("media_now_playing", emptyMap())
        if (mediaPauseRegex.matches(text)) return FastPathMatch("media_control", mapOf("command" to "pause"))
        if (mediaPlayRegex.matches(text)) return FastPathMatch("media_control", mapOf("command" to "play"))
        if (mediaNextRegex.matches(text)) return FastPathMatch("media_control", mapOf("command" to "next"))
        if (mediaPrevRegex.matches(text)) return FastPathMatch("media_control", mapOf("command" to "previous"))
        if (mediaStopRegex.matches(text)) return FastPathMatch("media_control", mapOf("command" to "stop"))
        if (!fastPathQuestionGuard.containsMatchIn(text)) {
            youtubeTrailingRegex.matchEntire(text)?.let { m ->
                val query = m.groupValues[1].trim()
                val targetRaw = m.groupValues[2].lowercase()
                val target = if ("music" in targetRaw) "youtube_music" else "youtube"
                val autoplay = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:spiel(?:e)?|play)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                if (query.isNotEmpty()) {
                    return FastPathMatch("media_search_youtube", mapOf("query" to query, "target" to target, "autoplay" to autoplay))
                }
            }
            youtubeSearchRegex.matchEntire(text)?.let { m ->
                val targetRaw = m.groupValues[1].lowercase()
                val query = m.groupValues[2].trim().removePrefix("nach ").removePrefix("for ").trim()
                val target = if ("music" in targetRaw) "youtube_music" else "youtube"
                val autoplay = Regex("^\\s*(?:bitte\\s+|please\\s+)?(?:spiel(?:e)?|play)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                if (query.isNotEmpty()) {
                    return FastPathMatch("media_search_youtube", mapOf("query" to query, "target" to target, "autoplay" to autoplay))
                }
            }
            spotifyTrailingRegex.matchEntire(text)?.let { m ->
                val query = m.groupValues[1].trim()
                val autoplay = !Regex("\\b(such(?:e)?|find(?:e)?|search)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                if (query.isNotEmpty()) {
                    return FastPathMatch("media_search_spotify", mapOf("query" to query, "media_type" to "any", "autoplay" to autoplay))
                }
            }
            spotifyLeadingRegex.matchEntire(text)?.let { m ->
                val query = m.groupValues[1].trim().removePrefix("nach ").removePrefix("for ").trim()
                val autoplay = !Regex("\\b(such(?:e)?|find(?:e)?|search)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                if (query.isNotEmpty()) {
                    return FastPathMatch("media_search_spotify", mapOf("query" to query, "media_type" to "any", "autoplay" to autoplay))
                }
            }
            mapsNavigateRegex.matchEntire(text)?.let { m ->
                val dest = m.groupValues[1].trim()
                if (dest.isNotEmpty()) {
                    return FastPathMatch("open_google_service", mapOf("service" to "maps_navigate", "query" to dest))
                }
            }
        }
        if (listCronRegex.matches(text)) return FastPathMatch("list_cron_jobs", mapOf("status" to "all"))
        if (listHabitsRegex.matches(text)) return FastPathMatch("list_habits", emptyMap())

        convertRegex.matchEntire(text)?.let { m ->
            val v = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return@let
            return FastPathMatch("convert_units", mapOf("value" to v.toString(), "from_unit" to m.groupValues[2], "to_unit" to m.groupValues[3]))
        }
        mathRegex.matchEntire(text)?.let { m ->
            return FastPathMatch("calculate", mapOf("expression" to m.groupValues[1].trim()))
        }

        if (listEventsRegex.matches(text)) {
            val days = if (Regex("\\b(heute|today)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) 1 else 7
            return FastPathMatch("list_calendar_events", mapOf("days_ahead" to days))
        }
        if (listTimersRegex.matches(text)) return FastPathMatch("list_timers", mapOf("status" to "active"))
        cancelTimerRegex.matchEntire(text)?.let { m ->
            val ref = m.groupValues[1].trim().ifEmpty { "latest" }
            return FastPathMatch("cancel_timer", mapOf("timer_id" to ref))
        }

        completeTodoRegex.matchEntire(text)?.let { m ->
            val ref = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
            if (ref.isNotEmpty()) return FastPathMatch("complete_todo", mapOf("todo_ref" to ref))
        }
        if (listTodosRegex.matches(text)) return FastPathMatch("list_todos", mapOf("status" to "open"))
        addTodoRegex.matchEntire(text)?.let { m ->
            val raw = m.groupValues[1].trim()
            if (raw.lowercase().startsWith("liste") || raw.lowercase().startsWith("list")) return@let
            val (title, due, prio) = parseTodoFields(raw)
            return FastPathMatch("add_todo", mapOf("title" to title, "due_date" to due, "priority" to prio))
        }

        if (listNotesRegex.matches(text)) return FastPathMatch("list_notes", mapOf("limit" to 10))
        createNoteRegex.matchEntire(text)?.let { m ->
            val rest = m.groupValues[1].trim().removePrefix(":").removePrefix("-").trim()
            if (rest.isNotEmpty()) {
                val (title, content) = parseNoteBody(rest, lang)
                return FastPathMatch("create_note", mapOf("title" to title, "content" to content))
            }
        }

        if (Regex("\\b(taschenlampe|flashlight|torch)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            if (!Regex("\\b(wie|warum|was\\s+ist|erklär\\w*|how|why|what\\s+is|explain\\w*)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                val turnOff = Regex("\\b(aus|ausschalt\\w*|ausmach\\w*|deaktivier\\w*|off|disable\\w*|turn\\s+off|switch\\s+off|stop\\w*)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                val turnOn = Regex("\\b(an|ein|einschalt\\w*|anmach\\w*|(?<!de)aktivier\\w*|on|enable\\w*|turn\\s+on|switch\\s+on|flash|blink\\w*)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                val dur = parseDurationSeconds(text)
                if (turnOff) {
                    return FastPathMatch("set_flashlight", mapOf("enabled" to false))
                } else if (turnOn || dur != null) {
                    val args = linkedMapOf<String, Any>("enabled" to true)
                    if (dur != null) args["duration_seconds"] = dur.coerceIn(1, 300)
                    return FastPathMatch("set_flashlight", args)
                }
            }
        }

        if (timerWordRegex.containsMatchIn(text)) {
            if (Regex("\\b(wie|warum|was\\s+ist|erklär|how|why|what\\s+is|explain)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
            val dur = parseDurationSeconds(text)
            if (dur != null) {
                return FastPathMatch("set_timer", mapOf("duration_seconds" to dur, "label" to extractTimerLabel(text)))
            }
        }
        return null
    }

    private fun parseNoteBody(rest: String, lang: String): Pair<String, String> {
        val colon = Regex("^([^:\\n]{1,100})\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL).matchEntire(rest)
        if (colon != null) {
            val h = colon.groupValues[1].trim().trim('"', '\'', '“', '”')
            val t = colon.groupValues[2].trim()
            if (h.isNotEmpty() && t.isNotEmpty()) return h.take(120) to t
        }
        val words = rest.split(Regex("\\s+"))
        val title = if (words.size >= 2) words.take(4).joinToString(" ").take(80) else if (lang == "de") "Notiz" else "Note"
        return title to rest
    }

    private fun parseTodoFields(body: String): Triple<String, String, String> {
        var raw = body
        var prio = "medium"
        prioRegex.find(raw)?.let { m ->
            prio = when (m.groupValues[1].lowercase()) {
                "hoch", "high" -> "high"
                "niedrig", "low" -> "low"
                else -> "medium"
            }
            raw = prioRegex.replace(raw, "").trim()
        }
        var due = ""
        isoDateRegex.find(raw)?.let { m ->
            due = m.value
            raw = Regex("\\b(?:bis|fällig|due|by|on|am)?\\s*" + Regex.escape(due), RegexOption.IGNORE_CASE).replace(raw, "").trim()
        } ?: deDateRegex.find(raw)?.let { m ->
            runCatching {
                due = LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()).toString()
                raw = Regex("\\b(?:bis|fällig|am)?\\s*" + Regex.escape(m.value), RegexOption.IGNORE_CASE).replace(raw, "").trim()
            }
        } ?: run {
            if (Regex("\\b(morgen|tomorrow)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
                due = LocalDate.now().plusDays(1).toString()
                raw = Regex("\\b(?:bis\\s+)?(morgen|tomorrow)\\b", RegexOption.IGNORE_CASE).replace(raw, "").trim()
            } else if (Regex("\\b(heute|today)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
                due = LocalDate.now().toString()
                raw = Regex("\\b(?:bis\\s+)?(heute|today)\\b", RegexOption.IGNORE_CASE).replace(raw, "").trim()
            }
        }
        val title = raw.replace(Regex("\\s+"), " ").trim(' ', ',', '.', ';', ':', '-')
        return Triple(title.ifBlank { body }, due, prio)
    }
}
