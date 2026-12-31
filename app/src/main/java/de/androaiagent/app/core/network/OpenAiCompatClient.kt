package de.androaiagent.app.core.network

import de.androaiagent.app.core.security.NetworkFirewall
import de.androaiagent.app.core.security.NetworkMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

open class LlmApiException(
    message: String,
    val statusCode: Int? = null,
    val errorCode: String? = null
) : RuntimeException(message)

class LlmBusyException(msg: String) : LlmApiException(msg, 503, "server_busy")
class LlmNoModelException(msg: String) : LlmApiException(msg, 503, "no_model")
class LlmUnsupportedException(msg: String) : LlmApiException(msg, 400, "unsupported_parameter")

data class CompletionResult(
    val content: String,
    val reasoningContent: String = "",
    val finishReason: String = "stop",
    val model: String = "",
    val tokensPerSec: Double = 0.0,
    val elapsedMs: Long = 0L,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0
)

interface LlmClient {
    suspend fun listModels(): List<String>
    suspend fun chatCompletion(
        messages: List<Pair<String, String>>,
        model: String? = null,
        maxTokens: Int = 768,
        temperature: Double = 0.1,
        stop: List<String> = emptyList(),
        responseFormat: JSONObject? = null,
        enableThinking: Boolean = false,
        stream: Boolean = true,
        onToken: ((String) -> Unit)? = null,
        onRetry: ((String, Int, Int) -> Unit)? = null
    ): CompletionResult
}

internal data class ParsedSseOutput(
    val content: String,
    val reasoning: String,
    val finishReason: String,
    val model: String,
    val usageTokens: Int,
    val chunks: Int,
    val promptTokens: Int = 0
)

/**
 * OpenAI-compatible HTTP/1.1 client with NetworkFirewall enforcement,
 * OpenRouter cloud compatibility (Nemotron 3.5 Super VL reasoning, headers,
 * no chat_template_kwargs on public cloud APIs), explicit Content-Length,
 * SSE streaming, and exponential backoff on 429/503/408.
 */
