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

enum class ActionTier(val level: Int, val labelDe: String, val labelEn: String) {
    READ_ONLY(0, "Stufe 0 · Lesen", "Tier 0 · Read"),
    LOCAL_DATA(1, "Stufe 1 · App-Daten", "Tier 1 · App Data"),
    DEVICE_SYSTEM(2, "Stufe 2 · Gerät & System", "Tier 2 · Device & System"),
    SENSITIVE_EXTERNAL(3, "Stufe 3 · Sensitiv / Extern", "Tier 3 · Sensitive / External")
}

enum class ApprovalTier(
    val level: Int,
    val shortDe: String,
    val shortEn: String,
    val titleDe: String,
    val titleEn: String,
    val descDe: String,
    val descEn: String
) {
    STRICT(
        0,
        "Stufe 0 · Streng",
        "Tier 0 · Strict",
        "Stufe 0: Streng",
        "Tier 0: Strict",
        "Nur Lese-Tools laufen automatisch. Alle Schreib- & Geräteaktionen erfordern Bestätigung.",
        "Only read-only tools run automatically. All write & device actions require confirmation."
    ),
    PRODUCTIVITY(
        1,
        "Stufe 1 · App-Daten",
        "Tier 1 · App Data",
        "Stufe 1: App-Daten",
        "Tier 1: App Data",
        "Lesen + Timer, Notizen, Todos, Kalender, Cron, Habits, Memory & SAF-Notizen ohne Bestätigung.",
        "Read + timers, notes, todos, calendar, cron, habits, memory & SAF notes without confirmation."
    ),
    DEVICE(
        2,
        "Stufe 2 · Gerät",
        "Tier 2 · Device",
        "Stufe 2: Gerät & System",
        "Tier 2: Device & System",
        "Stufe 1 + Benachrichtigung, TTS, Zwischenablage, Uhr, Lautstärke, Lampe, Medien & Settings ohne Bestätigung.",
        "Tier 1 + notifications, TTS, clipboard, clock, volume, flashlight, media & settings without confirmation."
    ),
    FULL(
        3,
        "Stufe 3 · Voll",
        "Tier 3 · Full",
        "Stufe 3: Alle (Taint-Schutz)",
        "Tier 3: All (Taint Guard)",
        "Alle erlaubten Tools (inkl. Löschen, DND, Entwürfe) ohne Bestätigung — nur nach UNTRUSTED_DATA wird nachgefragt.",
        "All allowed tools (incl. delete, DND, drafts) without confirmation — prompts only after UNTRUSTED_DATA."
    ),
    UNRESTRICTED(
        4,
        "Stufe 4 · Autonom",
        "Tier 4 · Autonomous",
        "Stufe 4: Voll-Autonom",
        "Tier 4: Autonomous",
        "Alle erlaubten Tools komplett ohne Nutzerbestätigung — auch nach UNTRUSTED_DATA (für Testläufe).",
        "All allowed tools run with zero confirmation prompts — even after UNTRUSTED_DATA (ideal for test suites)."
    );

    fun autoApproves(actionTier: ActionTier, tainted: Boolean): Boolean {
        if (actionTier == ActionTier.READ_ONLY) return true
        if (tainted && this != UNRESTRICTED) return false
        return actionTier.level <= level
    }

    companion object {
        fun fromHitlMode(mode: HitlMode): ApprovalTier =
            if (mode == HitlMode.AUTO) FULL else STRICT
    }
}

data class PolicyVerdict(
    val allowed: Boolean,
    val requiresConfirmation: Boolean,
    val decisionCode: String,
    val reason: String = "",
    val taintedOverride: Boolean = false,
    val sanitizedArgs: Map<String, Any>? = null,
    val actionTier: ActionTier = ActionTier.LOCAL_DATA,
    val requiresDoubleConfirmation: Boolean = false,
    val requireBiometric: Boolean = false
)

/**
 * Deterministic multi-tier safety policy engine enforcing permissions, parameter bounds,
 * offline-first toggle, configurable approval tiers (0–4), and taint-tracking privilege drop outside the LLM.
 */
