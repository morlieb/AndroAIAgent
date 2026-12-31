package de.androaiagent.app

import de.androaiagent.app.core.agent.McpCatalog
import de.androaiagent.app.core.agent.SchemaProtocol
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.data.JobQueuePolicy
import de.androaiagent.app.data.QueuedJobItem
import org.junit.Assert.*
import org.junit.Test

class JobQueueAndSchemaOneOfTests {

    @Test
    fun testOneOfSchemaRequiresCategoryForMcpOpen() {
        val mcpOpen = ToolSpec(
            name = McpCatalog.META_OPEN,
            category = "_meta",
            permission = PermissionLevel.READ_ONLY,
            descriptionDe = "Kategorie öffnen",
            descriptionEn = "Open category",
            params = listOf(ToolParam("category", "string", required = true, enumValues = listOf("timer", "notes"))),
            keywordsDe = emptyList(),
            keywordsEn = emptyList(),
            handler = { _, _ -> ToolResult(true, "ok") }
        )
        val rf = SchemaProtocol.buildActionResponseFormat(listOf(mcpOpen))
        val oneOf = rf.getJSONObject("json_schema").getJSONObject("schema").getJSONArray("oneOf")
        // final_answer + mcp_open + batch variant
        assertEquals(3, oneOf.length())

        val finalVariant = oneOf.getJSONObject(0)
        assertEquals("final_answer", finalVariant.getJSONObject("properties").getJSONObject("action").getString("const"))
        assertEquals(2, finalVariant.getJSONArray("required").length())

        val openVariant = oneOf.getJSONObject(1)
        assertEquals(McpCatalog.META_OPEN, openVariant.getJSONObject("properties").getJSONObject("action").getString("const"))
        val reqList = (0 until openVariant.getJSONArray("required").length()).map { openVariant.getJSONArray("required").getString(it) }
        assertTrue("category MUST be required on mcp_open", "category" in reqList)
        assertFalse("message must NOT be present on mcp_open", openVariant.getJSONObject("properties").has("message"))

        val batchVariant = oneOf.getJSONObject(2)
        assertEquals("batch", batchVariant.getJSONObject("properties").getJSONObject("action").getString("const"))
        assertEquals(SchemaProtocol.MAX_BATCH_CALLS, batchVariant.getJSONObject("properties").getJSONObject("calls").getInt("maxItems"))
    }

    @Test
    fun testStripThinkingBlocks() {
        val raw = "<think>Hmm let me check which tool fits best.</think>\n{\"action\":\"final_answer\",\"message\":\"Hallo!\"}"
        val parsed = SchemaProtocol.parseModelAction(raw, listOf("final_answer"))
        assertEquals("final_answer", parsed.action)
        assertEquals("Hallo!", parsed.message)
        assertFalse(parsed.message.contains("<think>"))
    }

    @Test
    fun testJobQueueChargingGateAndPriority() {
        val jLow = QueuedJobItem("j1", "Low", "p", priority = "low", requiresCharging = true, maxSteps = 30, createdAtMs = 1)
        val jHigh = QueuedJobItem("j2", "High", "p", priority = "high", requiresCharging = true, maxSteps = 40, createdAtMs = 2)
        val jAny = QueuedJobItem("j3", "Any", "p", priority = "normal", requiresCharging = false, maxSteps = 15, createdAtMs = 3)

        assertFalse(JobQueuePolicy.canRunNow(jHigh, isCharging = false))
        assertTrue(JobQueuePolicy.canRunNow(jHigh, isCharging = true))
        assertTrue(JobQueuePolicy.canRunNow(jHigh, isCharging = false, forceOverride = true))

        // On battery -> only non-charging job runs
        assertEquals("j3", JobQueuePolicy.pickNextRunnable(listOf(jLow, jHigh, jAny), isCharging = false)?.id)
        // On charger -> high priority runs first
        assertEquals("j2", JobQueuePolicy.pickNextRunnable(listOf(jLow, jHigh, jAny), isCharging = true)?.id)

        assertEquals(5, JobQueuePolicy.clampSteps(1))
        assertEquals(50, JobQueuePolicy.clampSteps(99))
        assertEquals(25, JobQueuePolicy.clampSteps(25))
    }
}
