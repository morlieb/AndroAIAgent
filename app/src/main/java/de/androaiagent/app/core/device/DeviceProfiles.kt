package de.androaiagent.app.core.device

data class ModelRecommendation(
    val id: String,
    val displayName: String,
    val quant: String,
    val sizeGb: Double,
    val minRamGb: Double,
    val expectedTpsNote: String,
    val recommendedCtx: Int,
    val hfRepo: String,
    val hfFilename: String,
    val roleDe: String,
    val roleEn: String,
    val extraHfFilenames: List<String> = emptyList()
)

data class DeviceProfile(
    val id: String,
    val name: String,
    val soc: String,
    val ramGb: Int,
    val nCtx: Int,
    val maxTokens: Int,
    val maxSteps: Int,
    val maxToolOutputChars: Int,
    val maxActiveTools: Int,
    val temperature: Double,
    val enableThinking: Boolean,
    val preferredBackend: String,
    val thermalWarnC: Double,
    val thermalCriticalC: Double,
    val batteryLowPct: Int,
    val cooldownWarnMs: Long,
    val cooldownCriticalMs: Long
)

data class DeviceTelemetry(
    val batteryPercent: Int = -1,
    val temperatureC: Double = Double.NaN,
    val isCharging: Boolean = false,
    val thermalStatus: Int = 0, // PowerManager.THERMAL_STATUS_*
    val totalRamMb: Long = 0L,
    val availRamMb: Long = 0L,
    val ignoringBatteryOpt: Boolean = false,
    val canExactAlarms: Boolean = false,
    val hasCalendarRead: Boolean = false,
    val hasCalendarWrite: Boolean = false,
    val hasNotifications: Boolean = false,
    val deviceModel: String = "Android"
)

data class ThermalAdvice(
    val level: String, // "normal" | "warm" | "critical" | "low_battery"
    val cooldownMs: Long,
    val effectiveMaxTokens: Int,
    val effectiveNCtx: Int,
    val pauseBackgroundJobs: Boolean,
    val reason: String
)

object DeviceProfiles {
    val XIAOMI_14T_PRO = DeviceProfile(
        id = "xiaomi_14t_pro",
        name = "Xiaomi 14T Pro (12 GB LPDDR5X)",
        soc = "MediaTek Dimensity 9300+ (1×X4 3.4 + 3×X4 2.85 + 4×A720 2.0 GHz)",
        ramGb = 12,
        nCtx = 4096,
        maxTokens = 768,
        maxSteps = 10,
        maxToolOutputChars = 1400,
        maxActiveTools = 6,
        temperature = 0.1,
        enableThinking = false,
        preferredBackend = "cpu",
        thermalWarnC = 40.0,
        thermalCriticalC = 43.5,
        batteryLowPct = 20,
        cooldownWarnMs = 1500L,
        cooldownCriticalMs = 5000L
    )