class OpenAiCompatClient(
    private val baseUrlProvider: () -> String,
    private val apiKeyProvider: () -> String,
    private val networkModeProvider: () -> NetworkMode,
    private val timeoutMs: Int = 60_000,
    private val maxRetries: Int = 3
) : LlmClient {
    private val serialMutex = Mutex()
    private val maxResponseBytes = 2 * 1024 * 1024
    private val maxModelsResponseBytes = 8 * 1024 * 1024
    @Volatile private var cachedModel: String? = null

    companion object {
        internal fun isOpenRouterHost(urlStr: String): Boolean {
            val host = runCatching { URI(urlStr.trim()).host?.lowercase()?.trim('[', ']') }.getOrNull() ?: return false
            return host == "openrouter.ai" || host.endsWith(".openrouter.ai")
        }

        internal fun isLocalOrPrivateHost(urlStr: String): Boolean {
            val host = runCatching { URI(urlStr.trim()).host?.lowercase()?.trim('[', ']') }.getOrNull() ?: return false
            val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host.startsWith("127.")
            return isLoopback || NetworkFirewall.isPrivateIpv4OrTailscale(host)
        }

        internal fun normalizeBaseUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return trimmed
            if (isOpenRouterHost(trimmed)) {
                val uri = runCatching { URI(trimmed) }.getOrNull()
                val path = uri?.path?.trimEnd('/').orEmpty()
                return when {
                    path.isEmpty() -> "$trimmed/api/v1"
                    path.endsWith("/api") -> "$trimmed/v1"
                    path.endsWith("/v1") -> trimmed
                    else -> "$trimmed/v1"
                }
            }
            return if (trimmed.endsWith("/v1")) trimmed else "$trimmed/v1"
        }

        internal fun buildChatPayload(
            url: String,
            modelId: String,
            messages: List<Pair<String, String>>,
            maxTokens: Int,
            temperature: Double,
            stop: List<String>,
            responseFormat: JSONObject?,
            enableThinking: Boolean,
            stream: Boolean
        ): JSONObject {
            val isLocal = isLocalOrPrivateHost(url)
            val isOpenRouter = isOpenRouterHost(url)

            val msgArray = JSONArray()
            for ((role, content) in messages) {
                val safeRole = if (role in setOf("system", "user", "assistant")) role else "user"
                msgArray.put(JSONObject().put("role", safeRole).put("content", content))
            }

            val payload = JSONObject()
                .put("model", modelId)
                .put("messages", msgArray)
                .put("temperature", temperature.coerceIn(0.0, 2.0))
                .put("stream", stream)

            if (isLocal) {
                val localMax = if (maxTokens > 0) maxTokens.coerceIn(1, 2048) else 768
                payload.put("max_tokens", localMax)
            } else if (maxTokens > 0) {
                payload.put("max_tokens", maxTokens)
            }

            if (isLocal) {
                // llama.cpp / vLLM local template extension — omit on public cloud APIs
                payload.put("chat_template_kwargs", JSONObject().put("enable_thinking", enableThinking))
            }
            if (isOpenRouter) {
                // OpenRouter unified reasoning control (e.g. Nemotron 3.5 Super VL defaults to on)
                payload.put("reasoning", JSONObject().put("enabled", enableThinking))
            }
            if (stream) {
                payload.put("stream_options", JSONObject().put("include_usage", true))
            }
            if (stop.isNotEmpty()) {
                payload.put("stop", JSONArray(stop))
            }
            if (responseFormat != null) {
                payload.put("response_format", responseFormat)
            }
            return payload
        }

        private fun safeOptText(obj: JSONObject?, key: String): String {
            if (obj == null || obj.isNull(key)) return ""
            val v = obj.optString(key, "")
            return if (v == "null") "" else v
        }

        internal fun parseSseLines(
            lines: Sequence<String>,
            maxBytes: Int = 2 * 1024 * 1024,
            onToken: ((String) -> Unit)? = null
        ): ParsedSseOutput {
            val contentBuf = StringBuilder()
            val reasonBuf = StringBuilder()
            var finish = "stop"
            var model = ""
            var usageTokens = 0
            var promptTokens = 0
            var chunks = 0

            for (line in lines) {
                if (contentBuf.length >= maxBytes) break
                val trimmed = line.trim()
                if (!trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val evt = try {
                    JSONObject(data)
                } catch (_: Exception) {
                    continue
                }
                safeOptText(evt, "model").takeIf { it.isNotBlank() }?.let { model = it }
                evt.optJSONObject("usage")?.let { u ->
                    u.optInt("completion_tokens", 0).let { if (it > 0) usageTokens = it }
                    u.optInt("prompt_tokens", 0).let { if (it > 0) promptTokens = it }
                }
                val choice = evt.optJSONArray("choices")?.optJSONObject(0) ?: continue
                safeOptText(choice, "finish_reason").takeIf { it.isNotBlank() }?.let { finish = it }
                val delta = choice.optJSONObject("delta") ?: continue

                val piece = safeOptText(delta, "content")
                if (piece.isNotEmpty()) {
                    contentBuf.append(piece)
                    chunks++
                    onToken?.invoke(piece)
                }
                val rpiece = safeOptText(delta, "reasoning_content").ifEmpty { safeOptText(delta, "reasoning") }
                if (rpiece.isNotEmpty()) {
                    reasonBuf.append(rpiece)
                    chunks++
                }
            }
            return ParsedSseOutput(contentBuf.toString(), reasonBuf.toString(), finish, model, usageTokens, chunks, promptTokens)
        }
    }

    private fun normalizedV1Base(): String {
        val raw = baseUrlProvider().trim().trimEnd('/')
        val normalized = normalizeBaseUrl(raw)
        val key = apiKeyProvider()
        val verdict = NetworkFirewall.validate(normalized, networkModeProvider(), key.isNotBlank())
        if (!verdict.allowed) {
            throw LlmApiException("Firewall blocked URL: ${verdict.reason}")
        }
        return normalized
    }

    private fun openConnection(urlStr: String, method: String, connectTimeoutMs: Int = 8_000): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false // SSRF defense
            connectTimeout = connectTimeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Connection", "close")
            if (isOpenRouterHost(urlStr)) {
                setRequestProperty("HTTP-Referer", "https://github.com/morlieb/AndroAIAgent")
                setRequestProperty("X-Title", "AndroAIAgent")
            }
            val key = apiKeyProvider()
            if (key.isNotBlank()) setRequestProperty("Authorization", "Bearer $key")
        }
        return conn
    }

    private fun parseError(status: Int, body: String): LlmApiException {
        var code: String? = null
        var msg = body.ifBlank { "HTTP $status" }
        try {
            val errObj = JSONObject(body).optJSONObject("error")
            if (errObj != null) {
                code = safeOptText(errObj, "code").ifBlank { safeOptText(errObj, "type") }.ifBlank { null }
                msg = safeOptText(errObj, "message").ifBlank { msg }
            }
        } catch (_: Exception) {
        }
        val schemaUnsupportedHints = listOf(
            "unsupported", "response_format", "json_schema", "oneof",
            "structured", "additionalproperties", "schema"
        )
        return when {
            status == 503 && code == "server_busy" -> LlmBusyException(msg)
            status == 503 && code == "no_model" -> LlmNoModelException(msg)
            (status == 400 || status == 422) &&
                (code == "unsupported_parameter" || schemaUnsupportedHints.any { msg.contains(it, ignoreCase = true) }) ->
                LlmUnsupportedException(msg)
            else -> LlmApiException(msg, status, code)
        }
    }

    override suspend fun listModels(): List<String> {
        val url = "${normalizedV1Base()}/models"
        val conn = openConnection(url, "GET", connectTimeoutMs = 6_000)
        try {
            conn.setRequestProperty("Accept", "application/json")
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(maxModelsResponseBytes) } ?: ""
            if (status >= 400) throw parseError(status, body)
            val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
            val models = mutableListOf<String>()
            for (i in 0 until data.length()) {
                val id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                if (id.isNotEmpty()) models.add(id)
            }
            if (models.isNotEmpty()) cachedModel = models.first()
            return models
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException("GET /v1/models failed: ${e.message}")
        } finally {
            conn.disconnect()
        }
    }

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
        val url = "${normalizedV1Base()}/chat/completions"
        val modelId = model?.takeIf { it.isNotBlank() } ?: cachedModel ?: runCatching { listModels().firstOrNull() }.getOrNull() ?: "local"
        val payload = buildChatPayload(
            url = url,
            modelId = modelId,
            messages = messages,
            maxTokens = maxTokens,
            temperature = temperature,
            stop = stop,
            responseFormat = responseFormat,
            enableThinking = enableThinking,
            stream = stream
        )
        val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)

        return serialMutex.withLock {
            var lastErr: Exception? = null
            for (attempt in 0..maxRetries) {
                try {
                    return@withLock executeOnce(url, bodyBytes, stream, onToken)
                } catch (e: LlmBusyException) {
                    lastErr = e
                    if (attempt >= maxRetries) throw e
                    onRetry?.invoke("server_busy", attempt + 1, maxRetries)
                    delay(500L shl attempt)
                } catch (e: LlmNoModelException) {
                    lastErr = e
                    if (attempt >= maxRetries) throw e
                    onRetry?.invoke("no_model", attempt + 1, maxRetries)
                    delay(500L shl attempt)
                } catch (e: LlmApiException) {
                    if (e.statusCode == 429 && attempt < maxRetries) {
                        lastErr = e
                        onRetry?.invoke("HTTP 429", attempt + 1, maxRetries)
                        delay((1500L shl attempt).coerceAtMost(6000L))
                        continue
                    }
                    if (e.statusCode == 408 && attempt < maxRetries) {
                        lastErr = e
                        onRetry?.invoke("HTTP 408", attempt + 1, maxRetries)
                        delay(500L shl attempt)
                        continue
                    }
                    throw e
                } catch (e: Exception) {
                    lastErr = e
                    if (attempt >= maxRetries) throw LlmApiException("Connection failed: ${e.message}")
                    onRetry?.invoke(e.javaClass.simpleName, attempt + 1, maxRetries)
                    delay(500L shl attempt)
                }
            }
            throw LlmApiException("Request failed after retries: ${lastErr?.message}")
        }
    }

    private fun executeOnce(
        url: String,
        bodyBytes: ByteArray,
        stream: Boolean,
        onToken: ((String) -> Unit)?
    ): CompletionResult {
        val started = System.nanoTime()
        val conn = openConnection(url, "POST")
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", if (stream) "text/event-stream" else "application/json")
            conn.setRequestProperty("Content-Length", bodyBytes.size.toString())
            // Explicit fixed length prevents chunked Transfer-Encoding (AndroAIAgent -> 411)
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            conn.outputStream.use { it.write(bodyBytes) }

            val status = conn.responseCode
            if (status >= 400) {
                val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(maxResponseBytes) } ?: ""
                throw parseError(status, errBody)
            }
            val ctype = (conn.contentType ?: "").lowercase()
            return if (stream && ctype.contains("text/event-stream")) {
                readSse(conn, started, onToken)
            } else {
                readJson(conn, started, onToken)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun readJson(conn: HttpURLConnection, startedNanos: Long, onToken: ((String) -> Unit)?): CompletionResult {
        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().take(maxResponseBytes) }
        val root = JSONObject(body)
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
        val msg = choice?.optJSONObject("message")
        val content = safeOptText(msg, "content")
        val reasoning = safeOptText(msg, "reasoning_content").ifEmpty { safeOptText(msg, "reasoning") }
        val finish = safeOptText(choice, "finish_reason").ifBlank { "stop" }
        val model = safeOptText(root, "model")
        val usage = root.optJSONObject("usage")
        val promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0
        val compTokens = usage?.optInt("completion_tokens", 0) ?: 0
        val elapsedMs = ((System.nanoTime() - startedNanos) / 1_000_000L).coerceAtLeast(1L)
        val tokensEst = if (compTokens > 0) compTokens else maxOf(1, content.length / 4)
        val tps = tokensEst / (elapsedMs / 1000.0)
        if (content.isNotEmpty()) onToken?.invoke(content)
        return CompletionResult(content, reasoning, finish, model, tps, elapsedMs, promptTokens, compTokens)
    }

    private fun readSse(conn: HttpURLConnection, startedNanos: Long, onToken: ((String) -> Unit)?): CompletionResult {
        val parsed = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).useLines { seq ->
            parseSseLines(seq, maxResponseBytes, onToken)
        }
        val elapsedMs = ((System.nanoTime() - startedNanos) / 1_000_000L).coerceAtLeast(1L)
        val tokensEst = if (parsed.usageTokens > 0) parsed.usageTokens else maxOf(parsed.chunks, parsed.content.length / 4)
        val tps = if (parsed.content.isNotEmpty() || parsed.reasoning.isNotEmpty()) tokensEst / (elapsedMs / 1000.0) else 0.0
        return CompletionResult(
            parsed.content, parsed.reasoning, parsed.finishReason, parsed.model, tps, elapsedMs,
            promptTokens = parsed.promptTokens, completionTokens = parsed.usageTokens
        )
    }

    suspend fun analyzeImageBase64(
        imageBase64Jpeg: String,
        promptText: String,
        model: String? = null,
        maxTokens: Int = 320
    ): CompletionResult {
        val url = "${normalizedV1Base()}/chat/completions"
        val modelId = model?.takeIf { it.isNotBlank() } ?: cachedModel ?: runCatching { listModels().firstOrNull() }.getOrNull() ?: "local"
        val contentArr = JSONArray()
            .put(JSONObject().put("type", "text").put("text", promptText))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageBase64Jpeg"))
            )
        val msgArr = JSONArray().put(JSONObject().put("role", "user").put("content", contentArr))
        val payload = JSONObject()
            .put("model", modelId)
            .put("messages", msgArr)
            .put("max_tokens", maxTokens.coerceIn(64, 1024))
            .put("temperature", 0.1)
            .put("stream", false)
        val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)
        return serialMutex.withLock {
            executeOnce(url, bodyBytes, stream = false, onToken = null)
        }
    }
}

