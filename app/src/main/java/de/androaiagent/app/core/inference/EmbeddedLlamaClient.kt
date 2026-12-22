package de.androaiagent.app.core.inference

import de.androaiagent.app.core.config.AgentSettings
import de.androaiagent.app.core.network.CompletionResult
import de.androaiagent.app.core.network.LlmClient
import de.androaiagent.app.core.network.LlmApiException
import de.androaiagent.app.core.network.LlmNoModelException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LoadedModelInfo(
    val path: String,
    val displayName: String,
    val description: String,
    val paramsB: Double,
    val sizeGb: Double,
    val nCtx: Int,
    val backend: String,
    val kvCacheQ8: Boolean,
    val flashAttn: Boolean,
    val multiSeq: Boolean = false
)

data class BenchmarkResult(
    val ok: Boolean,
    val modelDesc: String,
    val backend: String,
    val ppTps: Double,
    val tgTps: Double,
    val error: String = ""
)

/**
 * Embedded native llama.cpp LlmClient optimized for Xiaomi 14T Pro (Dimensity 9300+).
 * Uses KV-cache prefix reuse, Q8_0 KV quantization, Flash Attention, and native GBNF JSON schemas.
 */
class EmbeddedLlamaClient(
    private val nativeLibDir: String,
    private val settingsProvider: () -> AgentSettings
) : LlmClient {
    private val mutex = Mutex()
    @Volatile private var initialized = false
    @Volatile var loadedModel: LoadedModelInfo? = null
        private set
    @Volatile var hardwareSummary: String = ""
        private set
    @Volatile var lastPrefillTps: Double = 0.0
        private set
    @Volatile var lastDecodeTps: Double = 0.0
        private set
    @Volatile var lastPrefixReused: Int = 0
        private set

    fun ensureInitialized() {
        if (initialized || !NativeLlamaBridge.isNativeAvailable) return
        val info = NativeLlamaBridge.nativeInit(nativeLibDir)
        hardwareSummary = info
        initialized = true
    }

    fun systemInfo(): String {
        if (!NativeLlamaBridge.isNativeAvailable) return "Native llama.cpp unavailable (${NativeLlamaBridge.loadError})"
        ensureInitialized()
        return NativeLlamaBridge.nativeSystemInfo()
    }

    suspend fun loadModel(modelPath: String, displayName: String): LoadedModelInfo = withContext(Dispatchers.Default) {
        if (!NativeLlamaBridge.isNativeAvailable) {
            throw LlmApiException("Native inference library not loaded: ${NativeLlamaBridge.loadError}")
        }
        val file = File(modelPath)
        if (!file.exists() || !file.canRead()) {
            throw LlmNoModelException("Model file not found: $modelPath")
        }
        ensureInitialized()
        val cfg = settingsProvider()
        mutex.withLock {
            val raw = NativeLlamaBridge.nativeLoadModel(
                modelPath = file.canonicalPath,
                nCtx = cfg.nCtx.coerceIn(1024, 8192),
                nThreadsDecode = cfg.decodeThreads.coerceIn(1, 8),
                nThreadsPrefill = cfg.prefillThreads.coerceIn(1, 8),
                flashAttn = cfg.flashAttention,
                kvCacheQ8 = cfg.kvCacheQ8
            )
            val obj = JSONObject(raw)
            if (!obj.optBoolean("ok", false)) {
                throw LlmApiException(obj.optString("error", "Failed to load GGUF model"))
            }
            val info = LoadedModelInfo(
                path = file.canonicalPath,
                displayName = displayName.ifBlank { file.nameWithoutExtension },
                description = obj.optString("desc", file.name),
                paramsB = obj.optDouble("params_b", 0.0),
                sizeGb = obj.optDouble("size_gb", file.length() / 1_073_741_824.0),
                nCtx = obj.optInt("n_ctx", cfg.nCtx),
                backend = obj.optString("backend", "CPU"),
                kvCacheQ8 = cfg.kvCacheQ8,
                flashAttn = cfg.flashAttention,
                multiSeq = obj.optBoolean("multi_seq", false)
            )
            loadedModel = info
            info
        }
    }

    suspend fun routeMcpCategories(
        goal: String,
        foldedIndex: String,
        availableIds: List<String>,
        lang: String
    ): List<String>? = withContext(Dispatchers.Default) {
        val active = loadedModel ?: return@withContext null
        if (!active.multiSeq || !NativeLlamaBridge.isNativeAvailable || availableIds.isEmpty()) {
            return@withContext null
        }
        val sysPrompt = if (lang == "en") {
            "You are a fast MCP category router. Pick 0 to 2 needed category IDs for the task. Return empty array for greetings/general chat.\n$foldedIndex"
        } else {
            "Du bist ein schneller MCP-Kategorie-Router. Wähle 0 bis 2 nötige Kategorie-IDs für die Aufgabe. Gib ein leeres Array bei Begrüßungen/Smalltalk zurück.\n$foldedIndex"
        }
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content", sysPrompt))
            .put(JSONObject().put("role", "user").put("content", goal.take(260)))
        val schema = JSONObject()
            .put("type", "object")
            .put(
                "properties",
                JSONObject().put(
                    "categories",
                    JSONObject()
                        .put("type", "array")
                        .put("items", JSONObject().put("type", "string").put("enum", JSONArray(availableIds)))
                )
            )
            .put("required", JSONArray(listOf("categories")))
            .put("additionalProperties", false)
        mutex.withLock {
            val raw = NativeLlamaBridge.nativeRouteMcp(msgs.toString(), schema.toString(), 48)
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext null
            if (!obj.optBoolean("ok", false)) return@withContext null
            val content = obj.optString("content", "").trim()
            val parsed = runCatching { JSONObject(content) }.getOrNull() ?: return@withContext null
            val arr = parsed.optJSONArray("categories") ?: return@withContext emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until minOf(arr.length(), 2)) {
                val id = arr.optString(i).trim().lowercase()
                if (id in availableIds && id !in out) out.add(id)
            }
            out
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.Default) {
        if (!NativeLlamaBridge.isNativeAvailable) return@withContext
        mutex.withLock {
            NativeLlamaBridge.nativeUnloadModel()
            loadedModel = null
        }
    }

    fun cancelGeneration() {
        if (NativeLlamaBridge.isNativeAvailable) {
            NativeLlamaBridge.nativeCancel()
        }
    }

    suspend fun benchmark(pp: Int = 256, tg: Int = 64): BenchmarkResult = withContext(Dispatchers.Default) {
        if (!NativeLlamaBridge.isNativeAvailable) {
            return@withContext BenchmarkResult(false, "", "", 0.0, 0.0, "Native library unavailable")
        }
        if (loadedModel == null) {
            return@withContext BenchmarkResult(false, "", "", 0.0, 0.0, "No model loaded")
        }
        mutex.withLock {
            val raw = NativeLlamaBridge.nativeBenchmark(pp, tg)
            val obj = JSONObject(raw)
            if (!obj.optBoolean("ok", false)) {
                return@withLock BenchmarkResult(false, "", "", 0.0, 0.0, obj.optString("error", "Benchmark failed"))
            }
            val ppTps = obj.optDouble("pp_tps", 0.0)
            val tgTps = obj.optDouble("tg_tps", 0.0)
            lastPrefillTps = ppTps
            lastDecodeTps = tgTps
            BenchmarkResult(
                ok = true,
                modelDesc = obj.optString("model_desc", loadedModel?.displayName ?: ""),
                backend = obj.optString("backend", "CPU"),
                ppTps = ppTps,
                tgTps = tgTps
            )
        }
    }

    override suspend fun listModels(): List<String> {
        val m = loadedModel ?: return emptyList()
        return listOf("${m.displayName} (${m.backend})")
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
    ): CompletionResult = withContext(Dispatchers.Default) {
        val active = loadedModel
            ?: throw LlmNoModelException("Kein lokales GGUF-Modell geladen. Lade im Tab 'Modelle' ein Modell mit 1 Klick.")

        val msgArr = JSONArray()
        for ((r, c) in messages) {
            msgArr.put(JSONObject().put("role", r).put("content", c))
        }
        val schemaStr = responseFormat
            ?.optJSONObject("json_schema")
            ?.optJSONObject("schema")
            ?.toString()
            ?: ""
        val stopArr = JSONArray(stop).toString()

        mutex.withLock {
            val started = System.nanoTime()
            val cb = object : NativeTokenCallback {
                override fun onToken(piece: String) {
                    if (stream) onToken?.invoke(piece)
                }
            }
            val raw = NativeLlamaBridge.nativeGenerate(
                messagesJson = msgArr.toString(),
                jsonSchema = schemaStr,
                maxTokens = maxTokens.coerceIn(1, 2048),
                temperature = temperature.toFloat().coerceIn(0f, 2f),
                enableThinking = enableThinking,
                stopWordsJson = stopArr,
                callback = cb
            )
            val obj = JSONObject(raw)
            if (!obj.optBoolean("ok", false)) {
                throw LlmApiException(obj.optString("error", "Native generation failed"))
            }
            val content = obj.optString("content", "")
            val decodeTps = obj.optDouble("decode_tps", 0.0)
            val prefillTps = obj.optDouble("prefill_tps", 0.0)
            lastPrefillTps = prefillTps
            lastDecodeTps = decodeTps
            lastPrefixReused = obj.optInt("prefix_reused", 0)
            val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
            CompletionResult(
                content = content,
                finishReason = obj.optString("finish_reason", "stop"),
                model = active.displayName,
                tokensPerSec = decodeTps,
                elapsedMs = elapsedMs
            )
        }
    }
}
