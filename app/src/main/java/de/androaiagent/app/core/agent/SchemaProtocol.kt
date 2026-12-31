package de.androaiagent.app.core.agent

import org.json.JSONArray
import org.json.JSONObject

data class ParsedAction(
    val action: String,
    val args: Map<String, Any?> = emptyMap(),
    val message: String = "",
    val repaired: Boolean = false
)

object SchemaProtocol {
    const val MAX_BATCH_CALLS = 4

    /**
     * Safety gate for multi-tool batches. A batch is only executed as a batch
     * when every call is a real, already-mounted tool, is independent of the
     * others, is not destructive/never-auto-approve/double-confirmation, and
     * does not repeat itself. Meta actions (mcp_open/close/search) and
     * final_answer are never batched.
     */
    fun batchIsSafe(calls: List<ParsedAction>, registry: ToolRegistry): Boolean {
        if (calls.isEmpty() || calls.size > MAX_BATCH_CALLS) return false
        val seen = mutableSetOf<String>()
        for (call in calls) {
            if (call.action == "batch" || call.action == "final_answer") return false
            val spec = registry.get(call.action) ?: return false
            if (spec.category == "_meta") return false
            if (spec.neverAutoApprove || spec.requiresDoubleConfirmation || spec.isMediaDestructive) return false
            if (!seen.add(call.action + "|" + call.args.toSortedMap().toString())) return false
        }
        return true
    }

