package de.androaiagent.app.core.agent

class ToolRouter(
    private val registry: ToolRegistry,
    @Volatile var maxTools: Int = 6
) {
    private val tokenRegex = Regex("[a-zA-ZäöüÄÖÜß0-9]+")

    fun select(userPrompt: String): List<ToolSpec> {
        val all = registry.all()
        if (all.size <= maxTools) return all

        val lowered = userPrompt.lowercase()
        val tokens = tokenRegex.findAll(lowered).map { it.value }.toSet()
        val reconcileCue = listOf("abgleich", "reconcile", "vergleiche", "konflikt", "conflict", "plan", "tagesplan")
            .any { it in lowered }

        val scored = all.map { spec ->
            var score = 0.0
            for (kw in spec.keywordsDe + spec.keywordsEn) {
                if (kw in tokens) score += 2.2
                else if (kw.length >= 4 && kw in lowered) score += 1.1
            }
            if (spec.name in lowered) score += 4.0
            if (reconcileCue && spec.name in setOf(
                    "reconcile_todos", "auto_plan_day", "list_todos",
                    "list_calendar_events", "find_free_slots", "extract_document_tasks", "create_calendar_event"
                )
            ) {
                score += 3.0
            }
            score to spec
        }.sortedByDescending { it.first }

        val matched = scored.filter { it.first > 0.0 }.map { it.second }
        if (matched.isNotEmpty()) return matched.take(maxTools)

        val coreOrder = listOf(
            "set_timer", "create_note", "add_todo",
            "list_calendar_events", "reconcile_todos", "create_cron_job"
        )
        return coreOrder.mapNotNull { registry.get(it) }.take(maxTools)
    }

    /**
     * Detects simple greetings or capability questions so we never waste a subagent turn
     * or mount unrelated MCP categories just to say hello.
     */
    fun isGreetingOrCapabilityQuery(userPrompt: String): Boolean {
        val lowered = userPrompt.trim().lowercase()
        if (lowered.length > 90) return false
        val cues = listOf(
            "how can you assist", "how can you help", "what can you do", "who are you",
            "was kannst du", "wie kannst du helfen", "wer bist du", "welche funktionen",
            "welche fähigkeiten", "hilfe", "hello", "hey ", "hi ", "hallo", "guten tag", "moin", "servus"
        )
        val exact = setOf("hi", "hey", "hello", "hallo", "moin", "help", "hilfe", "danke", "thanks")
        return lowered in exact || cues.any { it in lowered }
    }

    /**
     * Hybrid Fast-Path: returns the top matching category (max 1) so common single-domain
     * prompts skip the extra mcp_open roundtrip while still keeping the rest of the catalog folded.
     */
    fun selectBestCategory(userPrompt: String, disabled: Set<String> = emptySet()): String? =
        selectTopCategories(userPrompt, disabled, maxCategories = 1).firstOrNull()

    /**
     * Multi-category deterministic router (Stufe 0, 0 LLM tokens).
     * Recognizes compound prompts like "prüfe meine Mails und trage den Termin ein" -> [notifications, calendar].
     */
    fun selectTopCategories(
        userPrompt: String,
        disabled: Set<String> = emptySet(),
        maxCategories: Int = 2
    ): List<String> {
        val lowered = userPrompt.lowercase()
        val tokens = tokenRegex.findAll(lowered).map { it.value }.toSet()
        val scores = mutableMapOf<String, Double>()

        fun bump(cat: String, pts: Double) {
            if (cat !in disabled) scores[cat] = (scores[cat] ?: 0.0) + pts
        }

        // Domain cue boosts (compound DE/EN synonyms)
        if (listOf("abgleich", "reconcile", "vergleiche", "konflikt", "conflict", "tagesplan", "wochenplan", "aufgabe", "todo", "todos").any { it in lowered }) {
            bump("todos", 4.5)
        }
        if (listOf("termin", "meeting", "kalender", "calendar", "google kalender", "freier slot", "freie zeit", "ics", "woche", "verschieben", "erinnerung", "wiederholend").any { it in lowered }) {
            bump("calendar", 4.2)
        }
        if (listOf("google maps", "navigier", "navigation", "route", "google keep", "google tasks", "google drive", "gmail").any { it in lowered }) {
            bump("android", 4.4)
        }
        if (listOf("youtube", "yt music", "spotify", "jam", "wiedergabegerät", "lieblingssongs", "musik", "song", "lied", "podcast", "playlist", "video", "pause", "weiter", "nächster", "vorheriger", "läuft gerade", "now playing", "abspielen", "play ", "vorspulen").any { it in lowered }) {
            bump("media", 4.5)
        }
        if (listOf("foto", "fotos", "bild", "bilder", "galerie", "gallery", "screenshot", "exif", "duplikat", "unscharf", "katalog", "album", "papierkorb", "trash", "sortier").any { it in lowered }) {
            bump("gallery", 4.5)
        }
        if (listOf("benachrichtigung", "notification", "nachrichten", "eingehend", "verpasst", "whatsapp", "mails").any { it in lowered }) {
            bump("notifications", 4.5)
        }
        if (listOf("sms", "anrufen", "anruf", "kontakt", "telefonnummer", "email", "e-mail", "mail", "call ").any { it in lowered }) {
            bump("comms", 4.0)
        }
        if (listOf("lautstärke", "volume", "stumm", "mute", "taschenlampe", "flashlight", "torch", "nicht stören", "dnd", "einstellungen", "helligkeit").any { it in lowered }) {
            bump("device", 4.2)
        }
        if (listOf("bluetooth", "wifi", "wlan", "nähe", "umgebung", "in der nähe", "nearby", "kopplung", "pairing", "gekoppelte", "wlan-netz", "netze", "netzwerke").any { it in lowered }) {
            bump("connectivity", 4.5)
        }
        if (listOf("nextcloud", "webdav").any { it in lowered }) {
            bump("nextcloud", 4.5)
        }
        if (listOf("meshtastic", "mesh", "antenne", "lora", "knoten").any { it in lowered }) {
            bump("meshtastic", 4.5)
        }
        if (listOf("bildschirm", "screen", "tippe", "klicke", "screenshot", "oberfläche", "app öffnen", "starte app").any { it in lowered }) {
            bump("screen", 4.5)
        }
        if (listOf("gemeinsam bearbeiten", "coedit", "erarbeiten", "fassung", "versionen", "diff").any { it in lowered }) {
            bump("coedit", 4.0)
        }
        if (listOf("pdf", "dokument", "rechnung", "vertrag", "obsidian", "vault", "ordner", "datei", "saf").any { it in lowered }) {
            bump("documents", 3.8)
        }
        if (listOf("timer", "countdown", "wecker", "minuten", "sekunden").any { it in lowered }) {
            bump("timer", 3.8)
        }
        if (listOf("notiz", "note", "aufschreiben", "protokoll", "zusammenfassung").any { it in lowered }) {
            bump("notes", 3.6)
        }
        if (listOf("cron", "täglich", "wöchentlich", "jeden morgen", "jeden tag", "schedule", "routine").any { it in lowered }) {
            bump("cron", 3.8)
        }
        if (listOf("gewohnheit", "habit", "streak", "abhaken").any { it in lowered }) {
            bump("habits", 3.8)
        }
        if (listOf("merk dir", "merke dir", "gedächtnis", "memory", "remember", "erinnere dich").any { it in lowered }) {
            bump("memory", 3.8)
        }
        if (listOf("briefing", "rechnen", "berechne", "umrechnen", "einheit", "calculate").any { it in lowered }) {
            bump("utils", 3.6)
        }

        for (spec in registry.all()) {
            val cat = spec.category.lowercase()
            if (cat in disabled || cat.startsWith("_")) continue
            var score = 0.0
            for (kw in spec.keywordsDe + spec.keywordsEn) {
                if (kw in tokens) score += 2.2
                else if (kw.length >= 4 && kw in lowered) score += 1.1
            }
            if (spec.name in lowered) score += 4.0
            if (score > 0.0) scores[cat] = (scores[cat] ?: 0.0) + score
        }

        return scores.entries
            .filter { it.value >= 2.2 }
            .sortedByDescending { it.value }
            .take(maxCategories.coerceIn(1, 2))
            .map { it.key }
    }
}
