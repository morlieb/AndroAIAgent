package de.androaiagent.app.core.agent

import de.androaiagent.app.core.security.PermissionLevel
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class CategoryRisk {
    SAFE_READ,
    NORMAL,
    HIGH_RISK
}

data class ToolCategoryDescriptor(
    val id: String,
    val titleDe: String,
    val titleEn: String,
    val summaryDe: String,
    val summaryEn: String,
    val risk: CategoryRisk,
    val toolNames: List<String>,
    val foldedTokens: Int,
    val openTokens: Int,
    val isExternal: Boolean = false
) {
    val toolCount: Int get() = toolNames.size
    fun title(lang: String): String = if (lang == "en") titleEn else titleDe
    fun summary(lang: String): String = if (lang == "en") summaryEn else summaryDe
}

data class McpStatsSnapshot(
    val activeTokens: Int = 0,
    val fullSchemaTokens: Int = 0,
    val mountedCategories: List<String> = emptyList(),
    val pinnedCategories: List<String> = emptyList(),
    val totalCategories: Int = 0,
    val totalTools: Int = 0,
    val mountedTools: Int = 0,
    val taintBlockedCount: Int = 0
) {
    val savingsPercent: Int
        get() = if (fullSchemaTokens <= 0) 0
        else (((fullSchemaTokens - activeTokens).toDouble() / fullSchemaTokens) * 100.0).roundToInt().coerceIn(0, 99)
}

data class MountResult(
    val ok: Boolean,
    val categoryId: String,
    val message: String,
    val blockedByTaint: Boolean = false,
    val evicted: String? = null
)

/**
 * Progressive-disclosure MCP session state for small SLM context windows (3B–4B).
 * Mounts only 1–2 categories flatly into the next turn's JSON schema so small models
 * never need to double-escape JSON arguments inside a nested call_tool() wrapper.
 */