/**
 * Offline demo client enabling full app testing before a local model or OpenAI-compatible server is configured.
 */
class LocalDemoMockClient : LlmClient {
    override suspend fun listModels(): List<String> = listOf("Demo-Mock (Xiaomi 14T Pro Ready)")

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
        delay(120L)
        val sys = messages.firstOrNull()?.second.orEmpty()
        val isDe = sys.contains("Deutsch")
        val hasObs = messages.any { it.second.startsWith("[OBSERVATION:") }
        val userLast = messages.lastOrNull { it.first == "user" && !it.second.startsWith("[STATE]") }?.second.orEmpty()

        val json = if (!hasObs && (userLast.contains("abgleich", true) || userLast.contains("reconcile", true))) {
            JSONObject().put("action", "reconcile_todos").put("message", "").put("days_ahead", 14).toString()
        } else if (!hasObs && (userLast.contains("notiz", true) || userLast.contains("note", true)) && (userLast.contains("such", true) || userLast.contains("check", true) || userLast.contains("find", true))) {
            JSONObject().put("action", "search_notes").put("message", "").put("query", "Tee").toString()
        } else if (hasObs) {
            val reply = if (isDe) "[Demo-Modus] Ich habe die Ergebnisse ausgewertet. Lade ein GGUF-Modell im Tab 'Modelle' oder verbinde eine lokale OpenAI-kompatible API (http://127.0.0.1:8080/v1)."
            else "[Demo Mode] I reviewed the tool results. Download a GGUF model in the Models tab or connect a local OpenAI-compatible API (http://127.0.0.1:8080/v1)."
            JSONObject().put("action", "final_answer").put("message", reply).toString()
        } else {
            val reply = if (isDe) "[Demo-Modus] Verstanden: \"${userLast.take(100)}\". Nutze Fast-Path-Befehle (Timer, Notizen, Todos, Kalender, Abgleich, Mathe) oder lade ein GGUF-Modell im Tab 'Modelle'."
            else "[Demo Mode] Understood: \"${userLast.take(100)}\". Try fast-path commands (timers, notes, todos, calendar, reconcile, math) or load a GGUF model in the Models tab."
            JSONObject().put("action", "final_answer").put("message", reply).toString()
        }

        if (stream && onToken != null) {
            val chunk = maxOf(8, json.length / 4)
            var i = 0
            while (i < json.length) {
                onToken(json.substring(i, minOf(json.length, i + chunk)))
                i += chunk
                delay(25L)
            }
        }
        return CompletionResult(json, "", "stop", "demo-mock-14t-pro", 28.4, 180L)
    }
}
