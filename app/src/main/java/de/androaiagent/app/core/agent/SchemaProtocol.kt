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
    private val toolCallTagRegex = Regex("<tool_call>\\s*(.*?)(?:</tool_call>|$)", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val codeFenceRegex = Regex("```(?:json)?\\s*(.*?)\\s*```", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val trailingCommaRegex = Regex(",\\s*([}\\]])")

    fun buildActionResponseFormat(tools: List<ToolSpec>): JSONObject {
        val actions = JSONArray().apply {
            put("final_answer")
            tools.forEach { put(it.name) }
        }
        val properties = JSONObject()
        properties.put("action", JSONObject().put("type", "string").put("enum", actions))
        properties.put("message", JSONObject().put("type", "string"))

        for (spec in tools) {
            for (p in spec.params) {
                if (properties.has(p.name)) continue
                val entry = JSONObject().put("type", p.type)
                if (p.enumValues.isNotEmpty()) {
                    entry.put("enum", JSONArray(p.enumValues))
                }
                properties.put(p.name, entry)
            }
        }

        val schema = JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", JSONArray(listOf("action", "message")))
            .put("additionalProperties", false)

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
        return if (lang == "de") {
            "FORMAT: Antworte NUR mit einem Tag:\n<tool_call>{\"action\":\"<$choices>\",\"message\":\"...\",\"param\":...}</tool_call>"
        } else {
            "FORMAT: Reply ONLY with one tag:\n<tool_call>{\"action\":\"<$choices>\",\"message\":\"...\",\"param\":...}</tool_call>"
        }
    }

    fun sanitizeJsonText(text: String): Pair<String, Boolean> {
        var s = text.trim()
        var repaired = false

        if (s.any { it == '\u201c' || it == '\u201d' || it == '\u2018' || it == '\u2019' }) {
            s = s.replace('\u201c', '"').replace('\u201d', '"').replace('\u2018', '\'').replace('\u2019', '\'')
            repaired = true
        }

        val noTrailing = trailingCommaRegex.replace(s, "$1")
        if (noTrailing != s) {
            s = noTrailing
            repaired = true
        }

        if (s.startsWith("{")) {
            var quoteCount = 0
            var escaped = false
            for (ch in s) {
                if (escaped) {
                    escaped = false
                    continue
                }
                if (ch == '\\') {
                    escaped = true
                    continue
                }
                if (ch == '"') quoteCount++
            }
            if (quoteCount % 2 == 1) {
                s += "\""
                repaired = true
            }
            val openBrackets = s.count { it == '[' } - s.count { it == ']' }
            if (openBrackets > 0) {
                s += "]".repeat(openBrackets)
                repaired = true
            }
            val openBraces = s.count { it == '{' } - s.count { it == '}' }
            if (openBraces > 0) {
                s += "}".repeat(openBraces)
                repaired = true
            }
            val cleaned = trailingCommaRegex.replace(s, "$1")
            if (cleaned != s) {
                s = cleaned
                repaired = true
            }
        }
        return s to repaired
    }

    private fun extractCandidates(rawText: String): List<String> {
        val candidates = mutableListOf<String>()
        val stripped = rawText.trim()
        if (stripped.isEmpty()) return candidates

        toolCallTagRegex.findAll(stripped).forEach { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotEmpty()) candidates.add(inner)
        }
        codeFenceRegex.findAll(stripped).forEach { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotEmpty()) candidates.add(inner)
        }
        if (stripped.startsWith("{")) candidates.add(stripped)
        val firstBrace = stripped.indexOf('{')
        if (firstBrace != -1) {
            val lastBrace = stripped.lastIndexOf('}')
            if (lastBrace > firstBrace) candidates.add(stripped.substring(firstBrace, lastBrace + 1))
            else candidates.add(stripped.substring(firstBrace))
        }
        return candidates
    }

    fun parseModelAction(
        rawText: String,
        validToolNames: Collection<String>,
        toolParamMap: Map<String, Set<String>> = emptyMap()
    ): ParsedAction {
        val validSet = validToolNames.toSet()

        for (candidate in extractCandidates(rawText)) {
            var obj: JSONObject? = null
            val hasGlitches = candidate.any { it == '\u201c' || it == '\u201d' || it == '\u2018' || it == '\u2019' } ||
                trailingCommaRegex.containsMatchIn(candidate)
            val (preCleaned, preRepaired) = if (hasGlitches) sanitizeJsonText(candidate) else (candidate to false)
            var wasRepaired = preRepaired
            try {
                obj = JSONObject(preCleaned)
            } catch (_: Exception) {
                val (fixed, rep) = sanitizeJsonText(preCleaned)
                wasRepaired = wasRepaired || rep
                try {
                    obj = JSONObject(fixed)
                } catch (_: Exception) {
                    continue
                }
            }

            val parsed = obj ?: continue
            val action = parsed.optString("action")
                .ifBlank { parsed.optString("name") }
                .ifBlank { parsed.optString("tool") }
                .trim()
            val message = parsed.optString("message")
                .ifBlank { parsed.optString("text") }
                .ifBlank { parsed.optString("answer") }

            if (action.isEmpty()) {
                if (message.isNotBlank()) return ParsedAction("final_answer", emptyMap(), message, wasRepaired)
                continue
            }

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
                    if (k in setOf("action", "name", "tool", "message", "text", "answer")) continue
                    val v = parsed.opt(k)
                    if (v !== JSONObject.NULL) rawArgs[k] = v
                }
            }

            val allowedKeys = toolParamMap[action]
            val filtered = if (action in validSet && allowedKeys != null) {
                rawArgs.filterKeys { it in allowedKeys }
            } else {
                rawArgs
            }
            return ParsedAction(action, filtered, message, wasRepaired)
        }

        val fallback = rawText.replace(Regex("</?tool_call>", RegexOption.IGNORE_CASE), "").trim()
        return ParsedAction("final_answer", emptyMap(), fallback, repaired = true)
    }
}