class SessionMountState(
    val maxMountedCategories: Int = 2,
    val maxMountedTools: Int = 8,
    val ttlTurns: Int = 2
) {
    private val mountedTtl = linkedMapOf<String, Int>()
    private var taintedBlockedCounter: Int = 0

    fun reset(pinned: Set<String>, disabled: Set<String>) {
        mountedTtl.clear()
        taintedBlockedCounter = 0
        pinned.filter { it !in disabled }.take(3).forEach { mountedTtl[it] = 99 }
    }

    fun mountedIds(): List<String> = mountedTtl.keys.toList()
    fun taintBlockedCount(): Int = taintedBlockedCounter

    fun touch(categoryId: String, pinned: Set<String>) {
        if (categoryId in mountedTtl) {
            mountedTtl[categoryId] = if (categoryId in pinned) 99 else ttlTurns
        }
    }

    fun tickTurn(pinned: Set<String>) {
        val it = mountedTtl.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key in pinned) continue
            val next = e.value - 1
            if (next <= 0) it.remove() else e.setValue(next)
        }
    }

    fun close(categoryId: String, lang: String): MountResult {
        val normalized = categoryId.trim().lowercase()
        if (normalized == "all") {
            val closed = mountedTtl.keys.toList()
            mountedTtl.clear()
            return MountResult(
                ok = true,
                categoryId = "all",
                message = if (closed.isEmpty()) {
                    if (lang == "en") "No categories were open." else "Keine Kategorien waren geöffnet."
                } else {
                    if (lang == "en") "Closed all categories (${closed.joinToString(", ")})."
                    else "Alle Kategorien geschlossen (${closed.joinToString(", ")})."
                }
            )
        }
        if (normalized !in mountedTtl) {
            return MountResult(
                ok = false,
                categoryId = normalized,
                message = if (lang == "en") "Category '$normalized' is not currently open."
                else "Kategorie '$normalized' ist aktuell nicht geöffnet."
            )
        }
        mountedTtl.remove(normalized)
        return MountResult(
            ok = true,
            categoryId = normalized,
            message = if (lang == "en") "Closed category '$normalized'."
            else "Kategorie '$normalized' geschlossen."
        )
    }

    fun open(
        categoryId: String,
        catalog: McpCatalog,
        tainted: Boolean,
        pinned: Set<String>,
        disabled: Set<String>,
        lang: String,
        allowTaintedHighRisk: Boolean = false
    ): MountResult {
        val normalized = categoryId.trim().lowercase()
        val desc = catalog.descriptor(normalized)
            ?: return MountResult(
                ok = false,
                categoryId = normalized,
                message = if (lang == "en") "Unknown category '$normalized'. Available: ${catalog.ids().joinToString(", ")}"
                else "Unbekannte Kategorie '$normalized'. Verfügbar: ${catalog.ids().joinToString(", ")}"
            )

        if (desc.id in disabled) {
            return MountResult(
                ok = false,
                categoryId = desc.id,
                message = if (lang == "en") "Category '${desc.id}' is disabled in MCP settings."
                else "Kategorie '${desc.id}' ist in den MCP-Einstellungen deaktiviert."
            )
        }

        // Deterministic Taint Guard: prevent UNTRUSTED_DATA from unlocking high-risk capabilities (unless UNRESTRICTED).
        if (tainted && !allowTaintedHighRisk && desc.risk == CategoryRisk.HIGH_RISK && desc.id !in mountedTtl) {
            taintedBlockedCounter++
            return MountResult(
                ok = false,
                categoryId = desc.id,
                blockedByTaint = true,
                message = if (lang == "en") "Security guard: '${desc.id}' cannot be expanded after reading UNTRUSTED_DATA."
                else "Sicherheits-Sperre: '${desc.id}' darf nach UNTRUSTED_DATA nicht automatisch aufgeklappt werden."
            )
        }

        val toolList = desc.toolNames.joinToString(", ")
        if (desc.id in mountedTtl) {
            touch(desc.id, pinned)
            return MountResult(
                ok = true,
                categoryId = desc.id,
                message = if (lang == "en") "Category '${desc.id}' is already mounted (${desc.toolCount} tools: $toolList)."
                else "Kategorie '${desc.id}' ist bereits aufgeklappt (${desc.toolCount} Tools: $toolList)."
            )
        }

        var evicted: String? = null
        // Evict oldest non-pinned mounted categories to enforce context budget
        while (
            mountedTtl.size >= maxMountedCategories ||
            currentToolCount(catalog) + desc.toolCount > maxMountedTools
        ) {
            val victim = mountedTtl.keys.firstOrNull { it !in pinned }
                ?: mountedTtl.keys.firstOrNull()
                ?: break
            if (victim == desc.id) break
            mountedTtl.remove(victim)
            evicted = victim
        }

        mountedTtl[desc.id] = if (desc.id in pinned) 99 else ttlTurns
        return MountResult(
            ok = true,
            categoryId = desc.id,
            evicted = evicted,
            message = if (lang == "en") {
                "Expanded '${desc.id}' (${desc.toolCount} tools: $toolList) for the next turn." +
                    (evicted?.let { " Collapsed '$it'." } ?: "")
            } else {
                "Kategorie '${desc.id}' (${desc.toolCount} Tools: $toolList) für den nächsten Schritt aufgeklappt." +
                    (evicted?.let { " '$it' wieder eingeklappt." } ?: "")
            }
        )
    }

    private fun currentToolCount(catalog: McpCatalog): Int =
        mountedTtl.keys.sumOf { catalog.descriptor(it)?.toolCount ?: 0 }
}

/**
 * Dynamic catalog grouping built-in and external MCP tools into collapsible categories
 * with accurate token estimation for small on-device context windows.
 */
