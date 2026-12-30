package de.androaiagent.app.core.mcp

import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.ToolResult
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.NetworkFirewall
import de.androaiagent.app.core.security.NetworkMode
import de.androaiagent.app.core.security.PermissionLevel
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Hardened minimal Streamable-HTTP MCP client (JSON-RPC 2.0) with strict firewall checks,
 * response size caps, automatic Read/Write bucketing, and mandatory UNTRUSTED_DATA tainting.
 */
object McpClient {
    private const val MAX_RESPONSE_BYTES = 1_048_576
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 12_000

    fun validateEndpoint(url: String, networkMode: NetworkMode, hasToken: Boolean = false): Pair<Boolean, String> {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return false to "URL leer"
        val check = NetworkFirewall.validate(trimmed, networkMode, hasToken)
        if (!check.allowed) {
            return false to check.reason
        }
        return true to "OK"
    }

    private fun jsonRpcCall(
        endpointUrl: String,
        token: String,
        method: String,
        params: JSONObject = JSONObject(),
        networkMode: NetworkMode,
        id: Int = 1
    ): JSONObject {
        val (ok, reason) = validateEndpoint(endpointUrl, networkMode, token.isNotBlank())
        if (!ok) throw IllegalStateException("MCP Firewall: $reason")

        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
            .toString()

        val conn = (URL(endpointUrl.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            instanceFollowRedirects = false // Prevent SSRF redirect bypass
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json, text/event-stream")
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { r ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    var total = 0
                    while (true) {
                        val n = r.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_RESPONSE_BYTES) break
                        sb.append(buf, 0, n)
                    }
                    sb.toString()
                }
            }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("MCP HTTP $code: ${text.take(200)}")
            }
            // Support SSE-wrapped Streamable HTTP responses ("data: {...}")
            val jsonLine = if (text.trimStart().startsWith("event:") || text.contains("\ndata:")) {
                text.lines().lastOrNull { it.startsWith("data:") }?.removePrefix("data:")?.trim().orEmpty()
            } else text.trim()
            val parsed = JSONObject(jsonLine.ifBlank { "{}" })
            parsed.optJSONObject("error")?.let { err ->
                throw IllegalStateException("MCP RPC ${err.optInt("code")}: ${err.optString("message")}")
            }
            return parsed
        } finally {
            conn.disconnect()
        }
    }

    fun listTools(
        config: McpServerConfig,
        token: String,
        networkMode: NetworkMode
    ): List<McpDiscoveredTool> {
        runCatching {
            jsonRpcCall(
                config.endpointUrl,
                token,
                "initialize",
                JSONObject()
                    .put("protocolVersion", "2025-03-26")
                    .put("capabilities", JSONObject())
                    .put("clientInfo", JSONObject().put("name", "androaiagent").put("version", "2.1.0")),
                networkMode
            )
        }
        val resp = jsonRpcCall(config.endpointUrl, token, "tools/list", JSONObject(), networkMode, id = 2)
        val arr = resp.optJSONObject("result")?.optJSONArray("tools") ?: JSONArray()
        val out = mutableListOf<McpDiscoveredTool>()
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val name = t.optString("name").trim()
            if (name.isBlank()) continue
            val desc = t.optString("description", "").take(180)
            val schema = t.optJSONObject("inputSchema")
            val props = schema?.optJSONObject("properties")
            val reqSet = mutableSetOf<String>()
            schema?.optJSONArray("required")?.let { r ->
                for (j in 0 until r.length()) reqSet.add(r.optString(j))
            }
            val params = mutableListOf<ToolParam>()
            props?.keys()?.forEach { k ->
                val pObj = props.optJSONObject(k)
                val rawType = pObj?.optString("type", "string") ?: "string"
                val normType = when (rawType) {
                    "integer", "number" -> "integer"
                    "boolean" -> "boolean"
                    else -> "string"
                }
                val enums = mutableListOf<String>()
                pObj?.optJSONArray("enum")?.let { ea ->
                    for (j in 0 until ea.length()) enums.add(ea.optString(j))
                }
                params.add(
                    ToolParam(
                        name = k,
                        type = normType,
                        required = k in reqSet,
                        maxLength = 400,
                        enumValues = enums.take(12)
                    )
                )
            }
            out.add(
                McpDiscoveredTool(
                    name = name,
                    description = desc,
                    params = params.take(8),
                    isWriteLike = McpToolSplitter.isWriteLike(name, desc)
                )
            )
        }
        return out
    }

    fun callTool(
        config: McpServerConfig,
        token: String,
        toolName: String,
        args: Map<String, Any>,
        networkMode: NetworkMode
    ): ToolResult {
        return try {
            val argsObj = JSONObject()
            args.forEach { (k, v) -> argsObj.put(k, v) }
            val resp = jsonRpcCall(
                config.endpointUrl,
                token,
                "tools/call",
                JSONObject().put("name", toolName).put("arguments", argsObj),
                networkMode,
                id = 3
            )
            val result = resp.optJSONObject("result")
            val isErr = result?.optBoolean("isError", false) ?: false
            val contentArr = result?.optJSONArray("content")
            val text = if (contentArr != null && contentArr.length() > 0) {
                buildString {
                    for (i in 0 until contentArr.length()) {
                        val c = contentArr.optJSONObject(i)
                        val t = c?.optString("text", "").orEmpty()
                        if (t.isNotBlank()) appendLine(t)
                    }
                }.trim()
            } else {
                result?.toString().orEmpty()
            }.take(1400)
            ToolResult(
                ok = !isErr,
                summary = text.ifBlank { if (isErr) "MCP error" else "OK" },
                tainted = true // All external MCP outputs are strictly UNTRUSTED_DATA
            )
        } catch (e: Exception) {
            ToolResult(false, "MCP '${config.name}' failed: ${e.message}", tainted = true)
        }
    }

    fun registerExternalTools(
        registry: ToolRegistry,
        config: McpServerConfig,
        tools: List<McpDiscoveredTool>,
        tokenProvider: () -> String,
        networkModeProvider: () -> NetworkMode
    ): Int {
        val filtered = if (config.readOnlyOnly) tools.filter { !it.isWriteLike } else tools
        val buckets = McpToolSplitter.bucketize(config.name.ifBlank { config.id }, filtered, maxPerBucket = 6)
        var registered = 0
        for ((catId, bucketTools) in buckets) {
            for (t in bucketTools) {
                val safeName = "mcp_${config.id.take(6)}_${t.name}".replace(Regex("[^a-zA-Z0-9_]"), "_").take(42)
                registry.register(
                    ToolSpec(
                        name = safeName,
                        category = catId,
                        permission = if (t.isWriteLike) PermissionLevel.CONFIRM_REQUIRED else PermissionLevel.READ_ONLY,
                        descriptionDe = "[MCP:${config.name}] ${t.description.ifBlank { t.name }}",
                        descriptionEn = "[MCP:${config.name}] ${t.description.ifBlank { t.name }}",
                        params = t.params,
                        keywordsDe = listOf("mcp", config.name.lowercase(), t.name.lowercase()),
                        keywordsEn = listOf("mcp", config.name.lowercase(), t.name.lowercase()),
                        requiresNetwork = true,
                        sensitive = t.isWriteLike,
                        actionTier = if (t.isWriteLike) ActionTier.SENSITIVE_EXTERNAL else ActionTier.READ_ONLY,
                        handler = { args, _ ->
                            callTool(config, tokenProvider(), t.name, args, networkModeProvider())
                        }
                    )
                )
                registered++
            }
        }
        return registered
    }
}
