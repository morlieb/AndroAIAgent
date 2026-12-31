package de.androaiagent.app

import de.androaiagent.app.core.agent.*
import de.androaiagent.app.core.security.PermissionLevel
import org.junit.Assert.*
import org.junit.Test

class MultiToolTests {

    private fun registry(): ToolRegistry {
        val reg = ToolRegistry()
        fun add(name: String, cat: String, params: List<ToolParam> = emptyList(), neverAuto: Boolean = false, destructive: Boolean = false) {
            reg.register(
                ToolSpec(
                    name = name, category = cat, permission = PermissionLevel.CONFIRM_REQUIRED,
                    descriptionDe = name, descriptionEn = name, params = params,
                    keywordsDe = listOf(name), keywordsEn = listOf(name),
                    handler = { _, _ -> ToolResult(true, "ok") },
                    neverAutoApprove = neverAuto, isMediaDestructive = destructive
                )
            )
        }
        add("set_timer", "timer", listOf(ToolParam("duration_seconds", "integer", required = true)))
        add("add_todo", "todos", listOf(ToolParam("title", "string", required = true)))
        add("create_note", "notes", listOf(ToolParam("title", "string", required = true), ToolParam("content", "string", required = true)))
        add("gallery_request_trash_media", "gallery", destructive = true)
        add("mcp_open", "_meta")
        return reg
    }

    private val names = listOf("set_timer", "add_todo", "create_note", "gallery_request_trash_media", "mcp_open")
    private val paramMap = mapOf(
        "set_timer" to setOf("duration_seconds"),
        "add_todo" to setOf("title"),
        "create_note" to setOf("title", "content"),
        "gallery_request_trash_media" to emptySet(),
        "mcp_open" to setOf("category")
    )

    @Test
    fun parseValidBatch() {
        val raw = """{"action":"batch","calls":[{"action":"set_timer","duration_seconds":300},{"action":"add_todo","title":"Wäsche holen"}]}"""
        val calls = SchemaProtocol.parseModelBatch(raw, names, paramMap)
        assertNotNull(calls)
        assertEquals(2, calls!!.size)
        assertEquals("set_timer", calls[0].action)
        assertEquals(300, calls[0].args["duration_seconds"])
        assertEquals("add_todo", calls[1].action)
        assertTrue(SchemaProtocol.batchIsSafe(calls, registry()))
    }

    @Test
    fun parseBatchInToolCallTag() {
        val raw = """<tool_call>{"action":"batch","calls":[{"action":"set_timer","duration_seconds":60},{"action":"create_note","title":"T","content":"C"}]}</tool_call>"""
        val calls = SchemaProtocol.parseModelBatch(raw, names, paramMap)
        assertNotNull(calls)
        assertEquals(2, calls!!.size)
    }

    @Test
    fun invalidCallsAreDroppedAndSingleCallRejected() {
        val raw = """{"action":"batch","calls":[{"action":"unknown_tool"},{"action":"set_timer","duration_seconds":10}]}"""
        assertNull(SchemaProtocol.parseModelBatch(raw, names, paramMap))
    }

    @Test
    fun destructiveAndMetaBatchesAreUnsafe() {
        val destructive = listOf(
            ParsedAction("set_timer", mapOf("duration_seconds" to 10)),
            ParsedAction("gallery_request_trash_media", emptyMap())
        )
        assertFalse(SchemaProtocol.batchIsSafe(destructive, registry()))
        val meta = listOf(
            ParsedAction("mcp_open", mapOf("category" to "timer")),
            ParsedAction("set_timer", mapOf("duration_seconds" to 10))
        )
        assertFalse(SchemaProtocol.batchIsSafe(meta, registry()))
    }

    @Test
    fun duplicateCallsAreUnsafeAndTooManyRejected() {
        val dup = listOf(
            ParsedAction("set_timer", mapOf("duration_seconds" to 10)),
            ParsedAction("set_timer", mapOf("duration_seconds" to 10))
        )
        assertFalse(SchemaProtocol.batchIsSafe(dup, registry()))
        val five = (1..5).map { ParsedAction("set_timer", mapOf("duration_seconds" to it)) }
        assertFalse(SchemaProtocol.batchIsSafe(five, registry()))
    }

    @Test
    fun parseModelActionStillHandlesSingleActions() {
        val parsed = SchemaProtocol.parseModelAction("""{"action":"set_timer","duration_seconds":42}""", names, paramMap)
        assertEquals("set_timer", parsed.action)
        assertEquals(42, parsed.args["duration_seconds"])
    }
}