class McpCatalog(private val registry: ToolRegistry) {
    companion object {
        const val META_OPEN = "mcp_open"
        const val META_CLOSE = "mcp_close"
        const val META_SEARCH = "mcp_search"
        const val FULL_MCP_JSON_CHARS_PER_TOOL = 450.0
        const val CHARS_PER_TOKEN = 3.5

        private val CATEGORY_META = mapOf(
            "timer" to Meta("Timer", "Timers", "Timer setzen, listen, stoppen", "Set, list, cancel timers", CategoryRisk.NORMAL),
            "notes" to Meta("Notizen", "Notes", "Notizen erstellen, ergänzen, suchen", "Create, append, search notes", CategoryRisk.NORMAL),
            "todos" to Meta("Todos & Plan", "Todos & Plan", "Aufgaben, Status, Abgleich, Tagesplan", "Tasks, reconcile, daily plan", CategoryRisk.NORMAL),
            "calendar" to Meta("Kalender", "Calendar", "Google/Android-Konten, Termine, Serien, freie Slots, ICS", "Google/Android accounts, events, recurrence, free slots, ICS", CategoryRisk.NORMAL),
            "cron" to Meta("Cron-Jobs", "Cron Jobs", "Wiederkehrende Jobs planen", "Recurring scheduled jobs", CategoryRisk.NORMAL),
            "documents" to Meta("Dokumente & SAF", "Documents & SAF", "Dokumente & SAF-Ordner lesen/schreiben", "Search docs & SAF folder", CategoryRisk.NORMAL),
            "habits" to Meta("Gewohnheiten", "Habits", "Habits tracken & abhaken", "Track & check in habits", CategoryRisk.NORMAL),
            "memory" to Meta("Gedächtnis", "Memory", "Fakten speichern & abrufen", "Save & search memory", CategoryRisk.NORMAL),
            "utils" to Meta("Helfer", "Utilities", "Rechner, Einheiten, Briefing", "Calc, units, daily briefing", CategoryRisk.SAFE_READ),
            "android" to Meta("Android & Google", "Android & Google", "Akku, Push, TTS, Wecker, Google Apps/Maps", "Battery, notify, TTS, alarm, Google Apps/Maps", CategoryRisk.HIGH_RISK),
            "notifications" to Meta("Benachrichtigungen", "Notifications", "Eingehende Nachrichten lesen (untrusted)", "Read incoming notifications", CategoryRisk.SAFE_READ),
            "comms" to Meta("Kommunikation", "Communications", "Kontakte & SMS/Mail/Anruf-Entwürfe", "Contacts & SMS/email/call drafts", CategoryRisk.HIGH_RISK),
            "device" to Meta("Gerätesteuerung", "Device Control", "DND, Lautstärke, Taschenlampe, Settings", "DND, volume, flashlight/torch, settings", CategoryRisk.HIGH_RISK),
            "media" to Meta("Medien & Spotify", "Media & Spotify", "Spotify (Playlists, Songs, Geräte, Jam), YouTube, Now Playing", "Spotify (playlists, songs, devices, Jam), YouTube, Now Playing", CategoryRisk.NORMAL),
            "gallery" to Meta("Galerie & Medien-Katalog", "Gallery & Media Catalog", "EXIF, Bildinhalt, Alben, Duplikate, 5-fach Löschschutz", "EXIF, vision catalog, albums, duplicates, 5-layer trash guard", CategoryRisk.HIGH_RISK),
            "connectivity" to Meta("Verbindungen & Nähe", "Connectivity & Nearby", "Bluetooth, Wi-Fi & BLE-Geräte in der Nähe — nur über den Agenten steuerbar", "Bluetooth, Wi-Fi & nearby BLE devices — agent-controlled only", CategoryRisk.HIGH_RISK),
            "coedit" to Meta("Gemeinsam bearbeiten", "Co-Edit Documents", "Dokumente gemeinsam mit dem Agenten erstellen, ändern, Versionen & Diff", "Co-create & edit documents with the agent, versions & diff", CategoryRisk.NORMAL),
            "nextcloud" to Meta("Nextcloud-Upload", "Nextcloud Upload", "Analysierte Bilder sortiert nach Nextcloud hochladen & verifizieren", "Upload analysed images sorted to Nextcloud & verify them", CategoryRisk.HIGH_RISK),
            "meshtastic" to Meta("Meshtastic-Mesh", "Meshtastic Mesh", "Meshtastic-Antenne per BLE auslesen: Gerät, Knoten, Pakete & Nachrichten", "Read a Meshtastic node over BLE: device, nodes, packets & messages", CategoryRisk.HIGH_RISK),
            "screen" to Meta("Bildschirmsteuerung", "Screen Control", "Bildschirm sehen (UI-Baum/Screenshot) & Apps bedienen — nur opt-in, sensible Apps gesperrt", "See the screen (UI tree/screenshot) & operate apps — opt-in only, sensitive apps blocked", CategoryRisk.HIGH_RISK)
        )

        fun estimateTokens(text: String): Int = ceil(text.length / CHARS_PER_TOKEN).toInt().coerceAtLeast(1)

        fun estimateFullMcpTokens(toolCount: Int): Int =
            ceil((toolCount * FULL_MCP_JSON_CHARS_PER_TOOL) / CHARS_PER_TOKEN).toInt()
    }

