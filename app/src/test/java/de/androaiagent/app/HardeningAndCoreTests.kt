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
}
