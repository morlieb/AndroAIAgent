package de.androaiagent.app.core.mcp

import android.content.Context
import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.security.CryptoVault
import org.json.JSONArray
import org.json.JSONObject

data class McpServerConfig(
    val id: String,
    val name: String,
    val endpointUrl: String,
    val enabled: Boolean = true,
    val readOnlyOnly: Boolean = false,
    val hasToken: Boolean = false,
    val lastToolCount: Int = 0,
    val lastStatus: String = "Nicht synchronisiert"
)

data class McpDiscoveredTool(
    val name: String,
    val description: String,
    val params: List<ToolParam>,
    val isWriteLike: Boolean
)

object McpToolSplitter {
    private val WRITE_VERBS = setOf(
        "create", "add", "set", "update", "edit", "write", "delete", "remove", "drop",
        "send", "post", "put", "patch", "toggle", "turn", "switch", "call", "trigger",
        "execute", "run", "start", "stop", "restart", "reset", "lock", "unlock", "arm"
    )

    fun isWriteLike(name: String, description: String): Boolean {
        val tokens = (name.lowercase() + " " + description.lowercase())
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
        return tokens.any { it in WRITE_VERBS }
    }

    /**
     * Splits external MCP tools into Read vs Write categories capped at maxPerBucket (default 6–8)
     * so no single external server can flood a small SLM context window when expanded.
     */
    fun bucketize(
        serverSlug: String,
        tools: List<McpDiscoveredTool>,
        maxPerBucket: Int = 6
    ): Map<String, List<McpDiscoveredTool>> {
        val cleanSlug = serverSlug.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(12).ifBlank { "srv" }
        val reads = tools.filter { !it.isWriteLike }
        val writes = tools.filter { it.isWriteLike }
        val out = linkedMapOf<String, List<McpDiscoveredTool>>()

        if (reads.isNotEmpty()) {
            val chunks = reads.chunked(maxPerBucket)
            chunks.forEachIndexed { idx, chunk ->
                val suffix = if (chunks.size == 1) "r" else "r${idx + 1}"
                out["mcp:${cleanSlug}_$suffix"] = chunk
            }
        }
        if (writes.isNotEmpty()) {
            val chunks = writes.chunked(maxPerBucket)
            chunks.forEachIndexed { idx, chunk ->
                val suffix = if (chunks.size == 1) "w" else "w${idx + 1}"
                out["mcp:${cleanSlug}_$suffix"] = chunk
            }
        }
        return out
    }
}

class McpServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("androaiagent_mcp_servers", Context.MODE_PRIVATE)

    fun loadAll(): List<McpServerConfig> {
        val raw = prefs.getString("servers_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val list = mutableListOf<McpServerConfig>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isBlank()) continue
            list.add(
                McpServerConfig(
                    id = id,
                    name = o.optString("name", id),
                    endpointUrl = o.optString("endpointUrl", ""),
                    enabled = o.optBoolean("enabled", true),
                    readOnlyOnly = o.optBoolean("readOnlyOnly", false),
                    hasToken = (prefs.getString("tok_$id", "") ?: "").isNotBlank(),
                    lastToolCount = o.optInt("lastToolCount", 0),
                    lastStatus = o.optString("lastStatus", "Bereit")
                )
            )
        }
        return list
    }

    fun saveAll(servers: List<McpServerConfig>) {
        val arr = JSONArray()
        for (s in servers) {
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("endpointUrl", s.endpointUrl.trim())
                    .put("enabled", s.enabled)
                    .put("readOnlyOnly", s.readOnlyOnly)
                    .put("lastToolCount", s.lastToolCount)
                    .put("lastStatus", s.lastStatus)
            )
        }
        prefs.edit().putString("servers_json", arr.toString()).apply()
    }

    fun saveToken(serverId: String, rawToken: String) {
        val cleaned = rawToken.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove("tok_$serverId").apply()
        } else {
            prefs.edit().putString("tok_$serverId", CryptoVault.encryptSecret(cleaned)).apply()
        }
    }

    fun loadToken(serverId: String): String {
        val enc = prefs.getString("tok_$serverId", "") ?: ""
        return if (enc.isBlank()) "" else CryptoVault.decryptSecret(enc)
    }

    fun deleteToken(serverId: String) {
        prefs.edit().remove("tok_$serverId").apply()
    }
}
