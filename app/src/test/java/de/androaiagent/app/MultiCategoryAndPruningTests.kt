package de.androaiagent.app

import de.androaiagent.app.core.agent.AgentEngine
import de.androaiagent.app.core.agent.AgentPersistenceHooks
import de.androaiagent.app.core.agent.McpCatalog
import de.androaiagent.app.core.agent.SavedTaskState
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolRouter
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.config.AgentSettings
import de.androaiagent.app.core.device.DeviceTelemetry
import de.androaiagent.app.core.network.CompletionResult
import de.androaiagent.app.core.network.LlmClient
import de.androaiagent.app.core.security.PermissionLevel
import de.androaiagent.app.core.security.PolicyEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MultiCategoryAndPruningTests {

    private fun sampleRegistry(): ToolRegistry {
        val reg = ToolRegistry()
        fun add(name: String, cat: String, kwDe: List<String>, kwEn: List<String>) {
            reg.register(
                ToolSpec(
                    name = name,
                    category = cat,
                    permission = PermissionLevel.READ_ONLY,
                    descriptionDe = "Tool $name",
                    descriptionEn = "Tool $name",
                    params = listOf(ToolParam("q", "string", required = false)),
                    keywordsDe = kwDe,
                    keywordsEn = kwEn,
                    handler = { _, _ -> ToolResult(true, "ok:$name") }
                )
            )
        }
        add("list_notifications", "notifications", listOf("benachrichtigung", "mails"), listOf("notification", "messages"))
        add("create_calendar_event", "calendar", listOf("termin", "kalender"), listOf("event", "calendar"))
        add("search_documents", "documents", listOf("pdf", "dokument"), listOf("pdf", "document"))
        add("create_note", "notes", listOf("notiz", "speichern"), listOf("note", "save"))
        add("set_timer", "timer", listOf("timer", "minuten"), listOf("timer", "minutes"))
        add("get_battery_info", "utils", listOf("akku", "briefing"), listOf("battery", "briefing"))
        return reg
    }

    private fun noOpHooks(): AgentPersistenceHooks = object : AgentPersistenceHooks {
        private var seq = 0
        override fun getIdempotency(executionId: String): ToolResult? = null
        override fun putIdempotency(executionId: String, toolName: String, result: ToolResult) {}
        override fun logAudit(
            sessionId: String, userPrompt: String, model: String, toolName: String,
            argsJson: String, policyDecision: String, approved: Boolean, resultSummary: String, undoId: String?
        ) {}
        override fun createTask(goal: String, lang: String, maxSteps: Int): SavedTaskState =
            SavedTaskState("t${++seq}", goal, lang, "running", 0, maxSteps, "{}", "", "", 0L)
        override fun saveTask(taskId: String, status: String, step: Int, stateJson: String, lastReply: String, error: String) {}
        override fun getTask(taskId: String): SavedTaskState? = null
        override fun getLatestPausedTask(): SavedTaskState? = null
    }

    @Test
    fun testSelectTopCategoriesCompoundPrompts() {
        val router = ToolRouter(sampleRegistry(), maxTools = 6)

        val cats1 = router.selectTopCategories("prüfe meine Mails und trage den Termin ein", maxCategories = 2)
        assertEquals(2, cats1.size)
        assertTrue("Expected notifications in $cats1", "notifications" in cats1)
        assertTrue("Expected calendar in $cats1", "calendar" in cats1)

        val cats2 = router.selectTopCategories("PDF durchsuchen und Notiz speichern", maxCategories = 2)
        assertEquals(2, cats2.size)
        assertTrue("Expected documents in $cats2", "documents" in cats2)
        assertTrue("Expected notes in $cats2", "notes" in cats2)

        val disabled = router.selectTopCategories("prüfe meine Mails und trage den Termin ein", disabled = setOf("notifications"), maxCategories = 2)
        assertFalse("notifications" in disabled)
        assertTrue("calendar" in disabled)
    }

    @Test
    fun testGreetingOrCapabilityQuery() {
        val router = ToolRouter(sampleRegistry(), maxTools = 6)
        assertTrue(router.isGreetingOrCapabilityQuery("Hi AndroAiAgent, how can you assist me?"))
        assertTrue(router.isGreetingOrCapabilityQuery("was kannst du?"))
        assertTrue(router.isGreetingOrCapabilityQuery("Hallo"))
        assertFalse(router.isGreetingOrCapabilityQuery("Stelle einen Timer auf 5 Minuten"))
        assertFalse(router.isGreetingOrCapabilityQuery("Trage morgen um 10 Uhr einen Zahnarzttermin ein"))
    }

    @Test
    fun testDefaultV24Settings() {
        val cfg = AgentSettings()
        assertTrue(cfg.mcpSubagentEnabled)
        assertTrue(cfg.ephemeralMcpPruning)
    }

    @Test
    fun testSubagentFallbackSkipsGreetingAndPrunesMcpOpen() = runBlocking {
        val reg = sampleRegistry()
        var subagentCalls = 0
        val seenMessagesInTurn = mutableListOf<List<Pair<String, String>>>()

        val replies = ArrayDeque(listOf(
            // Ambiguous run: step 1 mcp_open, step 2 real tool, step 3 final answer
            """{"action":"${McpCatalog.META_OPEN}","category":"notes"}""",
            """{"action":"create_note","q":"hello"}""",
            """{"action":"final_answer","message":"Erledigt."}""",
            // Greeting run: direct final answer
            """{"action":"final_answer","message":"Hallo! Ich helfe lokal."}"""
        ))

        val fakeClient = object : LlmClient {
            override suspend fun listModels() = listOf("fake")
            override suspend fun chatCompletion(
                messages: List<Pair<String, String>>,
                model: String?,
                maxTokens: Int,
                temperature: Double,
                stop: List<String>,
                responseFormat: JSONObject?,
                enableThinking: Boolean,
                stream: Boolean,
                onToken: ((String) -> Unit)?,
                onRetry: ((String, Int, Int) -> Unit)?
            ): CompletionResult {
                seenMessagesInTurn.add(messages)
                return CompletionResult(
                    content = replies.removeFirst(),
                    finishReason = "stop",
                    model = "fake",
                    tokensPerSec = 20.0,
                    elapsedMs = 50L
                )
            }
        }

        val engine = AgentEngine(
            registry = reg,
            policy = PolicyEngine(),
            settingsProvider = {
                AgentSettings(
                    progressiveMcpEnabled = true,
                    mcpSubagentEnabled = true,
                    ephemeralMcpPruning = true,
                    fastPathEnabled = false,
                    thermalPacingEnabled = false
                )
            },
            llmClientProvider = { fakeClient },
            telemetryProvider = { DeviceTelemetry(batteryPercent = 80, isCharging = true, temperatureC = 30.0) },
            hooks = noOpHooks(),
            mcpDeciderProvider = { _, _, _, _ ->
                subagentCalls++
                listOf("utils")
            }
        )

        // 1) Ambiguous non-greeting prompt -> triggers seq_id=1 subagent once, then prunes mcp_open before final_answer turn
        val r1 = engine.runTurn("Starte die Auswertung", forceSlm = true)
        assertEquals("Erledigt.", r1.reply)
        assertEquals(1, subagentCalls)
        assertTrue("Expected mcp_subagent trace", r1.trace.any { it.kind == "mcp_subagent" })
        assertTrue("Expected mcp_prune trace", r1.trace.any { it.kind == "mcp_prune" })

        val lastPromptMsgs = seenMessagesInTurn[2].joinToString("\n") { it.second }
        assertFalse("Old successful mcp_open observation should be pruned from working context", lastPromptMsgs.contains("[OBSERVATION:${McpCatalog.META_OPEN}:ok=true]"))

        // 2) Greeting prompt -> must NOT call seq_id=1 subagent
        val r2 = engine.runTurn("Hi AndroAiAgent, how can you assist me?", forceSlm = true)
        assertEquals("Hallo! Ich helfe lokal.", r2.reply)
        assertEquals("Greeting must not invoke MCP subagent", 1, subagentCalls)
    }

    @Test
    fun testFlashlightFastPath() {
        val m1 = de.androaiagent.app.core.agent.HybridDispatcher.match("turn on flashlight for 5 seconds", "en")
        assertNotNull(m1)
        assertEquals("set_flashlight", m1?.toolName)
        assertEquals(true, m1?.args?.get("enabled"))
        assertEquals(5, m1?.args?.get("duration_seconds"))

        val m2 = de.androaiagent.app.core.agent.HybridDispatcher.match("schalte die Taschenlampe für 10 Sekunden ein", "de")
        assertNotNull(m2)
        assertEquals("set_flashlight", m2?.toolName)
        assertEquals(true, m2?.args?.get("enabled"))
        assertEquals(10, m2?.args?.get("duration_seconds"))

        val m3 = de.androaiagent.app.core.agent.HybridDispatcher.match("flashlight off", "en")
        assertNotNull(m3)
        assertEquals("set_flashlight", m3?.toolName)
        assertEquals(false, m3?.args?.get("enabled"))

        val m4 = de.androaiagent.app.core.agent.HybridDispatcher.match("wie funktioniert eine Taschenlampe?", "de")
        assertNull(m4)

        val m5 = de.androaiagent.app.core.agent.HybridDispatcher.match("aktiviere die Taschenlampe dieses geräts", "de")
        assertNotNull("Expected Fast-Path match for 'aktiviere'", m5)
        assertEquals("set_flashlight", m5?.toolName)
        assertEquals(true, m5?.args?.get("enabled"))

        val m6 = de.androaiagent.app.core.agent.HybridDispatcher.match("deaktiviere die Taschenlampe", "de")
        assertNotNull("Expected Fast-Path match for 'deaktiviere'", m6)
        assertEquals("set_flashlight", m6?.toolName)
        assertEquals(false, m6?.args?.get("enabled"))

        val m7 = de.androaiagent.app.core.agent.HybridDispatcher.match("schalte die Taschenlampe aus", "de")
        assertNotNull(m7)
        assertEquals("set_flashlight", m7?.toolName)
        assertEquals(false, m7?.args?.get("enabled"))
    }

    @Test
    fun testMcpOpenSchemaExcludesAlreadyMountedCategories() = runBlocking {
        val reg = sampleRegistry()
        var capturedOpenEnum: List<String> = emptyList()
        var capturedSystemPrompt = ""
        val fakeClient = object : LlmClient {
            override suspend fun listModels() = listOf("fake")
            override suspend fun chatCompletion(
                messages: List<Pair<String, String>>,
                model: String?,
                maxTokens: Int,
                temperature: Double,
                stop: List<String>,
                responseFormat: JSONObject?,
                enableThinking: Boolean,
                stream: Boolean,
                onToken: ((String) -> Unit)?,
                onRetry: ((String, Int, Int) -> Unit)?
            ): CompletionResult {
                capturedSystemPrompt = messages.firstOrNull { it.first == "system" }?.second.orEmpty()
                val oneOf = responseFormat?.optJSONObject("json_schema")?.optJSONObject("schema")?.optJSONArray("oneOf")
                if (oneOf != null) {
                    for (i in 0 until oneOf.length()) {
                        val v = oneOf.getJSONObject(i)
                        val act = v.optJSONObject("properties")?.optJSONObject("action")?.optString("const")
                        if (act == McpCatalog.META_OPEN) {
                            val arr = v.optJSONObject("properties")?.optJSONObject("category")?.optJSONArray("enum")
                            if (arr != null) capturedOpenEnum = (0 until arr.length()).map { arr.getString(it) }
                        }
                    }
                }
                return CompletionResult(
                    content = """{"action":"final_answer","message":"OK"}""",
                    finishReason = "stop",
                    model = "fake",
                    tokensPerSec = 20.0,
                    elapsedMs = 20L
                )
            }
        }
        val engine = AgentEngine(
            registry = reg,
            policy = PolicyEngine(),
            settingsProvider = {
                AgentSettings(progressiveMcpEnabled = true, fastPathEnabled = false, thermalPacingEnabled = false)
            },
            llmClientProvider = { fakeClient },
            telemetryProvider = { DeviceTelemetry(batteryPercent = 80, isCharging = true, temperatureC = 30.0) },
            hooks = noOpHooks()
        )
        engine.runTurn("Timer 5 Minuten stellen", forceSlm = true)
        assertFalse("Already mounted 'timer' must NOT be offered in mcp_open enum: $capturedOpenEnum", "timer" in capturedOpenEnum)
        assertTrue("Unmounted 'notes' should still be in mcp_open enum", "notes" in capturedOpenEnum)
        assertFalse("System prompt must not leak internal OBSERVATION marker", capturedSystemPrompt.contains("OBSERVATION"))
    }

    @Test
    fun testMcpOpenCircuitBreakerRemovesMetaToolAfterRepeatedLoops() = runBlocking {
        val reg = sampleRegistry()
        val hasMetaOpenPerTurn = mutableListOf<Boolean>()
        val openEnumsPerTurn = mutableListOf<List<String>>()
        val replies = ArrayDeque(listOf(
            """{"action":"${McpCatalog.META_OPEN}","category":"notes"}""",
            """{"action":"${McpCatalog.META_OPEN}","category":"calendar"}""",
            """{"action":"${McpCatalog.META_OPEN}","category":"notes"}""",     // 1st loop break -> notes dropped from enum
            """{"action":"${McpCatalog.META_OPEN}","category":"calendar"}""",  // 2nd loop break -> mcp_open removed completely
            """{"action":"final_answer","message":"Fertig."}"""
        ))
        val fakeClient = object : LlmClient {
            override suspend fun listModels() = listOf("fake")
            override suspend fun chatCompletion(
                messages: List<Pair<String, String>>,
                model: String?,
                maxTokens: Int,
                temperature: Double,
                stop: List<String>,
                responseFormat: JSONObject?,
                enableThinking: Boolean,
                stream: Boolean,
                onToken: ((String) -> Unit)?,
                onRetry: ((String, Int, Int) -> Unit)?
            ): CompletionResult {
                val oneOf = responseFormat?.optJSONObject("json_schema")?.optJSONObject("schema")?.optJSONArray("oneOf")
                var foundOpen = false
                val enumVals = mutableListOf<String>()
                if (oneOf != null) {
                    for (i in 0 until oneOf.length()) {
                        val v = oneOf.getJSONObject(i)
                        val act = v.optJSONObject("properties")?.optJSONObject("action")?.optString("const")
                        if (act == McpCatalog.META_OPEN) {
                            foundOpen = true
                            val arr = v.optJSONObject("properties")?.optJSONObject("category")?.optJSONArray("enum")
                            if (arr != null) for (j in 0 until arr.length()) enumVals.add(arr.getString(j))
                        }
                    }
                }
                hasMetaOpenPerTurn.add(foundOpen)
                openEnumsPerTurn.add(enumVals)
                return CompletionResult(
                    content = replies.removeFirst(),
                    finishReason = "stop",
                    model = "fake",
                    tokensPerSec = 20.0,
                    elapsedMs = 20L
                )
            }
        }
        val engine = AgentEngine(
            registry = reg,
            policy = PolicyEngine(),
            settingsProvider = {
                AgentSettings(progressiveMcpEnabled = true, fastPathEnabled = false, thermalPacingEnabled = false)
            },
            llmClientProvider = { fakeClient },
            telemetryProvider = { DeviceTelemetry(batteryPercent = 80, isCharging = true, temperatureC = 30.0) },
            hooks = noOpHooks()
        )
        val res = engine.runTurn("Starte Aufgabe", forceSlm = true)
        assertEquals("Fertig.", res.reply)
        assertFalse("Blocked 'notes' must be dropped from mcp_open enum on turn 4: ${openEnumsPerTurn[3]}", "notes" in openEnumsPerTurn[3])
        assertFalse("After 2 loop breaks, mcp_open must be completely suspended on turn 5", hasMetaOpenPerTurn[4])
    }

    @Test
    fun testMcpCloseAndSequentialAllCategoriesBrowsing() = runBlocking {
        val reg = sampleRegistry()
        val hasMetaClosePerTurn = mutableListOf<Boolean>()
        val closeEnumPerTurn = mutableListOf<List<String>>()
        val capturedPrompts = mutableListOf<String>()
        val seenObservations = mutableListOf<String>()

        val replies = ArrayDeque(listOf(
            // Step 1: open notifications (0 mounted -> mcp_close must NOT be offered yet)
            """{"action":"${McpCatalog.META_OPEN}","category":"notifications"}""",
            // Step 2: open calendar (notifications mounted -> mcp_close MUST be offered)
            """{"action":"${McpCatalog.META_OPEN}","category":"calendar"}""",
            // Step 3: open documents (evicts notifications, keeps calendar)
            """{"action":"${McpCatalog.META_OPEN}","category":"documents"}""",
            // Step 4: open notes
            """{"action":"${McpCatalog.META_OPEN}","category":"notes"}""",
            // Step 5: open timer
            """{"action":"${McpCatalog.META_OPEN}","category":"timer"}""",
            // Step 6: open utils
            """{"action":"${McpCatalog.META_OPEN}","category":"utils"}""",
            // Step 7: close all categories
            """{"action":"${McpCatalog.META_CLOSE}","category":"all"}""",
            // Step 8: re-open notifications after close(all) must SUCCEED cleanly!
            """{"action":"${McpCatalog.META_OPEN}","category":"notifications"}""",
            // Step 9: finish
            """{"action":"final_answer","message":"Alle Kategorien durchlaufen."}"""
        ))

        val fakeClient = object : LlmClient {
            override suspend fun listModels() = listOf("fake")
            override suspend fun chatCompletion(
                messages: List<Pair<String, String>>,
                model: String?,
                maxTokens: Int,
                temperature: Double,
                stop: List<String>,
                responseFormat: JSONObject?,
                enableThinking: Boolean,
                stream: Boolean,
                onToken: ((String) -> Unit)?,
                onRetry: ((String, Int, Int) -> Unit)?
            ): CompletionResult {
                capturedPrompts.add(messages.joinToString("\n") { it.second })
                messages.lastOrNull { it.second.startsWith("[OBSERVATION:") }?.let { seenObservations.add(it.second) }

                val oneOf = responseFormat?.optJSONObject("json_schema")?.optJSONObject("schema")?.optJSONArray("oneOf")
                var foundClose = false
                val closeVals = mutableListOf<String>()
                if (oneOf != null) {
                    for (i in 0 until oneOf.length()) {
                        val v = oneOf.getJSONObject(i)
                        val act = v.optJSONObject("properties")?.optJSONObject("action")?.optString("const")
                        if (act == McpCatalog.META_CLOSE) {
                            foundClose = true
                            val arr = v.optJSONObject("properties")?.optJSONObject("category")?.optJSONArray("enum")
                            if (arr != null) for (j in 0 until arr.length()) closeVals.add(arr.getString(j))
                        }
                    }
                }
                hasMetaClosePerTurn.add(foundClose)
                closeEnumPerTurn.add(closeVals)
                return CompletionResult(
                    content = replies.removeFirst(),
                    finishReason = "stop",
                    model = "fake",
                    tokensPerSec = 25.0,
                    elapsedMs = 15L
                )
            }
        }

        val engine = AgentEngine(
            registry = reg,
            policy = PolicyEngine(),
            settingsProvider = {
                AgentSettings(
                    progressiveMcpEnabled = true,
                    ephemeralMcpPruning = true,
                    fastPathEnabled = false,
                    thermalPacingEnabled = false,
                    maxSteps = 20
                )
            },
            llmClientProvider = { fakeClient },
            telemetryProvider = { DeviceTelemetry(batteryPercent = 80, isCharging = true, temperatureC = 30.0) },
            hooks = noOpHooks()
        )

        val res = engine.runTurn("Zeige mir bitte der Reihe nach die Werkzeuge", forceSlm = true)
        assertEquals("Alle Kategorien durchlaufen.", res.reply)
        assertFalse("mcp_close must NOT be offered when 0 categories are mounted", hasMetaClosePerTurn[0])
        assertTrue("mcp_close MUST be offered once a category is mounted", hasMetaClosePerTurn[1])
        assertTrue("mcp_close enum must include 'all'", "all" in closeEnumPerTurn[1])
        assertTrue("mcp_open observation must list tool names", seenObservations.any { it.contains("list_notifications") })
        assertTrue("Checkpoint facts must retain opened MCP tool summary after pruning", capturedPrompts[6].contains("mcp:notifications="))
        assertTrue("mcp_close(all) must succeed", seenObservations.any { it.startsWith("[OBSERVATION:${McpCatalog.META_CLOSE}:ok=true]") })
        assertTrue("System prompt after mcp_close(all) must state [none]", capturedPrompts[7].contains("[none]"))
        assertTrue("Re-opening notifications after close(all) must succeed", seenObservations.last().startsWith("[OBSERVATION:${McpCatalog.META_OPEN}:ok=true]"))
        assertFalse("Must never trigger loop_breaker during clean sequential browse", res.trace.any { it.kind == "loop_breaker" })
    }
}
