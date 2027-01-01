package de.androaiagent.app.core.config

import android.content.Context
import de.androaiagent.app.core.device.DeviceProfiles
import de.androaiagent.app.core.security.ApprovalTier
import de.androaiagent.app.core.security.CryptoVault
import de.androaiagent.app.core.security.HitlMode
import de.androaiagent.app.core.security.NetworkMode

enum class EngineMode {
    EMBEDDED_NATIVE,      // Default v3.0: Built-in Apex Infer v16 (ARMv8.0+ runtime dotprod/i8mm + optional Vulkan 1.3 DP4A)
    EXTERNAL_OPENAI_API,  // Optional: Connect to external local/LAN OpenAI-compatible server
    DEMO_MOCK             // Offline deterministic demo without downloading a GGUF
}

data class AgentSettings(
    val engineMode: EngineMode = EngineMode.EMBEDDED_NATIVE,
    val activeModelPath: String = "",
    val decodeThreads: Int = 4,   // Auto-tuned per SoC (e.g. 4× Cortex-X4 on Dimensity 9300+)
    val prefillThreads: Int = 6,  // Multi-cluster prefill
    val flashAttention: Boolean = true,
    val kvCacheQ8: Boolean = true,
    // v3.0 Apex Infer native engine controls
    val backendMode: String = "hybrid", // hybrid | cpu | vulkan
    val kvType: String = "q8_0",        // q8_0 | q4_0
    val doryLoops: Int = 0,             // 0 = GGUF default, 1..4 = override
    val baseUrl: String = "http://127.0.0.1:8080/v1",
    val networkMode: NetworkMode = NetworkMode.LOCALHOST_ONLY,
    val lang: String = "auto", // auto | de | en
    val hitlMode: HitlMode = HitlMode.CONFIRM,
    val approvalTier: ApprovalTier? = null,
    val modelOverride: String = "",
    val nCtx: Int = DeviceProfiles.XIAOMI_14T_PRO.nCtx,
    val maxTokens: Int = DeviceProfiles.XIAOMI_14T_PRO.maxTokens,
    val maxSteps: Int = DeviceProfiles.XIAOMI_14T_PRO.maxSteps,
    val maxActiveTools: Int = DeviceProfiles.XIAOMI_14T_PRO.maxActiveTools,
    val enableThinking: Boolean = false,
    val fastPathEnabled: Boolean = true,
    val streamEnabled: Boolean = true,
    val offlineOnly: Boolean = true,
    val mockMode: Boolean = false,
    val biometricAppLock: Boolean = false,
    val biometricSensitiveHitl: Boolean = false,
    val privacyFlagSecure: Boolean = false,
    val thermalPacingEnabled: Boolean = true,
    val syncAndroidCalendar: Boolean = true,
    val hasApiKey: Boolean = false,
    val hasHfToken: Boolean = false,
    // v2.1 Progressive MCP & Stage-1 Android Adapters
    val progressiveMcpEnabled: Boolean = true,
    val multiToolEnabled: Boolean = true,
    val pinnedCategories: Set<String> = emptySet(),
    val disabledCategories: Set<String> = emptySet(),
    val safFolderUri: String = "",
    val safFolderName: String = "",
    val notifMaskSensitive: Boolean = true,
    val deviceControlAllowed: Boolean = true,
    // v2.4 Isolated seq_id=1 MCP-Decider & Ephemeral Menu Pruning
    val mcpSubagentEnabled: Boolean = true,
    val ephemeralMcpPruning: Boolean = true,
    // v3.1 Hermes-style multi-chat sessions
    val activeSessionId: String = "default",
    // v3.4 Calendar, Media Safety & Voice Pipeline
    val defaultCalendarId: Long = -1L,
    val allowMediaDelete: Boolean = false,
    val voiceAutoSpeak: Boolean = true,
    val voiceHandsFreeLoop: Boolean = false,
    val voicePreferOffline: Boolean = true,
    val voiceSpeechRate: Float = 1.05f,
    // v3.5 Spotify OAuth PKCE & Connect
    val spotifyClientId: String = "",
    val hasSpotifyAuth: Boolean = false,
    // Nextcloud WebDAV upload (app password stored encrypted via CryptoVault)
    val nextcloudUrl: String = "",
    val nextcloudUser: String = "",
    val nextcloudBasePath: String = "AndroAIAgent",
    val hasNextcloudAuth: Boolean = false
) {
    fun resolvedApprovalTier(): ApprovalTier = approvalTier ?: ApprovalTier.fromHitlMode(hitlMode)
}