    val XIAOMI_14T_PRO_MODELS = listOf(
        ModelRecommendation(
            id = "dory-2.0-4b-q4",
            displayName = "NVIDIA Dory 2.0 4B",
            quant = "Q4_K_M",
            sizeGb = 2.65,
            minRamGb = 4.2,
            expectedTpsNote = "Live k=1..4 Loops · CPU+GPU Hybrid",
            recommendedCtx = 4096,
            hfRepo = "netprojects/Nemotron-Labs-Dory2.0-4B-GGUF",
            hfFilename = "Nemotron-Labs-Dory2.0-4B-Q4_K_M.gguf",
            roleDe = "Looped Hybrid GDP mit live umschaltbaren Recurrence-Loops (k=1..4) & Self-Speculative Decoding",
            roleEn = "Looped Hybrid GDP with live k=1..4 recurrence loop switching & self-speculative decoding"
        ),
        ModelRecommendation(
            id = "dory-2.0-4b-q6",
            displayName = "NVIDIA Dory 2.0 4B (HQ)",
            quant = "Q6_K_XL",
            sizeGb = 3.55,
            minRamGb = 5.2,
            expectedTpsNote = "HQ 6-Bit Dynamic · Live k=1..4 Loops",
            recommendedCtx = 4096,
            hfRepo = "maternion/Nemotron-Labs-Dory2.0-4B-GGUF",
            hfFilename = "NVIDIA-Nemotron-Labs-Dory2.0-4B-Q6_K_XL.gguf",
            roleDe = "Maximale Dory-2.0-Präzision (maternion Q6_K_XL) für komplexe Agenten-Pläne & JSON-Schemas",
            roleEn = "Maximum Dory 2.0 accuracy (maternion Q6_K_XL) for complex multi-step plans & strict JSON schemas"
        ),
        ModelRecommendation(
            id = "minicpm5-15b-iq2m",
            displayName = "MiniCPM5 15B-A2.5B (Compact)",
            quant = "IQ2_M",
            sizeGb = 5.95,
            minRamGb = 6.0,
            expectedTpsNote = "Flash-Streaming MoE (~2.5B aktiv · 3.17 bpw)",
            recommendedCtx = 4096,
            hfRepo = "maternion/MiniCPM5-15B-A2.5B-GGUF",
            hfFilename = "MiniCPM5-15B-A2.5B-IQ2_M-3.17bpw.gguf",
            roleDe = "Kompaktes 15B-MoE (maternion IQ2_M) — schnell & speichersparend auf 12 GB Smartphones",
            roleEn = "Compact 15B MoE (maternion IQ2_M) — fast & memory-friendly on 12 GB phones"
        ),
        ModelRecommendation(
            id = "minicpm5-15b-a2.5b",
            displayName = "MiniCPM5 15B-A2.5B (MoE)",
            quant = "Q4_K_M",
            sizeGb = 8.49,
            minRamGb = 6.5,
            expectedTpsNote = "Flash-Streaming MoE (~2.5B aktiv · Offiziell)",
            recommendedCtx = 4096,
            hfRepo = "openbmb/MiniCPM5-15B-A2.5B-GGUF",
            hfFilename = "MiniCPM5-15B-A2.5B-Q4_K_M.gguf",
            roleDe = "Offizielles OpenBMB 15B-MoE mit nur 2,5B aktiven Parametern via Direct Flash-Streaming",
            roleEn = "Official OpenBMB 15B MoE with 2.5B active params via direct flash streaming"
        ),
        ModelRecommendation(
            id = "qwen4-35b-a3b",
            displayName = "Qwen 4 35B-A3B (MoE)",
            quant = "UD-IQ2_XXS",
            sizeGb = 11.9,
            minRamGb = 6.8,
            expectedTpsNote = "2-Shard Split · Flash-MoE + DFlash2",
            recommendedCtx = 4096,
            hfRepo = "unsloth/Qwen4-35B-A3B-GGUF",
            hfFilename = "UD-IQ2_XXS/Qwen4-35B-A3B-UD-IQ2_XXS-00001-of-00002.gguf",
            roleDe = "Starkes 35B-Flagship-MoE (2 Split-Shards) mit Expert-Streaming & optionalem DFlash2-Drafter",
            roleEn = "Powerful 35B flagship MoE (2 split shards) with expert streaming & optional DFlash2 drafter",
            extraHfFilenames = listOf("UD-IQ2_XXS/Qwen4-35B-A3B-UD-IQ2_XXS-00002-of-00002.gguf")
        ),
        ModelRecommendation(
            id = "nanbeige-4.3-3b-q4",
            displayName = "Nanbeige 4.3 3B",
            quant = "Q4_K_M",
            sizeGb = 2.79,
            minRamGb = 4.2,
            expectedTpsNote = "ca. 10–15 tok/s (Looped 3B · CPU)",
            recommendedCtx = 4096,
            hfRepo = "Nanbeige/Nanbeige4.3-3B-GGUF",
            hfFilename = "Nanbeige4.3-3B-Q4_K_M.gguf",
            roleDe = "Neu #1 Agenten-Modell: schlägt ≤4B & viele 9B–15B bei Tool-Use & Office",
            roleEn = "New #1 agentic model: beats ≤4B & many 9B–15B on tool use & office tasks"
        ),
        ModelRecommendation(
            id = "nanbeige-4.3-3b-q6",
            displayName = "Nanbeige 4.3 3B (HQ)",
            quant = "Q6_K",
            sizeGb = 3.72,
            minRamGb = 5.2,
            expectedTpsNote = "ca. 8–12 tok/s (Offizielle HQ-Empfehlung)",
            recommendedCtx = 4096,
            hfRepo = "Nanbeige/Nanbeige4.3-3B-GGUF",
            hfFilename = "Nanbeige4.3-3B-Q6_K.gguf",
            roleDe = "Offiziell empfohlene 6-Bit-Quantisierung für komplexe Langlauf-Aufgaben",
            roleEn = "Officially recommended 6-bit quant for complex long-horizon tasks"
        ),
        ModelRecommendation(
            id = "qwen3.5-4b",
            displayName = "Qwen3.5 4B",
            quant = "Q4_0",
            sizeGb = 2.58,
            minRamGb = 4.3,
            expectedTpsNote = "ca. 7–11 tok/s (CPU)",
            recommendedCtx = 4096,
            hfRepo = "unsloth/Qwen3.5-4B-GGUF",
            hfFilename = "Qwen3.5-4B-Q4_0.gguf",
            roleDe = "Top DE/EN Allrounder für mehrstufiges Tool-Calling & Dokument-Abgleich",
            roleEn = "Top DE/EN all-rounder for multi-step tool calling & reconciliation"
        ),
        ModelRecommendation(
            id = "gemma-4-e2b",
            displayName = "Gemma 4 E2B",
            quant = "Q4_0",
            sizeGb = 3.04,
            minRamGb = 3.1,
            expectedTpsNote = "ca. 9+ tok/s (Flagship ref: 9.0)",
            recommendedCtx = 4096,
            hfRepo = "unsloth/gemma-4-E2B-it-GGUF",
            hfFilename = "gemma-4-E2B-it-Q4_0.gguf",
            roleDe = "Schnelles Alltags-Modell für Briefings & Tool-Calling",
            roleEn = "Fast daily driver for briefings & tool calling"
        ),
        ModelRecommendation(
            id = "granite-4.2-3b",
            displayName = "Granite 4.2 3B",
            quant = "Q4_0",
            sizeGb = 2.13,
            minRamGb = 3.2,
            expectedTpsNote = "ca. 9–13 tok/s (CPU)",
            recommendedCtx = 4096,
            hfRepo = "ibm-granite/granite-4.2-3b-GGUF",
            hfFilename = "granite-4.2-3b-Q4_0.gguf",
            roleDe = "Sehr stark bei JSON-Schema, Todos & Kalendern",
            roleEn = "Very reliable JSON schema, todos & calendar tasks"
        ),
        ModelRecommendation(
            id = "lfm2.5-8b-a1b",
            displayName = "LFM2.5 8B-A1B (MoE)",
            quant = "Q4_0",
            sizeGb = 4.84,
            minRamGb = 6.3,
            expectedTpsNote = "ca. 12–20 tok/s (~1B aktiv)",
            recommendedCtx = 4096,
            hfRepo = "LiquidAI/LFM2.5-8B-A1B-GGUF",
            hfFilename = "LFM2.5-8B-A1B-Q4_0.gguf",
            roleDe = "Hohe Tokenrate trotz 8B-Kapazität (wenige Hintergrund-Apps)",
            roleEn = "High token rate with 8B capacity (close heavy background apps)"
        ),
        ModelRecommendation(
            id = "gemma-3-4b",
            displayName = "Gemma 3 4B",
            quant = "Q4_0",
            sizeGb = 2.37,
            minRamGb = 4.5,
            expectedTpsNote = "ca. 7–10 tok/s (Flagship ref: 7.3)",
            recommendedCtx = 4096,
            hfRepo = "unsloth/gemma-3-4b-it-GGUF",
            hfFilename = "gemma-3-4b-it-Q4_0.gguf",
            roleDe = "Solider Allrounder mit sehr gutem Deutsch & Englisch",
            roleEn = "Solid all-rounder with strong German & English"
        ),
        ModelRecommendation(
            id = "gemma-4-e4b",
            displayName = "Gemma 4 E4B",
            quant = "Q4_0",
            sizeGb = 4.84,
            minRamGb = 5.8,
            expectedTpsNote = "ca. 6.5+ tok/s (Flagship ref: 6.5)",
            recommendedCtx = 4096,
            hfRepo = "unsloth/gemma-4-E4B-it-GGUF",
            hfFilename = "gemma-4-E4B-it-Q4_0.gguf",
            roleDe = "Maximale Reasoning-Qualität für komplexe Dokument-Abgleiche",
            roleEn = "Maximum reasoning quality for complex document checks"
        ),
        ModelRecommendation(
            id = "gemma-3-1b",
            displayName = "Gemma 3 1B",
            quant = "Q4_K_M",
            sizeGb = 0.81,
            minRamGb = 2.0,
            expectedTpsNote = "ca. 23+ tok/s (Flagship ref: 23.3)",
            recommendedCtx = 2048,
            hfRepo = "ggml-org/gemma-3-1b-it-GGUF",
            hfFilename = "gemma-3-1b-it-Q4_K_M.gguf",
            roleDe = "Ultra-schnell & kühl für Hintergrund-Cronjobs & Timer",
            roleEn = "Ultra-fast & cool for background cron jobs & timers"
        )
    )

