package de.androaiagent.app

import de.androaiagent.app.android.CapturedNotification
import de.androaiagent.app.android.NotificationInboxStore
import de.androaiagent.app.android.SafFolderBridge
import de.androaiagent.app.core.agent.CategoryRisk
import de.androaiagent.app.core.agent.McpCatalog
import de.androaiagent.app.core.agent.SessionMountState
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolRouter
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.mcp.McpDiscoveredTool
import de.androaiagent.app.core.mcp.McpToolSplitter
import de.androaiagent.app.core.security.PermissionLevel
import org.junit.Assert.*
import org.junit.Test

class ProgressiveMcpAndStageOneTests {

    private fun buildTestRegistry(): ToolRegistry {
        val r = ToolRegistry()
        fun add(name: String, cat: String, perm: PermissionLevel = PermissionLevel.READ_ONLY, kw: List<String> = emptyList()) {
            r.register(
                ToolSpec(
                    name = name,
                    category = cat,
                    permission = perm,
                    descriptionDe = "Beschreibung $name",
                    descriptionEn = "Description $name",
                    params = listOf(ToolParam("x", "string")),
                    keywordsDe = kw,
                    keywordsEn = kw,
                    handler = { _, _ -> ToolResult(true, "ok") }
                )
            )
        }
        add("set_timer", "timer", PermissionLevel.CONFIRM_REQUIRED, listOf("timer"))
        add("list_timers", "timer", kw = listOf("timer"))
        add("create_note", "notes", PermissionLevel.CONFIRM_REQUIRED, listOf("notiz"))
        add("search_notes", "notes", kw = listOf("notiz"))
        add("list_todos", "todos", kw = listOf("todo"))
        add("add_todo", "todos", PermissionLevel.CONFIRM_REQUIRED, listOf("todo"))
        add("list_calendar_events", "calendar", kw = listOf("termin", "kalender"))
        add("create_calendar_event", "calendar", PermissionLevel.CONFIRM_REQUIRED, listOf("termin"))
        add("set_dnd", "device", PermissionLevel.CONFIRM_REQUIRED, listOf("dnd"))
        add("read_notifications", "notifications", kw = listOf("benachrichtigung"))
        add("prepare_sms", "comms", PermissionLevel.CONFIRM_REQUIRED, listOf("sms"))
        return r
    }

    @Test
    fun testFoldedIndexSavesSignificantTokens() {
        val reg = buildTestRegistry()
        val catalog = McpCatalog(reg)
        val idx = catalog.buildCategoryIndex("de", emptySet(), emptySet())
        val stats = catalog.buildStats(idx, emptyList(), emptyList(), emptySet(), emptySet(), 0, "de")
        assertTrue("Expected index under 250 tokens, got ${stats.activeTokens}", stats.activeTokens < 250)
        assertTrue("Expected >75% savings, got ${stats.savingsPercent}%", stats.savingsPercent >= 75)
        assertTrue(idx.contains("timer(2)"))
        assertTrue(idx.contains("device(1)"))
    }

    @Test
    fun testTaintGuardBlocksHighRiskExpansion() {
        val reg = buildTestRegistry()
        val catalog = McpCatalog(reg)
        val mount = SessionMountState(maxMountedCategories = 2, maxMountedTools = 8, ttlTurns = 2)

        // Safe category can open when tainted
        val safe = mount.open("notes", catalog, tainted = true, pinned = emptySet(), disabled = emptySet(), lang = "de")
        assertTrue(safe.ok)

        // HIGH_RISK category must be blocked after UNTRUSTED_DATA
        val blocked = mount.open("comms", catalog, tainted = true, pinned = emptySet(), disabled = emptySet(), lang = "de")
        assertFalse(blocked.ok)
        assertTrue(blocked.blockedByTaint)
        assertEquals(1, mount.taintBlockedCount())
        assertEquals(CategoryRisk.HIGH_RISK, catalog.descriptor("comms")?.risk)
    }

