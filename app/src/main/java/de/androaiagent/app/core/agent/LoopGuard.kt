package de.androaiagent.app.core.agent

/**
 * Pure loop-guard decision for tool calls.
 *
 * Ordinary tools are blocked on exact repeats (same action + params), because
 * a second identical call cannot change the world. State-observation tools
 * (e.g. `screen_see`, `screen_screenshot`) are different: the screen state
 * changes after every tap/swipe, so re-looking after an action is the whole
 * point — blocking them on "already called" breaks legitimate agent work.
 * For observations only *consecutive* repeats (looking twice without acting
 * in between) are blocked, plus the failure-loop cap.
 */
object LoopGuard {
    enum class Decision {
        ALLOW,
        BLOCK_DUPLICATE,
        BLOCK_CONSECUTIVE_OBSERVATION,
        BLOCK_FAILED
    }

    fun decide(
        action: String,
        isStateObservation: Boolean,
        lastAction: String?,
        consecutiveObservations: Int,
        seen: Boolean,
        failCount: Int
    ): Decision {
        if (failCount >= 2) return Decision.BLOCK_FAILED
        if (isStateObservation) {
            return if (lastAction == action && consecutiveObservations >= 1) {
                Decision.BLOCK_CONSECUTIVE_OBSERVATION
            } else {
                Decision.ALLOW
            }
        }
        return if (seen) Decision.BLOCK_DUPLICATE else Decision.ALLOW
    }
}