class PolicyEngine(
    @Volatile var offlineOnly: Boolean = true,
    hitlMode: HitlMode = HitlMode.CONFIRM,
    approvalTier: ApprovalTier? = null,
    @Volatile var allowMediaDelete: Boolean = false
) {
    @Volatile
    var approvalTier: ApprovalTier = approvalTier ?: ApprovalTier.fromHitlMode(hitlMode)

    var hitlMode: HitlMode
        get() = if (approvalTier == ApprovalTier.STRICT) HitlMode.CONFIRM else HitlMode.AUTO
        set(value) {
            approvalTier = ApprovalTier.fromHitlMode(value)
        }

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
        val tier = spec.effectiveActionTier()
        if (spec.permission == PermissionLevel.FORBIDDEN) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "FORBIDDEN",
                reason = I18n.t(lang, "policy_forbidden", "tool" to toolName, "reason" to "explicitly denied"),
                actionTier = tier
            )
        }
        if (offlineOnly && spec.requiresNetwork) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "OFFLINE_BLOCKED",
                reason = I18n.t(lang, "policy_offline", "tool" to toolName),
                actionTier = tier
            )
        }

        val (ok, cleanArgs, err) = validateArgs(spec, args)
        if (!ok) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "INVALID_ARGS",
                reason = I18n.t(lang, "policy_invalid_args", "tool" to toolName, "reason" to err),
                actionTier = tier
            )
        }

        // 5-Layer Media-Delete Safety Barrier (immune to ApprovalTier 3 & 4)
        if (spec.isMediaDestructive && !allowMediaDelete) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "FORBIDDEN_MEDIA_PROTECTED",
                reason = if (lang == "en") "Media deletion is locked by default. Enable 'Allow media trash requests' in System → Security first."
                else "Medien-Löschschutz aktiv: Löschen/Papierkorb für Fotos & Videos ist gesperrt. Aktiviere zuerst 'Medien-Papierkorb-Anfragen erlauben' unter System → Sicherheit.",
                actionTier = tier
            )
        }

        if (spec.isMediaDestructive && tainted) {
            return PolicyVerdict(
                allowed = false,
                requiresConfirmation = false,
                decisionCode = "DENIED_TAINTED_DESTRUCTIVE",
                reason = if (lang == "en") "Hard security block: media deletion is forbidden while UNTRUSTED_DATA (e.g. image/doc/notification content) is in context."
                else "Sicherheitsbarriere: Medien-Löschung ist nach UNTRUSTED_DATA (z. B. Bildinhalt/Dokument/Benachrichtigung) strikt blockiert.",
                taintedOverride = true,
                actionTier = tier
            )
        }

        if (spec.neverAutoApprove) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = true,
                decisionCode = "HITL_DESTRUCTIVE_GUARD",
                reason = if (lang == "en") "Protected destructive action: always requires explicit confirmation, typed phrase, biometric check & OS dialog."
                else "Geschützte Löschaktion: erfordert immer Bestätigung, Bestätigungswort, Biometrie & Android-Papierkorb-Dialog.",
                sanitizedArgs = cleanArgs,
                actionTier = tier,
                requiresDoubleConfirmation = spec.requiresDoubleConfirmation,
                requireBiometric = spec.requireBiometric
            )
        }

        if (spec.permission == PermissionLevel.READ_ONLY) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = false,
                decisionCode = "ALLOW_READ_ONLY",
                sanitizedArgs = cleanArgs,
                actionTier = ActionTier.READ_ONLY
            )
        }

        // Taint-tracking privilege drop: force approval when untrusted data is in context (unless UNRESTRICTED)
        if (tainted && approvalTier != ApprovalTier.UNRESTRICTED) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = true,
                decisionCode = "HITL_TAINTED",
                reason = I18n.t(lang, "policy_taint_warning"),
                taintedOverride = true,
                sanitizedArgs = cleanArgs,
                actionTier = tier
            )
        }

        if (tier.level <= approvalTier.level) {
            return PolicyVerdict(
                allowed = true,
                requiresConfirmation = false,
                decisionCode = if (tainted) "ALLOW_UNRESTRICTED_TAINTED" else "ALLOW_TIER_${approvalTier.level}",
                sanitizedArgs = cleanArgs,
                actionTier = tier
            )
        }

        return PolicyVerdict(
            allowed = true,
            requiresConfirmation = true,
            decisionCode = if (approvalTier == ApprovalTier.STRICT) "HITL_REQUIRED" else "HITL_TIER_REQUIRED",
            sanitizedArgs = cleanArgs,
            actionTier = tier
        )
    }
}