    private val toolCallTagRegex = Regex("<tool_call>\\s*(.*?)(?:</tool_call>|$)", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val codeFenceRegex = Regex("```(?:json)?\\s*(.*?)\\s*```", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val trailingCommaRegex = Regex(",\\s*([}\\]])")

    private val thinkBlockRegex = Regex("<think>.*?</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    fun stripThinkingBlocks(text: String): String =
        thinkBlockRegex.replace(text, "").trim()

    fun buildActionResponseFormat(tools: List<ToolSpec>): JSONObject {
        val variants = JSONArray()

        // Variant 1: final_answer (only requires action + message)
        val finalProps = JSONObject()
            .put("action", JSONObject().put("const", "final_answer"))
            .put("message", JSONObject().put("type", "string"))
        variants.put(
            JSONObject()
                .put("type", "object")
                .put("properties", finalProps)
                .put("required", JSONArray(listOf("action", "message")))
                .put("additionalProperties", false)
        )

        // Variant 2..N: each tool gets its own strict object with exact required params!
        // Prevents 3B SLMs from emitting e.g. {"action":"mcp_open","message":"..."} without "category".
        for (spec in tools) {
            val props = JSONObject()
                .put("action", JSONObject().put("const", spec.name))
            val req = JSONArray().put("action")
            for (p in spec.params) {
                val entry = JSONObject().put("type", p.type)
                if (p.enumValues.isNotEmpty()) {
                    entry.put("enum", JSONArray(p.enumValues))
                }
                props.put(p.name, entry)
                if (p.required) req.put(p.name)
            }
            variants.put(
                JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                    .put("required", req)
                    .put("additionalProperties", false)
            )
        }

        // Variant: multi-tool batch (up to MAX_BATCH_CALLS independent calls in one step).
        // Per-call validation happens in parseModelBatch; the schema stays permissive
        // because per-tool strict variants cannot be nested in an array cleanly.
        val batchCallProps = JSONObject()
            .put("action", JSONObject().put("type", "string"))
            .put("message", JSONObject().put("type", "string"))
        variants.put(
            JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().apply {
                    put("action", JSONObject().put("const", "batch"))
                    put("message", JSONObject().put("type", "string"))
                    put("calls", JSONObject()
                        .put("type", "array")
                        .put("minItems", 1)
                        .put("maxItems", MAX_BATCH_CALLS)
                        .put("items", JSONObject().put("type", "object").put("properties", batchCallProps).put("required", JSONArray().put("action"))))
                })
                .put("required", JSONArray(listOf("action", "calls")))
                .put("additionalProperties", false)
        )

        val schema = JSONObject().put("oneOf", variants)

        return JSONObject()
            .put("type", "json_schema")
            .put(
                "json_schema",
                JSONObject()
                    .put("name", "agent_action")
                    .put("strict", true)
                    .put("schema", schema)
            )
    }

    fun buildFallbackPromptInstructions(tools: List<ToolSpec>, lang: String): String {
        val choices = (listOf("final_answer") + tools.map { it.name }).joinToString("|")
        val single = if (lang == "de") {
            "FORMAT: Antworte NUR mit einem Tag:\n<tool_call>{\"action\":\"<$choices>\",\"message\":\"...\",\"param\":...}</tool_call>"
        } else {
            "FORMAT: Reply ONLY with one tag:\n<tool_call>{\"action\":\"<$choices>\",\"message\":\"...\",\"param\":...}</tool_call>"
        }
        val batch = if (lang == "de") {
            "Mehrere UNABHÄNGIGE Aktionen in einem Schritt: <tool_call>{\"action\":\"batch\",\"calls\":[{\"action\":\"<tool>\",...},{\"action\":\"<tool>\",...}]}</tool_call> (max. $MAX_BATCH_CALLS, nur offene Tools, keine mcp_open in Batch, keine abhängigen Aufrufe)."
        } else {
            "Multiple INDEPENDENT actions in one step: <tool_call>{\"action\":\"batch\",\"calls\":[{\"action\":\"<tool>\",...},{\"action\":\"<tool>\",...}]}</tool_call> (max $MAX_BATCH_CALLS, open tools only, no mcp_open in batch, no dependent calls)."
        }
        return "$single\n$batch"
    }

    private val finalAnswerActionRegex = Regex("\"action\"\\s*:\\s*\"final_answer\"")
    private val anyActionRegex = Regex("\"action\"\\s*:\\s*\"([^\"]+)\"")
    private val messageFieldStartRegex = Regex("\"message\"\\s*:\\s*\"")

    fun sanitizeJsonText(text: String): Pair<String, Boolean> {
        val input = text.trim()
        var repaired = false
        val out = StringBuilder(input.length + 16)

        // Pass 1: string-aware smart-quote normalization & control-char escaping
        var inAsciiString = false
        var inSmartString = false
        var escaped = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (escaped) {
                out.append(ch)
                escaped = false
                i++
                continue
            }
            when {
                inAsciiString -> {
                    when (ch) {
                        '\\' -> {
                            out.append(ch)
                            escaped = true
                        }
                        '"' -> {
                            out.append(ch)
                            inAsciiString = false
                        }
                        '\n' -> {
                            out.append("\\n")
                            repaired = true
                        }
                        '\r' -> {
                            out.append("\\r")
                            repaired = true
                        }
                        '\t' -> {
                            out.append("\\t")
                            repaired = true
                        }
                        else -> out.append(ch) // Preserve typographic quotes inside valid ASCII JSON strings!
                    }
                }
                inSmartString -> {
                    when (ch) {
                        '\\' -> {
                            out.append(ch)
                            escaped = true
                        }
                        '\u201d', '\u201c' -> {
                            out.append('"')
                            inSmartString = false
                            repaired = true
                        }
                        '"' -> {
                            out.append("\\\"")
                            repaired = true
                        }
                        '\n' -> {
                            out.append("\\n")
                            repaired = true
                        }
                        '\r' -> {
                            out.append("\\r")
                            repaired = true
                        }
                        '\t' -> {
                            out.append("\\t")
                            repaired = true
                        }
                        else -> out.append(ch)
                    }
                }
                else -> {
                    when (ch) {
                        '"' -> {
                            out.append(ch)
                            inAsciiString = true
                        }
                        '\u201c', '\u201d', '\u201e' -> {
                            out.append('"')
                            inSmartString = true
                            repaired = true
                        }
                        '\u2018', '\u2019' -> {
                            out.append('\'')
                            repaired = true
                        }
                        else -> out.append(ch)
                    }
                }
            }
            i++
        }

        // Close any unclosed string before structural repair
        if (inAsciiString || inSmartString) {
            if (escaped) {
                out.setLength(out.length - 1)
            }
            out.append('"')
            repaired = true
        }

        // Pass 2: remove trailing commas ONLY outside JSON strings
        val noTrailing = stripTrailingCommasOutsideStrings(out.toString())
        var s = noTrailing.first
        repaired = repaired || noTrailing.second

        // Pass 3: string-aware bracket/brace balancing
        if (s.startsWith("{")) {
            var inStr = false
            var esc = false
            var braceDepth = 0
            var bracketDepth = 0
            val closeStack = ArrayDeque<Char>()
            for (ch in s) {
                if (esc) {
                    esc = false
                    continue
                }
                if (inStr) {
                    if (ch == '\\') esc = true
                    else if (ch == '"') inStr = false
                    continue
                }
                when (ch) {
                    '"' -> inStr = true
                    '{' -> { braceDepth++; closeStack.addLast('}') }
                    '[' -> { bracketDepth++; closeStack.addLast(']') }
                    '}' -> if (braceDepth > 0) {
                        braceDepth--
                        if (closeStack.lastOrNull() == '}') closeStack.removeLast()
                    }
                    ']' -> if (bracketDepth > 0) {
                        bracketDepth--
                        if (closeStack.lastOrNull() == ']') closeStack.removeLast()
                    }
                }
            }
            if (closeStack.isNotEmpty()) {
                val sb = StringBuilder(s)
                while (closeStack.isNotEmpty()) sb.append(closeStack.removeLast())
                s = sb.toString()
                repaired = true
            }
            val cleaned = stripTrailingCommasOutsideStrings(s)
            s = cleaned.first
            repaired = repaired || cleaned.second
        }
        return s to repaired
    }

    private fun stripTrailingCommasOutsideStrings(input: String): Pair<String, Boolean> {
        val sb = StringBuilder(input.length)
        var inStr = false
        var esc = false
        var changed = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (esc) {
                sb.append(ch)
                esc = false
                i++
                continue
            }
            if (inStr) {
                sb.append(ch)
                if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
                i++
                continue
            }
            if (ch == '"') {
                inStr = true
                sb.append(ch)
                i++
                continue
            }
            if (ch == ',') {
                var j = i + 1
                while (j < input.length && input[j].isWhitespace()) j++
                if (j < input.length && (input[j] == '}' || input[j] == ']')) {
                    changed = true
                    i++
                    continue
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString() to changed
    }

    private fun extractBalancedJsonObjects(text: String): List<String> {
        val results = mutableListOf<String>()
        var inStr = false
        var esc = false
        var depth = 0
        var startIdx = -1
        for (i in text.indices) {
            val ch = text[i]
            if (esc) {
                esc = false
                continue
            }
            if (inStr) {
                if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
                continue
            }
            when (ch) {
                '"' -> inStr = true
                '{' -> {
                    if (depth == 0) startIdx = i
                    depth++
                }
                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && startIdx >= 0) {
                            results.add(text.substring(startIdx, i + 1))
                            startIdx = -1
                        }
                    }
                }
            }
        }
        // If an unclosed object started, include it as a last-resort truncated candidate
        if (depth > 0 && startIdx >= 0) {
            results.add(text.substring(startIdx))
        }
        return results
    }

