package de.androaiagent.app.core.security

import de.androaiagent.app.core.agent.ToolParam
import de.androaiagent.app.core.agent.ToolSpec
import de.androaiagent.app.core.i18n.I18n

enum class PermissionLevel {
    READ_ONLY,
    CONFIRM_REQUIRED,
    FORBIDDEN
}

enum class HitlMode {
    CONFIRM,
    AUTO
}

data class PolicyVerdict(
    val allowed: Boolean,
    val requiresConfirmation: Boolean,
    val decisionCode: String,
    val reason: String = "",
    val taintedOverride: Boolean = false,
    val sanitizedArgs: Map<String, Any>? = null
)

/**
 * Deterministic 3-tier safety policy engine enforcing permissions, parameter bounds,
 * offline-first toggle, and taint-tracking privilege drop outside the LLM.
 */
class PolicyEngine(
    @Volatile var offlineOnly: Boolean = true,
    @Volatile var hitlMode: HitlMode = HitlMode.CONFIRM
) {
    fun validateArgs(spec: ToolSpec, args: Map<String, Any?>): Triple<Boolean, Map<String, Any>, String> {
        val clean = linkedMapOf<String, Any>()
        val paramMap: Map<String, ToolParam> = spec.params.associateBy { it.name }

        for (p in spec.params) {
            if (p.required) {
                val raw = args[p.name]
                if (raw == null || (raw is String && raw.isBlank())) {
                    return Triple(false, emptyMap(), "missing required field '${p.name}'")
                }
            }
        }

        for ((key, rawVal) in args) {
            val def = paramMap[key] ?: continue // Strip hallucinated extra params
            if (rawVal == null) continue

            when (def.type) {
                "integer" -> {
                    val iv = when (rawVal) {
                        is Boolean -> return Triple(false, emptyMap(), "field '$key' must be integer")
                        is Int -> rawVal
                        is Long -> rawVal.toInt()
                        is Double -> rawVal.toInt()
                        is Float -> rawVal.toInt()
                        is String -> rawVal.trim().toDoubleOrNull()?.toInt()
                            ?: return Triple(false, emptyMap(), "field '$key' must be integer")
                        else -> return Triple(false, emptyMap(), "field '$key' must be integer")
                    }
                    if (def.minInt != null && iv < def.minInt) {
                        return Triple(false, emptyMap(), "field '$key' must be >= ${def.minInt}")
                    }
                    if (def.maxInt != null && iv > def.maxInt) {
                        return Triple(false, emptyMap(), "field '$key' must be <= ${def.maxInt}")
                    }
                    clean[key] = iv
                }
                "boolean" -> {
                    val bv = when (rawVal) {
                        is Boolean -> rawVal
                        is String -> when (rawVal.trim().lowercase()) {
                            "true", "1", "yes", "ja" -> true
                            "false", "0", "no", "nein" -> false
                            else -> return Triple(false, emptyMap(), "field '$key' must be boolean")
                        }
                        else -> return Triple(false, emptyMap(), "field '$key' must be boolean")
                    }
                    clean[key] = bv
                }
                else -> {
                    var sv = rawVal.toString().trim()
                    if (sv.length > def.maxLength) {
                        sv = sv.take(def.maxLength)
                    }
                    if (def.enumValues.isNotEmpty() && sv !in def.enumValues) {
                        return Triple(false, emptyMap(), "field '$key' must be one of ${def.enumValues}")
                    }
                    clean[key] = sv
                }
            }
        }

        // Fill defaults
        for (p in spec.params) {
            if (p.name !in clean && p.defaultValue != null) {
                clean[p.name] = p.defaultValue
            }
        }
        return Triple(true, clean, "")
    }

    fun evaluate(
        spec: ToolSpec?,
        toolName: String,
        args: Map<String, Any?>,
        tainted: Boolean,
        lang: String
    ): PolicyVerdict {
        if (spec == null) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "FORBIDDEN_UNKNOWN",
                reason = I18n.t(lang, "policy_forbidden", "tool" to toolName, "reason" to "unknown tool")
            )
        }
        if (spec.permission == PermissionLevel.FORBIDDEN) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "FORBIDDEN",
                reason = I18n.t(lang, "policy_forbidden", "tool" to toolName, "reason" to "explicitly denied")
            )
        }
        if (offlineOnly && spec.requiresNetwork) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "OFFLINE_BLOCKED",
                reason = I18n.t(lang, "policy_offline", "tool" to toolName)
            )
        }

        val (ok, cleanArgs, err) = validateArgs(spec, args)
        if (!ok) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "INVALID_ARGS",
                reason = I18n.t(lang, "policy_invalid_args", "tool" to toolName, "reason" to err)
            )
        }

        if (spec.permission == PermissionLevel.READ_ONLY) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = false,
                decisionCode = "ALLOW_READ_ONLY",
                sanitizedArgs = cleanArgs
            )
        }

        // Taint-tracking privilege drop: ALWAYS force explicit approval when untrusted data is in context
        if (tainted) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = true,
                decisionCode = "HITL_TAINTED",
                reason = I18n.t(lang, "policy_taint_warning"),
                taintedOverride = true,
                sanitizedArgs = cleanArgs
            )
        }

        if (hitlMode == HitlMode.CONFIRM) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = true,
                decisionCode = "HITL_REQUIRED",
                sanitizedArgs = cleanArgs
            )
        }

        return PolicyVerdict(
            allowed = true,
            requiresConfirmation = false,
            decisionCode = "ALLOW_AUTO_WRITE",
            sanitizedArgs = cleanArgs
        )
    }
}