    @Test
    fun testLruEvictionAndAutoCollapseTtl() {
        val reg = buildTestRegistry()
        val catalog = McpCatalog(reg)
        val mount = SessionMountState(maxMountedCategories = 2, maxMountedTools = 8, ttlTurns = 2)

        mount.open("timer", catalog, false, emptySet(), emptySet(), "de")
        mount.open("notes", catalog, false, emptySet(), emptySet(), "de")
        assertEquals(listOf("timer", "notes"), mount.mountedIds())

        // Opening 3rd evicts oldest non-pinned ("timer")
        val third = mount.open("calendar", catalog, false, emptySet(), emptySet(), "de")
        assertTrue(third.ok)
        assertEquals("timer", third.evicted)
        assertEquals(listOf("notes", "calendar"), mount.mountedIds())

        // Touch calendar, tick twice → notes collapses while calendar stays alive 1 extra turn
        mount.tickTurn(emptySet())
        mount.touch("calendar", emptySet())
        mount.tickTurn(emptySet())
        assertEquals(listOf("calendar"), mount.mountedIds())
    }

    @Test
    fun testHybridFastPathSelectsBestCategory() {
        val reg = buildTestRegistry()
        val router = ToolRouter(reg)
        assertEquals("timer", router.selectBestCategory("Stell mir einen Timer auf 5 Minuten"))
        assertEquals("notifications", router.selectBestCategory("Was steht in meinen Benachrichtigungen?"))
        assertEquals("comms", router.selectBestCategory("Schreib eine SMS an Mama"))
        assertEquals("device", router.selectBestCategory("Bitte Taschenlampe anmachen"))
    }

    @Test
    fun testMcpToolSplitterSeparatesReadWriteAndChunks() {
        val tools = (1..8).map {
            McpDiscoveredTool("get_item_$it", "Reads item $it", emptyList(), isWriteLike = false)
        } + listOf(
            McpDiscoveredTool("turn_on_light", "Turns on light", emptyList(), isWriteLike = true)
        )
        val buckets = McpToolSplitter.bucketize("HomeAssistant", tools, maxPerBucket = 6)
        assertTrue(buckets.containsKey("mcp:homeassistan_r1"))
        assertTrue(buckets.containsKey("mcp:homeassistan_r2"))
        assertTrue(buckets.containsKey("mcp:homeassistan_w"))
        assertEquals(6, buckets["mcp:homeassistan_r1"]?.size)
        assertEquals(2, buckets["mcp:homeassistan_r2"]?.size)
        assertEquals(1, buckets["mcp:homeassistan_w"]?.size)
    }

    @Test
    fun testSafFolderTraversalAndExtensionGuards() {
        assertTrue(SafFolderBridge.isSafeFileName("daily_note.md"))
        assertFalse(SafFolderBridge.isSafeFileName("../secret.md"))
        assertFalse(SafFolderBridge.isSafeFileName("sub/file.txt"))
        assertFalse(SafFolderBridge.isSafeFileName("bad\\file.txt"))
        assertTrue(SafFolderBridge.isAllowedWriteExt("ideas.md"))
        assertTrue(SafFolderBridge.isAllowedWriteExt("todo.txt"))
        assertFalse(SafFolderBridge.isAllowedWriteExt("script.sh"))
        assertTrue(SafFolderBridge.isAllowedReadExt("export.csv"))
        assertFalse(SafFolderBridge.isAllowedReadExt("binary.apk"))
    }

    @Test
    fun testNotificationOtpMaskingAndRingBuffer() {
        NotificationInboxStore.clear()
        NotificationInboxStore.maskSensitive = true
        val masked = NotificationInboxStore.redactSensitive("Bank Login", "Dein TAN Code lautet 482913")
        assertFalse(masked.contains("482913"))
        assertTrue(masked.contains("[••••]"))

        val untouched = NotificationInboxStore.redactSensitive("Meeting", "Treffen um 14 Uhr in Raum 2040")
        assertTrue(untouched.contains("2040"))

        for (i in 1..45) {
            NotificationInboxStore.add(CapturedNotification("k$i", "App", "de.app", "T$i", "Body $i", i * 1000L))
        }
        assertEquals(40, NotificationInboxStore.count())
        NotificationInboxStore.clear()
    }
}