    fun evaluateThermalAndBattery(
        profile: DeviceProfile,
        telemetry: DeviceTelemetry,
        requestedMaxTokens: Int,
        requestedNCtx: Int
    ): ThermalAdvice {
        val temp = telemetry.temperatureC
        val hasTemp = !temp.isNaN() && temp > 0.0
        val thermalStatus = telemetry.thermalStatus

        // Android PowerManager.THERMAL_STATUS_SEVERE (3) or CRITICAL (4) or higher
        if (thermalStatus >= 3 || (hasTemp && temp >= profile.thermalCriticalC)) {
            val reason = if (hasTemp) "temp ${String.format("%.1f", temp)}°C" else "thermalStatus=$thermalStatus"
            return ThermalAdvice(
                level = "critical",
                cooldownMs = profile.cooldownCriticalMs,
                effectiveMaxTokens = minOf(requestedMaxTokens, 384),
                effectiveNCtx = minOf(requestedNCtx, 2048),
                pauseBackgroundJobs = !telemetry.isCharging,
                reason = reason
            )
        }

        if (telemetry.batteryPercent in 1..profile.batteryLowPct && !telemetry.isCharging) {
            return ThermalAdvice(
                level = "low_battery",
                cooldownMs = profile.cooldownWarnMs,
                effectiveMaxTokens = minOf(requestedMaxTokens, 384),
                effectiveNCtx = minOf(requestedNCtx, 2048),
                pauseBackgroundJobs = true,
                reason = "battery ${telemetry.batteryPercent}% <= ${profile.batteryLowPct}%"
            )
        }

        if (thermalStatus >= 2 || (hasTemp && temp >= profile.thermalWarnC)) {
            val reason = if (hasTemp) "temp ${String.format("%.1f", temp)}°C" else "thermalStatus=$thermalStatus"
            return ThermalAdvice(
                level = "warm",
                cooldownMs = profile.cooldownWarnMs,
                effectiveMaxTokens = minOf(requestedMaxTokens, 512),
                effectiveNCtx = requestedNCtx,
                pauseBackgroundJobs = false,
                reason = reason
            )
        }

        return ThermalAdvice(
            level = "normal",
            cooldownMs = 0L,
            effectiveMaxTokens = requestedMaxTokens,
            effectiveNCtx = requestedNCtx,
            pauseBackgroundJobs = false,
            reason = "optimal"
        )
    }
}
