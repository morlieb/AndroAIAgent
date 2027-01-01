package de.androaiagent.app

import de.androaiagent.app.core.agent.*
import de.androaiagent.app.core.config.AgentSettings
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.device.DeviceProfiles
import de.androaiagent.app.core.device.DeviceTelemetry
import de.androaiagent.app.core.i18n.I18n
import de.androaiagent.app.core.models.HuggingFaceHub
import de.androaiagent.app.core.models.HuggingFaceUrlValidator
import de.androaiagent.app.core.models.RamFitLevel
import de.androaiagent.app.core.security.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime

class HardeningAndCoreTests {

    @Test
    fun testNetworkFirewall() {
        assertTrue(NetworkFirewall.validate("http://127.0.0.1:8080/v1", NetworkMode.LOCALHOST_ONLY, false).allowed)
        assertTrue(NetworkFirewall.validate("http://localhost:8080/v1", NetworkMode.LOCALHOST_ONLY, false).allowed)
        assertFalse(NetworkFirewall.validate("http://192.168.1.10:8080/v1", NetworkMode.LOCALHOST_ONLY, false).allowed)
        assertFalse(NetworkFirewall.validate("http://example.com/v1", NetworkMode.LOCALHOST_ONLY, false).allowed)

        assertTrue(NetworkFirewall.validate("http://192.168.178.42:8080/v1", NetworkMode.PRIVATE_LAN_TAILSCALE, false).allowed)
        assertTrue(NetworkFirewall.validate("http://100.88.12.5:8080/v1", NetworkMode.PRIVATE_LAN_TAILSCALE, false).allowed)
        assertFalse(NetworkFirewall.validate("http://8.8.8.8:8080/v1", NetworkMode.PRIVATE_LAN_TAILSCALE, false).allowed)
        assertFalse(NetworkFirewall.validate("http://user:pass@127.0.0.1:8080/v1", NetworkMode.LOCALHOST_ONLY, false).allowed)
        assertFalse(NetworkFirewall.validate("file:///etc/passwd", NetworkMode.PRIVATE_LAN_TAILSCALE, false).allowed)

        assertFalse(NetworkFirewall.validate("https://api.example.com/v1", NetworkMode.HTTPS_STRICT, false).allowed)
        assertTrue(NetworkFirewall.validate("https://api.example.com/v1", NetworkMode.HTTPS_STRICT, true).allowed)
        assertFalse(NetworkFirewall.validate("http://192.168.1.1:8080/v1", NetworkMode.HTTPS_STRICT, true).allowed)
    }