    private data class Meta(
        val titleDe: String,
        val titleEn: String,
        val summaryDe: String,
        val summaryEn: String,
        val risk: CategoryRisk
    )

    fun descriptors(disabled: Set<String> = emptySet(), includeDisabled: Boolean = true): List<ToolCategoryDescriptor> {
        val grouped = linkedMapOf<String, MutableList<ToolSpec>>()
        for (spec in registry.all()) {
            grouped.getOrPut(spec.category.lowercase()) { mutableListOf() }.add(spec)
        }
        return grouped.entries.mapNotNull { (catId, specs) ->
            if (!includeDisabled && catId in disabled) return@mapNotNull null
            val isExternal = catId.startsWith("mcp:")
            val fallbackRisk = when {
                specs.all { it.permission == PermissionLevel.READ_ONLY } -> CategoryRisk.SAFE_READ
                specs.any { it.sensitive } || (isExternal && catId.endsWith("_w")) -> CategoryRisk.HIGH_RISK
                else -> CategoryRisk.NORMAL
            }
            val meta = CATEGORY_META[catId]
            val titleDe = meta?.titleDe ?: if (isExternal) catId.removePrefix("mcp:").uppercase() else catId.replaceFirstChar { it.uppercase() }
            val titleEn = meta?.titleEn ?: titleDe
            val summaryDe = meta?.summaryDe ?: specs.take(3).joinToString(", ") { it.name.substringAfterLast('_') }
            val summaryEn = meta?.summaryEn ?: summaryDe
            val foldedLine = "• $catId(${specs.size})${if (isExternal) "*" else ""}: $summaryDe"
            val openText = specs.joinToString("\n") { "- ${it.compactSignature("de")}" }
            ToolCategoryDescriptor(
                id = catId,
                titleDe = titleDe,
                titleEn = titleEn,
                summaryDe = summaryDe,
                summaryEn = summaryEn,
                risk = meta?.risk ?: fallbackRisk,
                toolNames = specs.map { it.name },
                foldedTokens = estimateTokens(foldedLine),
                openTokens = estimateTokens(openText),
                isExternal = isExternal
            )
        }
    }

    fun ids(disabled: Set<String> = emptySet()): List<String> =
        descriptors(disabled, includeDisabled = false).map { it.id }

    fun descriptor(categoryId: String): ToolCategoryDescriptor? =
        descriptors(includeDisabled = true).firstOrNull { it.id == categoryId.trim().lowercase() }

    fun toolsIn(categoryId: String): List<ToolSpec> {
        val target = categoryId.trim().lowercase()
        return registry.all().filter { it.category.lowercase() == target }
    }

    fun activeTools(mountedCategoryIds: List<String>, disabled: Set<String>, maxTools: Int = 8): List<ToolSpec> {
        val out = linkedMapOf<String, ToolSpec>()
        for (cat in mountedCategoryIds) {
            if (cat in disabled) continue
            for (spec in toolsIn(cat)) {
                if (out.size >= maxTools) break
                out[spec.name] = spec
            }
        }
        return out.values.toList()
    }

    fun buildCategoryIndex(lang: String, disabled: Set<String>, mounted: Set<String>): String {
        val activeCats = descriptors(disabled, includeDisabled = false)
        if (activeCats.isEmpty()) return ""
        val lines = activeCats.joinToString("\n") { d ->
            val stateTag = when {
                d.id in mounted -> "[OPEN]"
                d.risk == CategoryRisk.HIGH_RISK -> "[!]"
                else -> ""
            }
            val ext = if (d.isExternal) "*" else ""
            "• ${d.id}(${d.toolCount})$ext$stateTag: ${d.summary(lang)}"
        }
        val header = if (lang == "en") {
            "MCP CATALOG ('$META_OPEN'/'$META_CLOSE'):"
        } else {
            "MCP-KATALOG ('$META_OPEN'/'$META_CLOSE'):"
        }
        return "$header\n$lines"
    }

