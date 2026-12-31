package de.androaiagent.app.core.agent

data class CalendarAccountInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val providerLabel: String,
    val writable: Boolean,
    val isPrimary: Boolean,
    val visible: Boolean,
    val color: Int = 0
)

/**
 * Pure-Kotlin calendar selection & deduplication helpers (JVM-testable).
 */
object CalendarHelpers {

    fun classifyProvider(accountType: String): String {
        val t = accountType.trim().lowercase()
        return when {
            t == "com.google" || "google" in t -> "google"
            "exchange" in t || "outlook" in t || "microsoft" in t || "eas" in t -> "exchange"
            "davx" in t || "caldav" in t || "nextcloud" in t || "owncloud" in t || "bitfire" in t -> "caldav"
            t == "local" || "miui" in t || "xiaomi" in t || "samsung" in t -> "local"
            else -> "android"
        }
    }

    /**
     * Picks the best writable calendar with strict priority:
     * explicit ID -> saved default ID -> primary writable Google -> Google where displayName==accountName
     * -> any writable Google -> writable Exchange/CalDAV -> visible writable -> any writable.
     */
    fun pickPreferredCalendar(
        calendars: List<CalendarAccountInfo>,
        explicitId: Long? = null,
        savedDefaultId: Long = -1L
    ): CalendarAccountInfo? {
        val writable = calendars.filter { it.writable }
        if (writable.isEmpty()) return null

        if (explicitId != null && explicitId > 0L) {
            writable.firstOrNull { it.id == explicitId }?.let { return it }
        }
        if (savedDefaultId > 0L) {
            writable.firstOrNull { it.id == savedDefaultId }?.let { return it }
        }

        val google = writable.filter { it.providerLabel == "google" }
        google.firstOrNull { it.isPrimary }?.let { return it }
        google.firstOrNull { it.accountName.isNotBlank() && it.accountName.equals(it.displayName, ignoreCase = true) }?.let { return it }
        google.firstOrNull { it.visible }?.let { return it }
        google.firstOrNull()?.let { return it }

        writable.firstOrNull { it.providerLabel in setOf("exchange", "caldav") && it.visible }?.let { return it }
        writable.firstOrNull { it.providerLabel in setOf("exchange", "caldav") }?.let { return it }
        writable.firstOrNull { it.visible }?.let { return it }
        return writable.first()
    }

    /**
     * Deduplicates local + synced calendar events by normalized (title, startIso[0..15]),
     * always keeping the synced Google/Exchange/CalDAV entry over a local duplicate copy.
     */
    fun deduplicateEvents(
        localEvents: List<SimpleEvent>,
        syncedEvents: List<SimpleEvent>
    ): List<SimpleEvent> {
        val map = linkedMapOf<String, SimpleEvent>()
        fun keyOf(ev: SimpleEvent): String =
            "${ev.title.trim().lowercase()}|${ev.startIso.replace(' ', 'T').take(16)}"

        // Seed with local first, then overwrite with synced if same title+start
        for (ev in localEvents) {
            map[keyOf(ev)] = ev
        }
        for (ev in syncedEvents) {
            map[keyOf(ev)] = ev
        }
        return map.values.sortedBy { it.startIso.replace(' ', 'T') }
    }
}
