package de.androaiagent.app.core.agent

import de.androaiagent.app.core.security.ActionTier
import de.androaiagent.app.core.security.PermissionLevel

data class ToolParam(
    val name: String,
    val type: String = "string", // "string" | "integer" | "boolean"
    val required: Boolean = false,
    val maxLength: Int = 400,
    val minInt: Int? = null,
    val maxInt: Int? = null,
    val enumValues: List<String> = emptyList(),
    val defaultValue: Any? = null
)

data class ToolResult(
    val ok: Boolean,
    val summary: String,
    val data: Map<String, Any?> = emptyMap(),
    val undoId: String? = null,
    val tainted: Boolean = false
)

data class ToolSpec(
    val name: String,
    val category: String,
    val permission: PermissionLevel,
    val descriptionDe: String,
    val descriptionEn: String,
    val params: List<ToolParam>,
    val keywordsDe: List<String>,
    val keywordsEn: List<String>,
    val handler: (args: Map<String, Any>, lang: String) -> ToolResult,
    val previewBuilder: ((args: Map<String, Any>, lang: String) -> String)? = null,
    val requiresNetwork: Boolean = false,
    val sensitive: Boolean = false,
    val actionTier: ActionTier? = null,
    val neverAutoApprove: Boolean = false,
    val requiresDoubleConfirmation: Boolean = false,
    val requireBiometric: Boolean = false,
    val isMediaDestructive: Boolean = false,
    /** True for tools whose result reflects mutable external state (screen, sensors) and may legitimately be re-polled after every action. */
    val isStateObservation: Boolean = false
) {
    fun effectiveActionTier(): ActionTier = actionTier ?: when {
        permission == PermissionLevel.READ_ONLY -> ActionTier.READ_ONLY
        sensitive || requiresNetwork -> ActionTier.SENSITIVE_EXTERNAL
        category in setOf("android", "device") -> ActionTier.DEVICE_SYSTEM
        else -> ActionTier.LOCAL_DATA
    }

    fun description(lang: String): String = if (lang == "de") descriptionDe else descriptionEn
    fun paramNames(): Set<String> = params.map { it.name }.toSet()

    fun compactSignature(lang: String): String {
        val sig = params.joinToString(", ") { p ->
            val tStr = if (p.enumValues.isNotEmpty()) p.enumValues.joinToString("|") else p.type
            val opt = if (p.required) "" else "?"
            "${p.name}$opt:$tStr"
        }
        return "$name($sig) - ${description(lang)}"
    }
}

class ToolRegistry {
    private val tools = linkedMapOf<String, ToolSpec>()

    fun register(spec: ToolSpec) {
        tools[spec.name] = spec
    }

    fun get(name: String): ToolSpec? = tools[name]
    fun all(): List<ToolSpec> = tools.values.toList()
    fun paramMap(): Map<String, Set<String>> = tools.mapValues { it.value.paramNames() }

    fun unregisterByCategoryPrefix(prefix: String) {
        val it = tools.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.category.startsWith(prefix)) it.remove()
        }
    }

    fun unregisterByNamePrefix(prefix: String) {
        val it = tools.entries.iterator()
        while (it.hasNext()) {
            if (it.next().key.startsWith(prefix)) it.remove()
        }
    }
}