    fun search(query: String, disabled: Set<String>, lang: String, limit: Int = 5): String {
        val tokens = Regex("[a-zA-ZäöüÄÖÜß0-9_]+")
            .findAll(query.lowercase())
            .map { it.value }
            .filter { it.length >= 2 }
            .toSet()
        if (tokens.isEmpty()) {
            return descriptors(disabled, includeDisabled = false)
                .take(limit)
                .joinToString("\n") { "${it.id}(${it.toolCount}): ${it.summary(lang)}" }
        }
        val hits = descriptors(disabled, includeDisabled = false).mapNotNull { d ->
            val tools = toolsIn(d.id)
            var score = 0.0
            for (tok in tokens) {
                if (tok in d.id) score += 4.0
                if (tok in d.summary(lang).lowercase()) score += 2.0
                for (t in tools) {
                    if (tok in t.name.lowercase()) score += 2.5
                    if (t.keywordsDe.any { tok in it || it in tok } || t.keywordsEn.any { tok in it || it in tok }) {
                        score += 1.5
                    }
                }
            }
            if (score > 0.0) score to d else null
        }.sortedByDescending { it.first }.take(limit)

        if (hits.isEmpty()) {
            return if (lang == "en") "No MCP category matches '$query'." else "Keine MCP-Kategorie passt zu '$query'."
        }
        return hits.joinToString("\n") { (_, d) ->
            "• ${d.id}(${d.toolCount}): ${d.summary(lang)} — tools: ${d.toolNames.take(4).joinToString(", ")}"
        }
    }

    fun buildStats(
        indexText: String,
        mountedTools: List<ToolSpec>,
        mountedIds: List<String>,
        pinnedIds: Set<String>,
        disabled: Set<String>,
        taintBlockedCount: Int,
        lang: String
    ): McpStatsSnapshot {
        val allCats = descriptors(disabled, includeDisabled = false)
        val totalTools = allCats.sumOf { it.toolCount }
        val fullTokens = estimateFullMcpTokens(totalTools)
        val openText = mountedTools.joinToString("\n") { "- ${it.compactSignature(lang)}" }
        val metaTokens = 28
        val activeTokens = estimateTokens(indexText) + (if (openText.isNotEmpty()) estimateTokens(openText) else 0) + metaTokens
        return McpStatsSnapshot(
            activeTokens = activeTokens,
            fullSchemaTokens = fullTokens,
            mountedCategories = mountedIds,
            pinnedCategories = pinnedIds.toList(),
            totalCategories = allCats.size,
            totalTools = totalTools,
            mountedTools = mountedTools.size,
            taintBlockedCount = taintBlockedCount
        )
    }

    fun openMetaTool(availableIds: List<String>, lang: String): ToolSpec = ToolSpec(
        name = META_OPEN,
        category = "_meta",
        permission = PermissionLevel.READ_ONLY,
        descriptionDe = "Klappt eine MCP-Kategorie auf, damit ihre Tools im nächsten Schritt verfügbar sind.",
        descriptionEn = "Expands an MCP category so its tools are available on the next turn.",
        params = listOf(
            ToolParam("category", "string", required = true, maxLength = 40, enumValues = availableIds)
        ),
        keywordsDe = listOf("mcp", "kategorie", "aufklappen"),
        keywordsEn = listOf("mcp", "category", "expand", "open"),
        handler = { _, _ -> ToolResult(true, "meta") }
    )

    fun closeMetaTool(mountedIds: List<String>, lang: String): ToolSpec = ToolSpec(
        name = META_CLOSE,
        category = "_meta",
        permission = PermissionLevel.READ_ONLY,
        descriptionDe = "Schließt eine geöffnete MCP-Kategorie oder 'all'.",
        descriptionEn = "Closes an open MCP category or 'all'.",
        params = listOf(
            ToolParam("category", "string", required = true, maxLength = 40, enumValues = mountedIds + "all")
        ),
        keywordsDe = listOf("mcp", "kategorie", "schließen"),
        keywordsEn = listOf("mcp", "category", "close", "collapse"),
        handler = { _, _ -> ToolResult(true, "meta") }
    )

    fun searchMetaTool(): ToolSpec = ToolSpec(
        name = META_SEARCH,
        category = "_meta",
        permission = PermissionLevel.READ_ONLY,
        descriptionDe = "Sucht nach passenden MCP-Kategorien und Tools.",
        descriptionEn = "Searches matching MCP categories and tools.",
        params = listOf(ToolParam("query", "string", required = true, maxLength = 100)),
        keywordsDe = listOf("suche", "mcp"),
        keywordsEn = listOf("search", "mcp"),
        handler = { _, _ -> ToolResult(true, "meta") }
    )
}