    private fun extractCandidates(rawText: String): List<String> {
        val candidates = linkedSetOf<String>()
        val stripped = rawText.trim()
        if (stripped.isEmpty()) return emptyList()

        toolCallTagRegex.findAll(stripped).forEach { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotEmpty()) {
                candidates.add(inner)
                extractBalancedJsonObjects(inner).forEach { candidates.add(it) }
            }
        }
        codeFenceRegex.findAll(stripped).forEach { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotEmpty()) {
                candidates.add(inner)
                extractBalancedJsonObjects(inner).forEach { candidates.add(it) }
            }
        }
        if (stripped.startsWith("{")) candidates.add(stripped)
        extractBalancedJsonObjects(stripped).forEach { candidates.add(it) }
        return candidates.toList()
    }

    /**
     * Extracts and unescapes the `"message"` string value from a complete or truncated
     * `{"action":"final_answer","message":"...` JSON payload so raw JSON never leaks into chat.
     */
    fun extractPartialFinalAnswer(raw: String): String? {
        val cleaned = stripThinkingBlocks(raw)
        if (!finalAnswerActionRegex.containsMatchIn(cleaned)) return null
        val msgMatch = messageFieldStartRegex.find(cleaned) ?: return null
        var i = msgMatch.range.last + 1
        val out = StringBuilder()
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (ch == '\\') {
                if (i + 1 >= cleaned.length) break
                when (val next = cleaned[i + 1]) {
                    '"' -> { out.append('"'); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    '/' -> { out.append('/'); i += 2 }
                    'b' -> { out.append('\b'); i += 2 }
                    'f' -> { out.append('\u000c'); i += 2 }
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < cleaned.length) {
                            val hex = cleaned.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                            } else {
                                out.append("\\u")
                                i += 2
                            }
                        } else {
                            break
                        }
                    }
                    else -> { out.append(next); i += 2 }
                }
            } else if (ch == '"') {
                break
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    /**
     * Safely unwraps legacy or leaked raw `final_answer` JSON strings for display and history hydration.
     */
    fun unwrapRawFinalAnswerIfPresent(text: String): String {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("{") && !trimmed.contains("<tool_call>", ignoreCase = true)) return text
        if (!finalAnswerActionRegex.containsMatchIn(trimmed)) return text
        val parsed = parseModelAction(text, emptyList())
        if (parsed.action == "final_answer" && parsed.message.isNotBlank() && !parsed.message.trimStart().startsWith("{\"action\"")) {
            return parsed.message
        }
        val partial = extractPartialFinalAnswer(text)
        return if (!partial.isNullOrBlank()) partial else text
    }

    /**
     * Formats live streaming tokens for the chat UI so JSON action wrappers are never shown raw.
     */
    fun formatStreamingPreview(raw: String): String {
        val cleaned = stripThinkingBlocks(raw)
        if (cleaned.isBlank()) return ""
        val trimmed = cleaned.trimStart()
        val looksLikeJson = trimmed.startsWith("{") ||
            trimmed.startsWith("<tool_call>", ignoreCase = true) ||
            trimmed.startsWith("```")
        if (!looksLikeJson) return cleaned

        if (finalAnswerActionRegex.containsMatchIn(cleaned)) {
            val extracted = extractPartialFinalAnswer(cleaned)
            return if (!extracted.isNullOrEmpty()) extracted else "Antwort wird formuliert…"
        }
        val actMatch = anyActionRegex.find(cleaned)
        if (actMatch != null) {
            val act = actMatch.groupValues[1].trim()
            if (act.isNotEmpty() && act != "final_answer") return "Aktion: $act…"
        }
        return "Antwort wird formuliert…"
    }

    fun parseModelAction(
        rawText: String,
        validToolNames: Collection<String>,
        toolParamMap: Map<String, Set<String>> = emptyMap()
    ): ParsedAction {
        val validSet = validToolNames.toSet()
        val cleanedRaw = stripThinkingBlocks(rawText)

        for (candidate in extractCandidates(cleanedRaw)) {
            // Run string-aware sanitizer first because org.json.JSONObject is lenient and
            // accepts smart-quote delimiters like {"action":“set_timer”} as unquoted tokens.
            // Valid JSON containing German „…“ inside ASCII strings returns repaired=false untouched.
            val (fixed, wasRepaired) = sanitizeJsonText(candidate)
            var obj: JSONObject? = try {
                JSONObject(fixed)
            } catch (_: Exception) {
                try {
                    JSONObject(candidate)
                } catch (_: Exception) {
                    continue
                }
            }

            val parsed = obj ?: continue
            val usedActionKey = when {
                parsed.optString("action").isNotBlank() -> "action"
                parsed.optString("name").isNotBlank() -> "name"
                parsed.optString("tool").isNotBlank() -> "tool"
                else -> ""
            }
            val action = if (usedActionKey.isNotEmpty()) parsed.optString(usedActionKey).trim() else ""
            val message = parsed.optString("message")
                .ifBlank { parsed.optString("text") }
                .ifBlank { parsed.optString("answer") }

            if (action.isEmpty()) {
                if (message.isNotBlank()) return ParsedAction("final_answer", emptyMap(), message, wasRepaired)
                continue
            }

            val allowedKeys = toolParamMap[action]
            val metaKeys = setOf("action", "name", "tool", "message", "text", "answer")
            val rawArgs = linkedMapOf<String, Any?>()
            val nested = parsed.optJSONObject("args") ?: parsed.optJSONObject("arguments")
            if (nested != null) {
                val keys = nested.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = nested.opt(k)
                    if (v !== JSONObject.NULL) rawArgs[k] = v
                }
            } else {
                val keys = parsed.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == usedActionKey) continue
                    if (k in metaKeys && (action == "final_answer" || allowedKeys == null || k !in allowedKeys)) continue
                    val v = parsed.opt(k)
                    if (v !== JSONObject.NULL) rawArgs[k] = v
                }
            }

            val filtered = if (action in validSet && allowedKeys != null) {
                rawArgs.filterKeys { it in allowedKeys }
            } else {
                rawArgs
            }
            return ParsedAction(action, filtered, message, wasRepaired)
        }

        // Last-resort fallback: unwrap truncated/malformed final_answer JSON before leaking raw JSON
        val partialFinal = extractPartialFinalAnswer(cleanedRaw)
        if (!partialFinal.isNullOrBlank()) {
            return ParsedAction("final_answer", emptyMap(), partialFinal, repaired = true)
        }

        val fallback = cleanedRaw.replace(Regex("</?tool_call>", RegexOption.IGNORE_CASE), "").trim()
        return ParsedAction("final_answer", emptyMap(), fallback, repaired = true)
    }

    /**
     * Parses a `{"action":"batch","calls":[...]}` response. Returns null when
     * the response is not a batch, has no usable calls, or contains only
     * invalid calls. Calls with unknown actions or missing required params
     * are dropped; the batch is rejected if fewer than 2 valid calls remain
     * (a single call should use the plain action form).
     */
    fun parseModelBatch(
        rawText: String,
        validToolNames: Collection<String>,
        toolParamMap: Map<String, Set<String>> = emptyMap()
    ): List<ParsedAction>? {
        val validSet = validToolNames.toSet()
        val cleanedRaw = stripThinkingBlocks(rawText)
        for (candidate in extractCandidates(cleanedRaw)) {
            val (fixed, _) = sanitizeJsonText(candidate)
            val obj = try { JSONObject(fixed) } catch (_: Exception) {
                try { JSONObject(candidate) } catch (_: Exception) { continue }
            }
            if (obj.optString("action").trim() != "batch") continue
            val callsArr = obj.optJSONArray("calls") ?: continue
            val parsed = mutableListOf<ParsedAction>()
            for (i in 0 until callsArr.length().coerceAtMost(MAX_BATCH_CALLS)) {
                val item = callsArr.optJSONObject(i) ?: continue
                val action = item.optString("action").trim()
                if (action.isBlank() || action == "batch" || action == "final_answer") continue
                if (action !in validSet) continue
                val allowedKeys = toolParamMap[action]
                val rawArgs = linkedMapOf<String, Any?>()
                val nested = item.optJSONObject("args") ?: item.optJSONObject("arguments")
                if (nested != null) {
                    val keys = nested.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = nested.opt(k)
                        if (v !== JSONObject.NULL) rawArgs[k] = v
                    }
                } else {
                    val keys = item.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == "action" || k == "message" || k == "text" || k == "answer") continue
                        val v = item.opt(k)
                        if (v !== JSONObject.NULL) rawArgs[k] = v
                    }
                }
                val filtered = if (allowedKeys != null) rawArgs.filterKeys { it in allowedKeys } else rawArgs
                if (allowedKeys != null && allowedKeys.isNotEmpty() && filtered.keys.none { it in allowedKeys }) continue
                parsed += ParsedAction(action, filtered, item.optString("message"))
            }
            if (parsed.size >= 2) return parsed
            return null
        }
        return null
    }
}
