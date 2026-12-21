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
     * Hybrid Fast-Path: returns the top matching category (max 1) so common single-domain
     * prompts skip the extra mcp_open roundtrip while still keeping the rest of the catalog folded.
     */
    fun selectBestCategory(userPrompt: String, disabled: Set<String> = emptySet()): String? {
        val lowered = userPrompt.lowercase()
        val tokens = tokenRegex.findAll(lowered).map { it.value }.toSet()
        val reconcileCue = listOf("abgleich", "reconcile", "vergleiche", "konflikt", "conflict", "tagesplan")
            .any { it in lowered }
        if (reconcileCue && "todos" !in disabled) return "todos"

        val notifCue = listOf("benachrichtigung", "notification", "nachrichten", "eingehend", "verpasst")
            .any { it in lowered }
        if (notifCue && "notifications" !in disabled) return "notifications"

        val commsCue = listOf("sms", "anrufen", "anruf", "kontakt", "telefonnummer", "email", "mail", "call ")
            .any { it in lowered }
        if (commsCue && "comms" !in disabled) return "comms"

        val devCue = listOf("lautstärke", "volume", "stumm", "mute", "taschenlampe", "flashlight", "torch", "nicht stören", "dnd", "musik", "pause", "weiter", "einstellungen")
            .any { it in lowered }
        if (devCue && "device" !in disabled) return "device"

        val scores = mutableMapOf<String, Double>()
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
        return scores.maxByOrNull { it.value }?.takeIf { it.value >= 2.2 }?.key
    }
}