/**
 * Versioned, upgrade-safe settings persistence.
 *
 * All plain setup lives in SharedPreferences (`androaiagent_agent_settings`),
 * all secrets (API key, HF token, Spotify tokens, Nextcloud app password,
 * MCP tokens) are AES-256-GCM encrypted via CryptoVault (AndroidKeyStore)
 * and stored in the same prefs. SharedPreferences + AndroidKeyStore survive
 * app upgrades with the same signing identity — migrations only ever ADD
 * defaults, they never delete or re-encrypt secrets.
 */
object SettingsSchema {
    const val CURRENT_VERSION = 2
    const val KEY_SCHEMA_VERSION = "settings_schema_version"

    /** Keys that are encrypted secrets — migrations must never touch these. */
    val ENCRYPTED_KEYS = setOf(
        "apiKeyEncrypted", "hfTokenEncrypted", "spotifyTokensEncrypted",
        "nextcloudAppPasswordEncrypted", "spotifyPkceVerifier", "spotifyPkceState"
    )

    /** Keys to initialise with defaults during a migration (never encrypted keys). */
    fun migrationKeysToInitialize(storedVersion: Int, presentKeys: Set<String>): List<String> {
        val out = mutableListOf<String>()
        if (storedVersion < CURRENT_VERSION) {
            if (KEY_SCHEMA_VERSION !in presentKeys) out += KEY_SCHEMA_VERSION
            if ("nextcloudBasePath" !in presentKeys) out += "nextcloudBasePath"
        }
        return out.filter { it !in ENCRYPTED_KEYS }
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("androaiagent_agent_settings", Context.MODE_PRIVATE)

    /** Idempotent, upgrade-safe: stamps the schema version and adds missing defaults only. */
    fun migrateIfNeeded() {
        val stored = prefs.getInt(SettingsSchema.KEY_SCHEMA_VERSION, 0)
        if (stored >= SettingsSchema.CURRENT_VERSION) return
        val present = prefs.all.keys
        val editor = prefs.edit()
        for (key in SettingsSchema.migrationKeysToInitialize(stored, present)) {
            when (key) {
                SettingsSchema.KEY_SCHEMA_VERSION -> editor.putInt(key, SettingsSchema.CURRENT_VERSION)
                "nextcloudBasePath" -> editor.putString(key, "AndroAIAgent")
            }
        }
        // Stamp version even when nothing else was missing — never touch secrets.
        editor.putInt(SettingsSchema.KEY_SCHEMA_VERSION, SettingsSchema.CURRENT_VERSION)
        editor.commit()
    }

    fun load(): AgentSettings {
        migrateIfNeeded()
        val engineName = prefs.getString("engineMode", null)
        val legacyMock = prefs.getBoolean("mockMode", false)
        val resolvedEngine = when {
            engineName != null -> runCatching { EngineMode.valueOf(engineName) }.getOrDefault(EngineMode.EMBEDDED_NATIVE)
            legacyMock -> EngineMode.DEMO_MOCK
            else -> EngineMode.EMBEDDED_NATIVE
        }
        val netName = prefs.getString("networkMode", NetworkMode.LOCALHOST_ONLY.name) ?: NetworkMode.LOCALHOST_ONLY.name
        val hitlName = prefs.getString("hitlMode", HitlMode.CONFIRM.name) ?: HitlMode.CONFIRM.name
        val resolvedHitl = runCatching { HitlMode.valueOf(hitlName) }.getOrDefault(HitlMode.CONFIRM)
        val tierName = prefs.getString("approvalTier", null)
        val resolvedTier = if (!tierName.isNullOrBlank()) {
            runCatching { ApprovalTier.valueOf(tierName) }.getOrDefault(ApprovalTier.fromHitlMode(resolvedHitl))
        } else {
            ApprovalTier.fromHitlMode(resolvedHitl)
        }
        val syncedHitl = if (resolvedTier == ApprovalTier.STRICT) HitlMode.CONFIRM else HitlMode.AUTO
        val encKey = prefs.getString("apiKeyEncrypted", "") ?: ""
        val encHf = prefs.getString("hfTokenEncrypted", "") ?: ""
        val storedKvQ8 = prefs.getBoolean("kvCacheQ8", false)
        val storedKvType = prefs.getString("kvType", if (storedKvQ8) "q8_0" else "q4_0") ?: "q4_0"
        return AgentSettings(
            engineMode = resolvedEngine,
            activeModelPath = prefs.getString("activeModelPath", "") ?: "",
            decodeThreads = prefs.getInt("decodeThreads", 4).coerceIn(1, 8),
            prefillThreads = prefs.getInt("prefillThreads", 6).coerceIn(1, 8),
            flashAttention = prefs.getBoolean("flashAttention", true),
            kvCacheQ8 = storedKvType == "q8_0",
            backendMode = prefs.getString("backendMode", "hybrid") ?: "hybrid",
            kvType = if (storedKvType == "q8_0") "q8_0" else "q4_0",
            doryLoops = prefs.getInt("doryLoops", 0).coerceIn(0, 4),
            baseUrl = prefs.getString("baseUrl", "http://127.0.0.1:8080/v1") ?: "http://127.0.0.1:8080/v1",
            networkMode = runCatching { NetworkMode.valueOf(netName) }.getOrDefault(NetworkMode.LOCALHOST_ONLY),
            lang = prefs.getString("lang", "auto") ?: "auto",
            hitlMode = syncedHitl,
            approvalTier = resolvedTier,
            modelOverride = prefs.getString("modelOverride", "") ?: "",
            nCtx = prefs.getInt("nCtx", DeviceProfiles.XIAOMI_14T_PRO.nCtx).coerceIn(1024, 131072),
            maxTokens = prefs.getInt("maxTokens", DeviceProfiles.XIAOMI_14T_PRO.maxTokens).coerceIn(64, 2048),
            maxSteps = prefs.getInt("maxSteps", DeviceProfiles.XIAOMI_14T_PRO.maxSteps).coerceIn(1, 500),
            maxActiveTools = prefs.getInt("maxActiveTools", DeviceProfiles.XIAOMI_14T_PRO.maxActiveTools).coerceIn(2, 12),
            enableThinking = prefs.getBoolean("enableThinking", false),
            fastPathEnabled = prefs.getBoolean("fastPathEnabled", true),
            streamEnabled = prefs.getBoolean("streamEnabled", true),
            offlineOnly = prefs.getBoolean("offlineOnly", true),
            mockMode = resolvedEngine == EngineMode.DEMO_MOCK,
            biometricAppLock = prefs.getBoolean("biometricAppLock", false),
            biometricSensitiveHitl = prefs.getBoolean("biometricSensitiveHitl", false),
            privacyFlagSecure = prefs.getBoolean("privacyFlagSecure", false),
            thermalPacingEnabled = prefs.getBoolean("thermalPacingEnabled", true),
            syncAndroidCalendar = prefs.getBoolean("syncAndroidCalendar", true),
            hasApiKey = encKey.isNotBlank(),
            hasHfToken = encHf.isNotBlank(),
            progressiveMcpEnabled = prefs.getBoolean("progressiveMcpEnabled", true),
            multiToolEnabled = prefs.getBoolean("multiToolEnabled", true),
            pinnedCategories = prefs.getStringSet("pinnedCategories", emptySet())?.toSet() ?: emptySet(),
            disabledCategories = prefs.getStringSet("disabledCategories", emptySet())?.toSet() ?: emptySet(),
            safFolderUri = prefs.getString("safFolderUri", "") ?: "",
            safFolderName = prefs.getString("safFolderName", "") ?: "",
            notifMaskSensitive = prefs.getBoolean("notifMaskSensitive", true),
            deviceControlAllowed = prefs.getBoolean("deviceControlAllowed", true),
            mcpSubagentEnabled = prefs.getBoolean("mcpSubagentEnabled", true),
            ephemeralMcpPruning = prefs.getBoolean("ephemeralMcpPruning", true),
            activeSessionId = prefs.getString("activeSessionId", "default")?.ifBlank { "default" } ?: "default",
            defaultCalendarId = prefs.getLong("defaultCalendarId", -1L),
            allowMediaDelete = prefs.getBoolean("allowMediaDelete", false),
            voiceAutoSpeak = prefs.getBoolean("voiceAutoSpeak", true),
            voiceHandsFreeLoop = prefs.getBoolean("voiceHandsFreeLoop", false),
            voicePreferOffline = prefs.getBoolean("voicePreferOffline", true),
            voiceSpeechRate = prefs.getFloat("voiceSpeechRate", 1.05f).coerceIn(0.75f, 1.50f),
            spotifyClientId = prefs.getString("spotifyClientId", "") ?: "",
            hasSpotifyAuth = (prefs.getString("spotifyTokensEncrypted", "") ?: "").isNotBlank(),
            nextcloudUrl = prefs.getString("nextcloudUrl", "") ?: "",
            nextcloudUser = prefs.getString("nextcloudUser", "") ?: "",
            nextcloudBasePath = prefs.getString("nextcloudBasePath", "AndroAIAgent")?.ifBlank { "AndroAIAgent" } ?: "AndroAIAgent",
            hasNextcloudAuth = (prefs.getString("nextcloudAppPasswordEncrypted", "") ?: "").isNotBlank()
        )
    }

    fun save(settings: AgentSettings) {
        val normKv = if (settings.kvType == "q8_0" || settings.kvCacheQ8) "q8_0" else "q4_0"
        val resolvedTier = settings.resolvedApprovalTier()
        val syncedHitl = if (resolvedTier == ApprovalTier.STRICT) HitlMode.CONFIRM else HitlMode.AUTO
        prefs.edit()
            .putString("engineMode", settings.engineMode.name)
            .putString("activeModelPath", settings.activeModelPath.trim())
            .putInt("decodeThreads", settings.decodeThreads.coerceIn(1, 8))
            .putInt("prefillThreads", settings.prefillThreads.coerceIn(1, 8))
            .putBoolean("flashAttention", settings.flashAttention)
            .putBoolean("kvCacheQ8", normKv == "q8_0")
            .putString("backendMode", settings.backendMode.lowercase())
            .putString("kvType", normKv)
            .putInt("doryLoops", settings.doryLoops.coerceIn(0, 4))
            .putString("baseUrl", settings.baseUrl.trim().trimEnd('/'))
            .putString("networkMode", settings.networkMode.name)
            .putString("lang", settings.lang)
            .putString("hitlMode", syncedHitl.name)
            .putString("approvalTier", resolvedTier.name)
            .putString("modelOverride", settings.modelOverride.trim())
            .putInt("nCtx", settings.nCtx.coerceIn(1024, 131072))
            .putInt("maxTokens", settings.maxTokens.coerceIn(64, 2048))
            .putInt("maxSteps", settings.maxSteps.coerceIn(1, 500))
            .putInt("maxActiveTools", settings.maxActiveTools.coerceIn(2, 12))
            .putBoolean("enableThinking", settings.enableThinking)
            .putBoolean("fastPathEnabled", settings.fastPathEnabled)
            .putBoolean("streamEnabled", settings.streamEnabled)
            .putBoolean("offlineOnly", settings.offlineOnly)
            .putBoolean("mockMode", settings.engineMode == EngineMode.DEMO_MOCK)
            .putBoolean("biometricAppLock", settings.biometricAppLock)
            .putBoolean("biometricSensitiveHitl", settings.biometricSensitiveHitl)
            .putBoolean("privacyFlagSecure", settings.privacyFlagSecure)
            .putBoolean("thermalPacingEnabled", settings.thermalPacingEnabled)
            .putBoolean("syncAndroidCalendar", settings.syncAndroidCalendar)
            .putBoolean("progressiveMcpEnabled", settings.progressiveMcpEnabled)
            .putBoolean("multiToolEnabled", settings.multiToolEnabled)
            .putStringSet("pinnedCategories", settings.pinnedCategories.take(3).toSet())
            .putStringSet("disabledCategories", settings.disabledCategories)
            .putString("safFolderUri", settings.safFolderUri.trim())
            .putString("safFolderName", settings.safFolderName.trim())
            .putBoolean("notifMaskSensitive", settings.notifMaskSensitive)
            .putBoolean("deviceControlAllowed", settings.deviceControlAllowed)
            .putBoolean("mcpSubagentEnabled", settings.mcpSubagentEnabled)
            .putBoolean("ephemeralMcpPruning", settings.ephemeralMcpPruning)
            .putString("activeSessionId", settings.activeSessionId.ifBlank { "default" })
            .putLong("defaultCalendarId", settings.defaultCalendarId)
            .putBoolean("allowMediaDelete", settings.allowMediaDelete)
            .putBoolean("voiceAutoSpeak", settings.voiceAutoSpeak)
            .putBoolean("voiceHandsFreeLoop", settings.voiceHandsFreeLoop)
            .putBoolean("voicePreferOffline", settings.voicePreferOffline)
            .putFloat("voiceSpeechRate", settings.voiceSpeechRate.coerceIn(0.75f, 1.50f))
            .putString("spotifyClientId", settings.spotifyClientId.trim())
            .putString("nextcloudUrl", settings.nextcloudUrl.trim().trimEnd('/'))
            .putString("nextcloudUser", settings.nextcloudUser.trim())
            .putString("nextcloudBasePath", settings.nextcloudBasePath.trim().trim('/').ifBlank { "AndroAIAgent" })
            .apply()
    }

    /**
     * Export all plain (non-secret) setup for backups. Encrypted secret blobs
     * are intentionally excluded — they stay bound to this device's keystore
     * and are never exported in plaintext.
     */
    fun exportSettingsJson(): String {
        val s = load()
        return org.json.JSONObject().apply {
            put("schemaVersion", SettingsSchema.CURRENT_VERSION)
            put("engineMode", s.engineMode.name)
            put("baseUrl", s.baseUrl)
            put("networkMode", s.networkMode.name)
            put("lang", s.lang)
            put("approvalTier", s.resolvedApprovalTier().name)
            put("modelOverride", s.modelOverride)
            put("offlineOnly", s.offlineOnly)
            put("decodeThreads", s.decodeThreads)
            put("prefillThreads", s.prefillThreads)
            put("nCtx", s.nCtx)
            put("maxTokens", s.maxTokens)
            put("maxSteps", s.maxSteps)
            put("maxActiveTools", s.maxActiveTools)
            put("progressiveMcpEnabled", s.progressiveMcpEnabled)
            put("multiToolEnabled", s.multiToolEnabled)
            put("pinnedCategories", org.json.JSONArray(s.pinnedCategories.toList()))
            put("disabledCategories", org.json.JSONArray(s.disabledCategories.toList()))
            put("safFolderUri", s.safFolderUri)
            put("safFolderName", s.safFolderName)
            put("deviceControlAllowed", s.deviceControlAllowed)
            put("allowMediaDelete", s.allowMediaDelete)
            put("biometricAppLock", s.biometricAppLock)
            put("privacyFlagSecure", s.privacyFlagSecure)
            put("spotifyClientId", s.spotifyClientId)
            put("nextcloudUrl", s.nextcloudUrl)
            put("nextcloudUser", s.nextcloudUser)
            put("nextcloudBasePath", s.nextcloudBasePath)
        }.toString()
    }

    /**
     * Restore plain setup from a backup. Only keys present in [json] are
     * overwritten; every encrypted secret blob is preserved untouched, so a
     * restore on the same device keeps API keys / tokens working.
     */
    fun importSettingsJson(json: String): AgentSettings {
        val obj = org.json.JSONObject(json)
        if (obj.length() == 0) return load()
        val editor = prefs.edit()
        fun str(key: String) { if (obj.has(key)) editor.putString(key, obj.optString(key, "")) }
        fun bool(key: String) { if (obj.has(key)) editor.putBoolean(key, obj.optBoolean(key, false)) }
        fun int(key: String) { if (obj.has(key)) editor.putInt(key, obj.optInt(key, 0)) }
        str("engineMode"); str("baseUrl"); str("networkMode"); str("lang")
        str("approvalTier"); str("modelOverride"); str("spotifyClientId")
        str("nextcloudUrl"); str("nextcloudUser"); str("nextcloudBasePath")
        str("safFolderUri"); str("safFolderName")
        bool("offlineOnly"); bool("progressiveMcpEnabled"); bool("multiToolEnabled"); bool("deviceControlAllowed")
        bool("allowMediaDelete"); bool("biometricAppLock"); bool("privacyFlagSecure")
        int("decodeThreads"); int("prefillThreads"); int("nCtx"); int("maxTokens")
        int("maxSteps"); int("maxActiveTools")
        if (obj.has("pinnedCategories")) {
            val arr = obj.optJSONArray("pinnedCategories")
            editor.putStringSet("pinnedCategories", (0 until (arr?.length() ?: 0)).map { arr!!.optString(it) }.toSet())
        }
        if (obj.has("disabledCategories")) {
            val arr = obj.optJSONArray("disabledCategories")
            editor.putStringSet("disabledCategories", (0 until (arr?.length() ?: 0)).map { arr!!.optString(it) }.toSet())
        }
        editor.putInt(SettingsSchema.KEY_SCHEMA_VERSION, SettingsSchema.CURRENT_VERSION)
        editor.commit()
        return load()
    }

    fun saveApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove("apiKeyEncrypted").apply()
        } else {
            val enc = CryptoVault.encryptSecret(cleaned)
            prefs.edit().putString("apiKeyEncrypted", enc).commit()
        }
    }

    fun loadApiKey(): String {
        val enc = prefs.getString("apiKeyEncrypted", "") ?: ""
        return CryptoVault.decryptSecret(enc)
    }

    fun saveNextcloudCredentials(serverUrl: String, username: String, appPassword: String) {
        val cleaned = appPassword.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove("nextcloudAppPasswordEncrypted").apply()
        } else {
            prefs.edit().putString("nextcloudAppPasswordEncrypted", CryptoVault.encryptSecret(cleaned)).commit()
        }
        prefs.edit()
            .putString("nextcloudUrl", serverUrl.trim().trimEnd('/'))
            .putString("nextcloudUser", username.trim())
            .apply()
    }

    fun loadNextcloudAppPassword(): String =
        CryptoVault.decryptSecret(prefs.getString("nextcloudAppPasswordEncrypted", "") ?: "")

    fun clearNextcloudCredentials() {
        prefs.edit()
            .remove("nextcloudAppPasswordEncrypted")
            .remove("nextcloudUrl")
            .remove("nextcloudUser")
            .apply()
    }

    fun saveHfToken(rawToken: String) {
        val cleaned = rawToken.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove("hfTokenEncrypted").apply()
        } else {
            val enc = CryptoVault.encryptSecret(cleaned)
            prefs.edit().putString("hfTokenEncrypted", enc).commit()
        }
    }

    fun loadHfToken(): String {
        val enc = prefs.getString("hfTokenEncrypted", "") ?: ""
        return CryptoVault.decryptSecret(enc)
    }

    fun saveSpotifyTokens(tokens: de.androaiagent.app.core.spotify.SpotifyTokens) {
        val json = org.json.JSONObject()
            .put("accessToken", tokens.accessToken)
            .put("refreshToken", tokens.refreshToken)
            .put("expiresAtMs", tokens.expiresAtMs)
            .put("scope", tokens.scope)
            .toString()
        prefs.edit().putString("spotifyTokensEncrypted", CryptoVault.encryptSecret(json)).commit()
    }

    fun loadSpotifyTokens(): de.androaiagent.app.core.spotify.SpotifyTokens {
        val enc = prefs.getString("spotifyTokensEncrypted", "") ?: ""
        val plain = CryptoVault.decryptSecret(enc)
        if (plain.isBlank()) return de.androaiagent.app.core.spotify.SpotifyTokens("", "", 0L, "")
        return runCatching {
            val o = org.json.JSONObject(plain)
            de.androaiagent.app.core.spotify.SpotifyTokens(
                accessToken = o.optString("accessToken", ""),
                refreshToken = o.optString("refreshToken", ""),
                expiresAtMs = o.optLong("expiresAtMs", 0L),
                scope = o.optString("scope", "")
            )
        }.getOrElse { de.androaiagent.app.core.spotify.SpotifyTokens("", "", 0L, "") }
    }

    fun clearSpotifyTokens() {
        prefs.edit().remove("spotifyTokensEncrypted").remove("spotifyPkceVerifier").remove("spotifyPkceState").apply()
    }

    fun saveSpotifyPkcePending(verifier: String, state: String) {
        prefs.edit().putString("spotifyPkceVerifier", verifier).putString("spotifyPkceState", state).apply()
    }

    fun consumeSpotifyPkcePending(): Pair<String, String> {
        val v = prefs.getString("spotifyPkceVerifier", "") ?: ""
        val s = prefs.getString("spotifyPkceState", "") ?: ""
        prefs.edit().remove("spotifyPkceVerifier").remove("spotifyPkceState").apply()
        return v to s
    }
}