    @Test
    fun testFileSandbox() {
        val root = Files.createTempDirectory("pp_sandbox").toFile()
        try {
            val safe = FileSandbox.resolveSafe(root, "notes/test.md")
            assertTrue(safe.canonicalPath.startsWith(root.canonicalPath + File.separator))

            assertThrows(SandboxViolationException::class.java) {
                FileSandbox.resolveSafe(root, "../outside.md")
            }
            assertThrows(SandboxViolationException::class.java) {
                FileSandbox.resolveSafe(root, "notes/bad\u0000.md")
            }
            assertThrows(SandboxViolationException::class.java) {
                FileSandbox.resolveSafe(root, "/etc/passwd")
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun testPolicyEngineAndTaintPrivilegeDrop() {
        val engine = PolicyEngine(offlineOnly = true, hitlMode = HitlMode.AUTO)
        val writeTool = ToolSpec(
            name = "write_note", category = "notes", permission = PermissionLevel.CONFIRM_REQUIRED,
            descriptionDe = "", descriptionEn = "",
            params = listOf(ToolParam("title", "string", required = true, maxLength = 50), ToolParam("days", "integer", minInt = 1, maxInt = 10)),
            keywordsDe = emptyList(), keywordsEn = emptyList(),
            handler = { _, _ -> ToolResult(true, "ok") }
        )
        val netTool = writeTool.copy(name = "web_fetch", permission = PermissionLevel.READ_ONLY, requiresNetwork = true)

        assertFalse(engine.evaluate(null, "rm_rf", emptyMap(), false, "en").allowed)
        assertEquals("OFFLINE_BLOCKED", engine.evaluate(netTool, "web_fetch", mapOf("title" to "x"), false, "en").decisionCode)
        assertFalse(engine.evaluate(writeTool, "write_note", mapOf("title" to "ok", "days" to 99), false, "en").allowed)

        // AUTO allows clean write without prompt
        val vClean = engine.evaluate(writeTool, "write_note", mapOf("title" to "ok", "days" to 3), false, "en")
        assertTrue(vClean.allowed && !vClean.requiresConfirmation)

        // TAINTED forces HITL confirmation even in AUTO mode!
        val vTainted = engine.evaluate(writeTool, "write_note", mapOf("title" to "ok", "days" to 3), true, "de")
        assertTrue(vTainted.allowed && vTainted.requiresConfirmation && vTainted.taintedOverride)
        assertEquals("HITL_TAINTED", vTainted.decisionCode)
    }

    @Test
    fun testAuditHashChainAndTamperDetection() {
        val p1 = AuditHashChain.canonicalPayload(1000L, "s1", "hi", "m", "set_timer", "{}", "HITL_REQUIRED", true, "ok1", "u1")
        val h1 = AuditHashChain.computeEntryHash(AuditHashChain.GENESIS_HASH, p1)
        val p2 = AuditHashChain.canonicalPayload(2000L, "s1", "hi2", "m", "create_note", "{}", "HITL_REQUIRED", true, "ok2", "u2")
        val h2 = AuditHashChain.computeEntryHash(h1, p2)

        val e1 = AuditHashChain.AuditEntry(1, 1000L, "s1", "hi", "m", "set_timer", "{}", "HITL_REQUIRED", true, "ok1", "u1", AuditHashChain.GENESIS_HASH, h1)
        val e2 = AuditHashChain.AuditEntry(2, 2000L, "s1", "hi2", "m", "create_note", "{}", "HITL_REQUIRED", true, "ok2", "u2", h1, h2)

        assertEquals(true to 2, AuditHashChain.verifyChain(listOf(e1, e2)))
        assertEquals(false to 2, AuditHashChain.verifyChain(listOf(e1.copy(resultSummary = "HACKED"), e2)))
    }

    @Test
    fun testSchemaProtocolRepairAndParsing() {
        val tools = listOf(
            ToolSpec("set_timer", "timer", PermissionLevel.CONFIRM_REQUIRED, "", "", listOf(ToolParam("duration_seconds", "integer", true)), emptyList(), emptyList(), { _, _ -> ToolResult(true, "") })
        )
        val schema = SchemaProtocol.buildActionResponseFormat(tools)
        assertEquals("json_schema", schema.getString("type"))

        val raw = "<tool_call>{\"action\":“set_timer”,\"duration_seconds\":300,}</tool_call>"
        val parsed = SchemaProtocol.parseModelAction(raw, listOf("set_timer"), mapOf("set_timer" to setOf("duration_seconds")))
        assertEquals("set_timer", parsed.action)
        assertEquals(300, parsed.args["duration_seconds"])
        assertTrue(parsed.repaired)
    }

    @Test
    fun testCronParser() {
        val nxt = CronParser.nextRun("@morning", LocalDateTime.of(2026, 12, 21, 7, 10))
        assertEquals(LocalDateTime.of(2026, 12, 21, 8, 0), nxt)

        val nxtStep = CronParser.nextRun("*/15 * * * *", LocalDateTime.of(2026, 12, 21, 10, 4))
        assertEquals(LocalDateTime.of(2026, 12, 21, 10, 15), nxtStep)

        val parsed = CronParser.parse("0 9 * * 1-5")
        assertEquals(setOf(1, 2, 3, 4, 5), parsed.daysOfWeekCron)
    }

    @Test
    fun testSafeMathAndUnitConversion() {
        assertEquals(14.0, SafeMathEvaluator.evaluateExpression("2 + 3 * 4"), 0.001)
        assertEquals(5.0, SafeMathEvaluator.evaluateExpression("sqrt(25)"), 0.001)
        assertEquals(10.0, SafeMathEvaluator.evaluateExpression("(2 + 3)^2 - 15"), 0.001)
        assertEquals(6.2137, SafeMathEvaluator.convertUnit(10.0, "km", "mi")!!, 0.01)
        assertEquals(212.0, SafeMathEvaluator.convertUnit(100.0, "c", "f")!!, 0.01)
        assertThrows(IllegalArgumentException::class.java) { SafeMathEvaluator.evaluateExpression("Runtime.exec('ls')") }
    }

    @Test
    fun testDateExtractorAndReconciler() {
        val hints = DateExtractor.extract("Steuererklärung Frist: 23.12.2026\nVersicherung kündigen bis 2026-12-28")
        assertEquals(2, hints.size)
        assertEquals("2026-12-23", hints[0].date)
        assertEquals("2026-12-28", hints[1].date)

        val today = LocalDate.of(2026, 12, 21)
        val t1 = SimpleTodo("t1", "Steuererklärung abgeben", "open", "high", "2026-12-22", "", "")
        val t2 = SimpleTodo("t2", "Altes Todo", "open", "low", "2026-12-19", "", "")
        val evs = listOf(SimpleEvent("e1", "Meeting", "2026-12-22T09:00", "2026-12-22T10:30"))
        val docs = listOf(
            DocDeadlineItem("d1", "Steuer", "documents/steuer.pdf", "2026-12-23", "deadline", "Steuererklärung Frist 23.12.2026"),
            DocDeadlineItem("d2", "Versicherung", "documents/ver.txt", "2026-12-28", "deadline", "Versicherung kündigen")
        )
        val rec = Reconciler.reconcile(listOf(t1, t2), listOf(t1, t2), evs, docs, today = today, lang = "de")
        assertEquals(1, rec.overdue.size)
        assertEquals(1, rec.docMismatches.size)
        assertEquals(1, rec.newDocDeadlines.size)
        assertEquals(2, rec.unscheduled.size)

        val plan = Reconciler.autoPlanDay(LocalDate.of(2026, 12, 22), listOf(t1), evs, "de")
        assertEquals(1, plan.size)
        assertTrue(plan[0].second.startIso.contains("10:30"))
    }

    @Test
    fun testDispatcherLanguageAndThermalGovernor() {
        assertEquals("de", I18n.detectLanguage("Stelle einen Timer für 5 Minuten Tee"))
        assertEquals("en", I18n.detectLanguage("Set a timer for 5 minutes tea"))

        val m1 = HybridDispatcher.match("Stelle einen Timer für 5 Minuten Tee", "de")
        assertEquals("set_timer", m1?.toolName)
        assertEquals(300, m1?.args?.get("duration_seconds"))
        assertEquals("Tee", m1?.args?.get("label"))

        val m2 = HybridDispatcher.match("Rechne 12 * 5 + 4", "de")
        assertEquals("calculate", m2?.toolName)

        // Multi-step must go to SLM loop
        assertNull(HybridDispatcher.match("Suche meine Tee-Notiz und stelle den passenden Timer", "de"))

        val prof = DeviceProfiles.XIAOMI_14T_PRO
        val crit = DeviceProfiles.evaluateThermalAndBattery(prof, DeviceTelemetry(batteryPercent = 50, temperatureC = 44.0, isCharging = false), 768, 4096)
        assertEquals("critical", crit.level)
        assertTrue(crit.pauseBackgroundJobs)
        val low = DeviceProfiles.evaluateThermalAndBattery(prof, DeviceTelemetry(batteryPercent = 12, temperatureC = 32.0, isCharging = false), 768, 4096)
        assertEquals("low_battery", low.level)
        assertTrue(low.pauseBackgroundJobs)
    }

    @Test
    fun testHuggingFaceUrlAllowlist() {
        assertTrue(HuggingFaceUrlValidator.isAllowed("https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_0.gguf"))
        assertTrue(HuggingFaceUrlValidator.isAllowed("https://cdn-lfs-us-1.hf.co/repos/abc/model.gguf"))
        assertTrue(HuggingFaceUrlValidator.isAllowed("https://cas-bridge.xethub.hf.co/xet-bridge-us/123"))

        assertFalse(HuggingFaceUrlValidator.isAllowed("http://huggingface.co/unsloth/Qwen3.5-4B-GGUF"))
        assertFalse(HuggingFaceUrlValidator.isAllowed("https://evil.example.com/model.gguf"))
        assertFalse(HuggingFaceUrlValidator.isAllowed("https://huggingface.co.evil.com/model.gguf"))
        assertFalse(HuggingFaceUrlValidator.isAllowed("https://user:pass@huggingface.co/model.gguf"))
        assertFalse(HuggingFaceUrlValidator.isAllowed("file:///etc/passwd"))
    }

    @Test
    fun testHuggingFaceHubParsingAndRamFit() {
        val searchJson = """
            [
              {"id":"unsloth/Qwen3.5-4B-GGUF","downloads":125000,"likes":900,"gated":false,"tags":["gguf","qwen"]},
              {"id":"meta-llama/Secret-GGUF","downloads":500,"likes":10,"gated":"manual","tags":["gguf"]}
            ]
        """.trimIndent()
        val repos = HuggingFaceHub.parseSearchResponse(searchJson)
        assertEquals(2, repos.size)
        assertEquals("unsloth/Qwen3.5-4B-GGUF", repos[0].repoId)
        assertFalse(repos[0].gated)
        assertTrue(repos[1].gated)

        val filesJson = """
            {
              "siblings": [
                {"rfilename": "README.md", "size": 1200},
                {"rfilename": "mmproj-F16.gguf", "lfs": {"size": 600000000}},
                {"rfilename": "Qwen3.5-4B-Q8_0.gguf", "lfs": {"size": 4500000000}},
                {"rfilename": "Qwen3.5-4B-Q4_0.gguf", "lfs": {"size": 2700000000}},
                {"rfilename": "Qwen3.5-4B-F16-00002-of-00003.gguf", "lfs": {"size": 4000000000}}
              ]
            }
        """.trimIndent()
        val files = HuggingFaceHub.parseRepoFilesResponse("unsloth/Qwen3.5-4B-GGUF", filesJson, deviceRamGb = 12)
        assertEquals(2, files.size)
        // Q4_0 optimal (2.5 GB) sorted before Q8_0 good (4.2 GB)
        assertEquals("Q4_0", files[0].quant)
        assertEquals(RamFitLevel.OPTIMAL, files[0].ramFit)
        assertEquals("Q8_0", files[1].quant)
        assertEquals(RamFitLevel.GOOD, files[1].ramFit)
    }

    @Test
    fun testXiaomi14TProNativeEngineDefaults() {
        val defaults = AgentSettings()
        assertEquals(EngineMode.EMBEDDED_NATIVE, defaults.engineMode)
        assertEquals(4, defaults.decodeThreads)
        assertEquals(6, defaults.prefillThreads)
        assertTrue(defaults.flashAttention)
        assertTrue(defaults.kvCacheQ8)
        assertEquals(4096, defaults.nCtx)
    }

    @Test
    fun testOpenRouterSupportAndHfPresets() {
        val openAi = de.androaiagent.app.core.network.OpenAiCompatClient.Companion

        // URL normalization + firewall compatibility
        assertEquals("https://openrouter.ai/api/v1", openAi.normalizeBaseUrl("https://openrouter.ai"))
        assertEquals("https://openrouter.ai/api/v1", openAi.normalizeBaseUrl("https://openrouter.ai/api"))
        assertEquals("https://openrouter.ai/api/v1", openAi.normalizeBaseUrl("https://openrouter.ai/api/v1/"))
        assertTrue(openAi.isOpenRouterHost("https://openrouter.ai/api/v1/chat/completions"))
        assertFalse(openAi.isOpenRouterHost("http://127.0.0.1:8080/v1/chat/completions"))
        assertTrue(NetworkFirewall.validate("https://openrouter.ai/api/v1", NetworkMode.HTTPS_STRICT, hasApiKey = true).allowed)
        assertFalse(NetworkFirewall.validate("https://openrouter.ai/api/v1", NetworkMode.HTTPS_STRICT, hasApiKey = false).allowed)

        // OpenRouter payload: no chat_template_kwargs, explicit reasoning toggle, max_tokens cap 4096
        val orPayload = openAi.buildChatPayload(
            url = "https://openrouter.ai/api/v1/chat/completions",
            modelId = "nvidia/nemotron-3.5-super-vl",
            messages = listOf("user" to "hi"),
            maxTokens = 4096,
            temperature = 0.1,
            stop = emptyList(),
            responseFormat = null,
            enableThinking = false,
            stream = true
        )
        assertFalse(orPayload.has("chat_template_kwargs"))
        assertTrue(orPayload.has("reasoning"))
        assertFalse(orPayload.getJSONObject("reasoning").getBoolean("enabled"))
        assertEquals(4096, orPayload.getInt("max_tokens"))

        val orThink = openAi.buildChatPayload(
            url = "https://openrouter.ai/api/v1/chat/completions",
            modelId = "nvidia/nemotron-3.5-super-vl:free",
            messages = listOf("user" to "plan"),
            maxTokens = 8192,
            temperature = 0.1,
            stop = emptyList(),
            responseFormat = null,
            enableThinking = true,
            stream = true
        )
        assertTrue(orThink.getJSONObject("reasoning").getBoolean("enabled"))
        assertEquals(8192, orThink.getInt("max_tokens"))

        // Localhost payload: keeps chat_template_kwargs, omits reasoning, clamps max_tokens at 2048
        val localPayload = openAi.buildChatPayload(
            url = "http://127.0.0.1:8080/v1/chat/completions",
            modelId = "local",
            messages = listOf("user" to "hi"),
            maxTokens = 4096,
            temperature = 0.1,
            stop = emptyList(),
            responseFormat = null,
            enableThinking = false,
            stream = true
        )
        assertTrue(localPayload.has("chat_template_kwargs"))
        assertFalse(localPayload.has("reasoning"))
        assertEquals(2048, localPayload.getInt("max_tokens"))

        // SSE parsing: OpenRouter delta.reasoning + delta.content: null must never emit literal "null"
        val sse = sequenceOf(
            """data: {"id":"1","model":"nvidia/nemotron-3.5-super-vl","choices":[{"delta":{"reasoning":"think ","content":null}}]}""",
            """data: {"id":"1","choices":[{"delta":{"reasoning":"more","content":"{\"action\":\"final_answer\"}"}}]}""",
            """data: {"id":"1","choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"completion_tokens":12}}""",
            "data: [DONE]"
        )
        val streamed = mutableListOf<String>()
        val parsed = openAi.parseSseLines(sse) { streamed.add(it) }
        assertEquals("{\"action\":\"final_answer\"}", parsed.content)
        assertEquals("think more", parsed.reasoning)
        assertEquals("nvidia/nemotron-3.5-super-vl", parsed.model)
        assertEquals(12, parsed.usageTokens)
        assertFalse(streamed.any { it.contains("null") })

        // Verify bogus HF repos were replaced by real public repos
        val repos = DeviceProfiles.XIAOMI_14T_PRO_MODELS.map { it.hfRepo }.toSet()
        assertFalse(repos.contains("nvidia/Dory-2.0-4B-GGUF"))
        assertFalse(repos.contains("Qwen/Qwen4-35B-A3B-GGUF"))
        assertTrue(repos.contains("netprojects/Nemotron-Labs-Dory2.0-4B-GGUF"))
        assertTrue(repos.contains("maternion/Nemotron-Labs-Dory2.0-4B-GGUF"))
        assertTrue(repos.contains("maternion/MiniCPM5-15B-A2.5B-GGUF"))
        assertTrue(repos.contains("unsloth/Qwen4-35B-A3B-GGUF"))
        val qwen4 = DeviceProfiles.XIAOMI_14T_PRO_MODELS.first { it.id == "qwen4-35b-a3b" }
        assertEquals(1, qwen4.extraHfFilenames.size)
    }

    @Test
    fun testDynamicTurnsAndContextUsage() {
        val openAi = de.androaiagent.app.core.network.OpenAiCompatClient.Companion

        // SSE captures both prompt_tokens and completion_tokens
        val sse = sequenceOf(
            """data: {"id":"2","model":"deepseek/deepseek-v3.2","choices":[{"delta":{"content":"ok"}}]}""",
            """data: {"id":"2","choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":1420,"completion_tokens":38}}""",
            "data: [DONE]"
        )
        val parsed = openAi.parseSseLines(sse)
        assertEquals(1420, parsed.promptTokens)
        assertEquals(38, parsed.usageTokens)

        // ContextUsageSnapshot percentage clamping
        val snapLow = ContextUsageSnapshot(usedTokens = 4096, maxTokens = 32768)
        assertEquals(12, snapLow.percent)
        val snapOver = ContextUsageSnapshot(usedTokens = 50000, maxTokens = 32768)
        assertEquals(100, snapOver.percent)
        val snapZero = ContextUsageSnapshot(usedTokens = 100, maxTokens = 0)
        assertEquals(0, snapZero.percent)

        // Dynamic turn extension & context budget scaling
        var settings = AgentSettings(engineMode = EngineMode.EXTERNAL_OPENAI_API, nCtx = 4096, maxSteps = 10)
        val savedTasks = mutableMapOf<String, SavedTaskState>()
        val snapshots = mutableListOf<ContextUsageSnapshot>()
        val hooks = object : AgentPersistenceHooks {
            override fun getIdempotency(executionId: String): ToolResult? = null
            override fun putIdempotency(executionId: String, toolName: String, result: ToolResult) {}
            override fun logAudit(
                sessionId: String, userPrompt: String, model: String, toolName: String,
                argsJson: String, policyDecision: String, approved: Boolean, resultSummary: String, undoId: String?
            ) {}
            override fun createTask(goal: String, lang: String, maxSteps: Int): SavedTaskState {
                val t = SavedTaskState("t1", goal, lang, "running", 0, maxSteps, "{}", "", "", 0L)
                savedTasks["t1"] = t
                return t
            }
            override fun saveTask(taskId: String, status: String, step: Int, stateJson: String, lastReply: String, error: String) {
                val prev = savedTasks[taskId] ?: return
                savedTasks[taskId] = prev.copy(status = status, step = step, stateJson = stateJson, lastReply = lastReply, error = error)
            }
            override fun updateTaskMaxSteps(taskId: String, maxSteps: Int) {
                val prev = savedTasks[taskId] ?: return
                savedTasks[taskId] = prev.copy(maxSteps = maxSteps)
            }
            override fun getTask(taskId: String): SavedTaskState? = savedTasks[taskId]
            override fun getLatestPausedTask(): SavedTaskState? = savedTasks.values.firstOrNull { it.status == "paused" }
        }
        val fakeClient = object : de.androaiagent.app.core.network.LlmClient {
            var callCount = 0
            override suspend fun listModels(): List<String> = listOf("deepseek/deepseek-v3.2")
            override suspend fun chatCompletion(
                messages: List<Pair<String, String>>,
                model: String?,
                maxTokens: Int,
                temperature: Double,
                stop: List<String>,
                responseFormat: org.json.JSONObject?,
                enableThinking: Boolean,
                stream: Boolean,
                onToken: ((String) -> Unit)?,
                onRetry: ((String, Int, Int) -> Unit)?
            ): de.androaiagent.app.core.network.CompletionResult {
                callCount++
                return if (callCount < 14) {
                    de.androaiagent.app.core.network.CompletionResult(
                        content = """{"action":"unknown_step_$callCount"}""",
                        finishReason = "stop",
                        model = "deepseek/deepseek-v3.2",
                        promptTokens = 500 + callCount * 100,
                        completionTokens = 20
                    )
                } else {
                    de.androaiagent.app.core.network.CompletionResult(
                        content = """{"action":"final_answer","message":"Done at 14"}""",
                        finishReason = "stop",
                        model = "deepseek/deepseek-v3.2",
                        promptTokens = 1900,
                        completionTokens = 12
                    )
                }
            }
        }
        val engine = AgentEngine(
            registry = ToolRegistry(),
            policy = PolicyEngine(offlineOnly = false, hitlMode = HitlMode.AUTO),
            settingsProvider = { settings },
            llmClientProvider = { fakeClient },
            telemetryProvider = { DeviceTelemetry(batteryPercent = 80, temperatureC = 32.0) },
            hooks = hooks,
            contextUsageCallback = { snapshots.add(it) }
        )

        // Effective context budget: Cloud >= 256K (up to 1M), Local <= 8K
        assertEquals(262_144, engine.effectiveContextBudget(settings))
        assertEquals(1_048_576, engine.effectiveContextBudget(settings.copy(nCtx = 1_048_576)))
        assertEquals(8192, engine.effectiveContextBudget(settings.copy(engineMode = EngineMode.EMBEDDED_NATIVE, nCtx = 32768)))

        // extendActiveTurns & setLiveMaxSteps clamping
        assertEquals(35, engine.extendActiveTurns(25))
        assertEquals(500, engine.extendActiveTurns(500))
        assertEquals(12, engine.setLiveMaxSteps(12))

        // Run pauses at 10 turns, resumeTask(extraSteps = 15) continues and finishes at turn 14
        settings = settings.copy(maxSteps = 10)
        kotlinx.coroutines.runBlocking {
            val first = engine.runTurn("DeepSeek multi-step test")
            assertTrue(first.paused)
            assertEquals(10, first.steps)
            assertTrue(snapshots.any { it.isExactFromApi && it.maxTokens == 262_144 })

            val resumed = engine.resumeTask(first.taskId, extraSteps = 15)
            assertFalse(resumed.paused)
            assertEquals(14, resumed.steps)
            assertEquals("Done at 14", resumed.reply)
            assertEquals(25, savedTasks["t1"]?.maxSteps)
        }
    }

    @Test
    fun testSchemaProtocolPreservesToolParamsNamedMessageTextName() {
        val paramMap = mapOf(
            "android_notify" to setOf("title", "message"),
            "android_speak" to setOf("text"),
            "android_clipboard_write" to setOf("text"),
            "prepare_sms" to setOf("phone", "text"),
            "create_cron" to setOf("name", "schedule", "action_type"),
            "create_habit" to setOf("name", "frequency"),
            "media_control" to setOf("command")
        )
        val valid = paramMap.keys

        val notify = SchemaProtocol.parseModelAction(
            """{"action":"android_notify","title":"Test","message":"Hallo Welt"}""",
            valid, paramMap
        )
        assertEquals("android_notify", notify.action)
        assertEquals("Test", notify.args["title"])
        assertEquals("Hallo Welt", notify.args["message"])

        val speak = SchemaProtocol.parseModelAction(
            """{"action":"android_speak","text":"Guten Abend"}""",
            valid, paramMap
        )
        assertEquals("Guten Abend", speak.args["text"])

        val sms = SchemaProtocol.parseModelAction(
            """{"action":"prepare_sms","phone":"+49123","text":"Bin gleich da"}""",
            valid, paramMap
        )
        assertEquals("+49123", sms.args["phone"])
        assertEquals("Bin gleich da", sms.args["text"])

        val cron = SchemaProtocol.parseModelAction(
            """{"action":"create_cron","name":"Morning","schedule":"@morning","action_type":"briefing"}""",
            valid, paramMap
        )
        assertEquals("Morning", cron.args["name"])

        val habit = SchemaProtocol.parseModelAction(
            """{"action":"create_habit","name":"Wasser","frequency":"daily"}""",
            valid, paramMap
        )
        assertEquals("Wasser", habit.args["name"])

        // media_control schema must keep action="media_control" discriminator separate from command enum
        val mediaSpec = ToolSpec(
            name = "media_control",
            category = "device",
            permission = PermissionLevel.CONFIRM_REQUIRED,
            descriptionDe = "",
            descriptionEn = "",
            params = listOf(ToolParam("command", "string", required = true, enumValues = listOf("play_pause", "play", "pause", "next", "previous"))),
            keywordsDe = emptyList(),
            keywordsEn = emptyList(),
            handler = { _, _ -> ToolResult(true, "ok") }
        )
        val rf = SchemaProtocol.buildActionResponseFormat(listOf(mediaSpec))
        val variant = rf.getJSONObject("json_schema").getJSONObject("schema").getJSONArray("oneOf").getJSONObject(1)
        val props = variant.getJSONObject("properties")
        assertEquals("media_control", props.getJSONObject("action").getString("const"))
        assertTrue(props.has("command"))

        // final_answer still keeps message in .message, not args
        val fa = SchemaProtocol.parseModelAction(
            """{"action":"final_answer","message":"Alles erledigt"}""",
            valid, paramMap
        )
        assertEquals("final_answer", fa.action)
        assertEquals("Alles erledigt", fa.message)
        assertTrue(fa.args.isEmpty())
    }

    @Test
    fun testLoopBreakerAllowsRetryAfterValidationErrorAndReadAfterWrite() {
        var failFirstNotify = true
        var notifyCalls = 0
        var listCalls = 0
        val registry = ToolRegistry()
        registry.register(
            ToolSpec(
                name = "android_notify",
                category = "android",
                permission = PermissionLevel.CONFIRM_REQUIRED,
                descriptionDe = "", descriptionEn = "",
                params = listOf(ToolParam("title", "string", required = true), ToolParam("message", "string", required = true)),
                keywordsDe = emptyList(), keywordsEn = emptyList(),
                handler = { args, _ ->
                    notifyCalls++
                    if (failFirstNotify) {
                        failFirstNotify = false
                        ToolResult(false, "transient error")
                    } else {
                        ToolResult(true, "sent:${args["message"]}")
                    }
                }
            )
        )
        registry.register(
            ToolSpec(
                name = "list_notes",
                category = "notes",
                permission = PermissionLevel.READ_ONLY,
                descriptionDe = "", descriptionEn = "",
                params = emptyList(),
                keywordsDe = emptyList(), keywordsEn = emptyList(),
                handler = { _, _ ->
                    listCalls++
                    ToolResult(true, "count=$listCalls")
                }
            )
        )

        val steps = mutableListOf(
            """{"action":"android_notify","title":"T","message":"Hi"}""", // 1: fails transiently
            """{"action":"android_notify","title":"T","message":"Hi"}""", // 2: retry MUST be allowed -> succeeds!
            """{"action":"list_notes"}""",                                // 3: read #1 succeeds
            """{"action":"android_notify","title":"T","message":"Hi2"}""",// 4: write succeeds -> clears read-only seen sigs
            """{"action":"list_notes"}""",                                // 5: read #2 MUST be allowed!
            """{"action":"final_answer","message":"OK"}"""
        )
        val hooks = object : AgentPersistenceHooks {
            override fun getIdempotency(executionId: String): ToolResult? = null
            override fun putIdempotency(executionId: String, toolName: String, result: ToolResult) {}
            override fun logAudit(
                sessionId: String, userPrompt: String, model: String, toolName: String,
                argsJson: String, policyDecision: String, approved: Boolean, resultSummary: String, undoId: String?
            ) {}
            override fun createTask(goal: String, lang: String, maxSteps: Int): SavedTaskState =
                SavedTaskState("t2", goal, lang, "running", 0, maxSteps, "{}", "", "", 0L)
            override fun saveTask(taskId: String, status: String, step: Int, stateJson: String, lastReply: String, error: String) {}
            override fun getTask(taskId: String): SavedTaskState? = null
            override fun getLatestPausedTask(): SavedTaskState? = null
        }
        val fakeClient = object : de.androaiagent.app.core.network.LlmClient {
            var idx = 0
            override suspend fun listModels(): List<String> = listOf("mock")
            override suspend fun chatCompletion(
                messages: List<Pair<String, String>>, model: String?, maxTokens: Int, temperature: Double,
                stop: List<String>, responseFormat: org.json.JSONObject?, enableThinking: Boolean, stream: Boolean,
                onToken: ((String) -> Unit)?, onRetry: ((String, Int, Int) -> Unit)?
            ): de.androaiagent.app.core.network.CompletionResult {
                val out = steps.getOrElse(idx++) { """{"action":"final_answer","message":"done"}""" }
                return de.androaiagent.app.core.network.CompletionResult(out, finishReason = "stop", model = "mock")
            }
        }
        val engine = AgentEngine(
            registry = registry,
            policy = PolicyEngine(offlineOnly = false, hitlMode = HitlMode.AUTO),
            settingsProvider = { AgentSettings(engineMode = EngineMode.EXTERNAL_OPENAI_API, maxSteps = 10, progressiveMcpEnabled = false, hitlMode = HitlMode.AUTO) },
            llmClientProvider = { fakeClient },
            telemetryProvider = { DeviceTelemetry(batteryPercent = 80, temperatureC = 32.0) },
            hooks = hooks
        )
        kotlinx.coroutines.runBlocking {
            val res = engine.runTurn("teste notify und list_notes")
            assertEquals("OK", res.reply)
            assertEquals("Retry after transient failure must execute twice + 1 new write", 3, notifyCalls)
            assertEquals("READ_ONLY tool must run again after a write succeeded", 2, listCalls)
        }
    }

    @Test
    fun testSchemaProtocolGermanQuotesAndRawFinalAnswerUnwrap() {
        // 1. Exact Screenshot-1 pattern: valid JSON containing German typographic quotes „...“
        val germanJson = """{"action":"final_answer","message":"1. android_notify – ok\n\nHinweise:\n- Erster Aufruf schlug mit \u201emissing required field 'message'\u201c fehl.\n- Nächster Schritt: „Test“ starten."}"""
        val parsedGerman = SchemaProtocol.parseModelAction(germanJson, listOf("android_notify"))
        assertEquals("final_answer", parsedGerman.action)
        assertFalse("Valid JSON with German quotes must parse raw without repair", parsedGerman.repaired)
        assertTrue(parsedGerman.message.contains("„Test“"))
        assertTrue(parsedGerman.message.contains("„missing required field 'message'“"))

        // 2. Broken smart-quote delimiter JSON still repairs cleanly
        val brokenSmart = "<tool_call>{\"action\":\u201cset_timer\u201d,\"duration_seconds\":300,}</tool_call>"
        val parsedSmart = SchemaProtocol.parseModelAction(brokenSmart, listOf("set_timer"), mapOf("set_timer" to setOf("duration_seconds")))
        assertEquals("set_timer", parsedSmart.action)
        assertEquals(300, parsedSmart.args["duration_seconds"])
        assertTrue(parsedSmart.repaired)

        // 3. Raw unescaped newline inside JSON string repairs cleanly
        val rawNewline = "{\"action\":\"final_answer\",\"message\":\"Zeile 1\nZeile 2\"}"
        val parsedNl = SchemaProtocol.parseModelAction(rawNewline, emptyList())
        assertEquals("final_answer", parsedNl.action)
        assertEquals("Zeile 1\nZeile 2", parsedNl.message)
        assertTrue(parsedNl.repaired)

        // 4. Truncated final_answer JSON unwraps cleanly (never leaks raw JSON)
        val truncated = "{\"action\":\"final_answer\",\"message\":\"Alle 7 Tools getestet:\\n1. status ok"
        val parsedTrunc = SchemaProtocol.parseModelAction(truncated, emptyList())
        assertEquals("final_answer", parsedTrunc.action)
        assertFalse(parsedTrunc.message.trimStart().startsWith("{\"action\""))
        assertTrue(parsedTrunc.message.contains("Alle 7 Tools getestet:"))
        assertTrue(parsedTrunc.message.contains("1. status ok"))

        // 5. Prose before JSON and two concatenated JSON objects extract cleanly
        val proseAndTwo = "Ich rufe das Tool auf.\n{\"action\":\"android_notify\",\"title\":\"A\",\"message\":\"B\"}\n{\"action\":\"final_answer\",\"message\":\"Fertig\"}"
        val parsedFirst = SchemaProtocol.parseModelAction(proseAndTwo, listOf("android_notify"), mapOf("android_notify" to setOf("title", "message")))
        assertEquals("android_notify", parsedFirst.action)
        assertEquals("A", parsedFirst.args["title"])
        assertEquals("B", parsedFirst.args["message"])

        // 6. unwrapRawFinalAnswerIfPresent & formatStreamingPreview helpers
        val leaked = """{"action":"final_answer","message":"Hallo \u201eWelt\u201c\nFertig!"}"""
        assertEquals("Hallo „Welt“\nFertig!", SchemaProtocol.unwrapRawFinalAnswerIfPresent(leaked))
        assertEquals("Normaler Text", SchemaProtocol.unwrapRawFinalAnswerIfPresent("Normaler Text"))
        assertEquals("Antwort wird formuliert…", SchemaProtocol.formatStreamingPreview("{\"action\":\"final_"))
        assertEquals("Hallo Welt", SchemaProtocol.formatStreamingPreview("{\"action\":\"final_answer\",\"message\":\"Hallo Welt"))
        assertEquals("Aktion: android_native_timer…", SchemaProtocol.formatStreamingPreview("{\"action\":\"android_native_timer\",\"duration_seconds\":60"))
    }

    @Test
    fun testApprovalTierSystemAllLevelsAndTaint() {
        fun makeTool(name: String, cat: String, perm: PermissionLevel, tier: ActionTier?, sensitive: Boolean = false) = ToolSpec(
            name = name,
            category = cat,
            permission = perm,
            descriptionDe = "",
            descriptionEn = "",
            params = emptyList(),
            keywordsDe = emptyList(),
            keywordsEn = emptyList(),
            handler = { _, _ -> ToolResult(true, "ok") },
            sensitive = sensitive,
            actionTier = tier
        )

        val readTool = makeTool("list_notes", "notes", PermissionLevel.READ_ONLY, ActionTier.READ_ONLY)
        val localTool = makeTool("set_timer", "timer", PermissionLevel.CONFIRM_REQUIRED, ActionTier.LOCAL_DATA)
        val deviceTool = makeTool("android_native_timer", "android", PermissionLevel.CONFIRM_REQUIRED, ActionTier.DEVICE_SYSTEM)
        val sensitiveTool = makeTool("delete_cron_job", "cron", PermissionLevel.CONFIRM_REQUIRED, ActionTier.SENSITIVE_EXTERNAL, sensitive = true)

        val policy = PolicyEngine(offlineOnly = false, approvalTier = ApprovalTier.STRICT)
        // STRICT (0): only READ_ONLY auto
        assertFalse(policy.evaluate(readTool, readTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(localTool, localTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(deviceTool, deviceTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(sensitiveTool, sensitiveTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)

        // PRODUCTIVITY (1): READ_ONLY + LOCAL_DATA auto; DEVICE + SENSITIVE confirm
        policy.approvalTier = ApprovalTier.PRODUCTIVITY
        assertFalse(policy.evaluate(localTool, localTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(deviceTool, deviceTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(sensitiveTool, sensitiveTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(localTool, localTool.name, emptyMap(), tainted = true, "de").requiresConfirmation)

        // DEVICE (2): READ_ONLY + LOCAL_DATA + DEVICE_SYSTEM auto; SENSITIVE confirm
        policy.approvalTier = ApprovalTier.DEVICE
        assertFalse(policy.evaluate(localTool, localTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertFalse(policy.evaluate(deviceTool, deviceTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(sensitiveTool, sensitiveTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        assertTrue(policy.evaluate(deviceTool, deviceTool.name, emptyMap(), tainted = true, "de").requiresConfirmation)

        // FULL (3): all clean tools auto; tainted still forces confirmation!
        policy.approvalTier = ApprovalTier.FULL
        assertFalse(policy.evaluate(sensitiveTool, sensitiveTool.name, emptyMap(), tainted = false, "de").requiresConfirmation)
        val fullTainted = policy.evaluate(sensitiveTool, sensitiveTool.name, emptyMap(), tainted = true, "de")
        assertTrue(fullTainted.requiresConfirmation && fullTainted.taintedOverride)

        // UNRESTRICTED (4): all tools auto even when tainted
        policy.approvalTier = ApprovalTier.UNRESTRICTED
        val freeTainted = policy.evaluate(sensitiveTool, sensitiveTool.name, emptyMap(), tainted = true, "de")
        assertTrue(freeTainted.allowed && !freeTainted.requiresConfirmation)
        assertEquals("ALLOW_UNRESTRICTED_TAINTED", freeTainted.decisionCode)

        // SessionMountState.open honors allowTaintedHighRisk
        val reg = ToolRegistry().apply { register(deviceTool) }
        val catalog = McpCatalog(reg)
        val mountBlocked = SessionMountState()
        assertFalse(mountBlocked.open("android", catalog, tainted = true, emptySet(), emptySet(), "de", allowTaintedHighRisk = false).ok)
        val mountAllowed = SessionMountState()
        assertTrue(mountAllowed.open("android", catalog, tainted = true, emptySet(), emptySet(), "de", allowTaintedHighRisk = true).ok)

        // Backward compatibility: AgentSettings(hitlMode = AUTO) resolves to FULL
        assertEquals(ApprovalTier.FULL, AgentSettings(hitlMode = HitlMode.AUTO).resolvedApprovalTier())
        assertEquals(ApprovalTier.STRICT, AgentSettings(hitlMode = HitlMode.CONFIRM).resolvedApprovalTier())
    }
}
