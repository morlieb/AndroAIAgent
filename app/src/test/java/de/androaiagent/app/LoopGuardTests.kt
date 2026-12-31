package de.androaiagent.app

import de.androaiagent.app.core.agent.LoopGuard
import org.junit.Assert.*
import org.junit.Test

class LoopGuardTests {

    @Test
    fun ordinaryToolsBlockedOnRepeat() {
        assertEquals(
            LoopGuard.Decision.BLOCK_DUPLICATE,
            LoopGuard.decide("list_todos", isStateObservation = false, lastAction = null, consecutiveObservations = 0, seen = true, failCount = 0)
        )
        assertEquals(
            LoopGuard.Decision.ALLOW,
            LoopGuard.decide("list_todos", isStateObservation = false, lastAction = null, consecutiveObservations = 0, seen = false, failCount = 0)
        )
    }

    @Test
    fun screenSeeAllowedAfterAction() {
        // The exact screenshot scenario: screen_see → swipe → screen_see → tap → screen_see
        assertEquals(
            LoopGuard.Decision.ALLOW,
            LoopGuard.decide("screen_see", isStateObservation = true, lastAction = "screen_swipe", consecutiveObservations = 0, seen = true, failCount = 0)
        )
        assertEquals(
            LoopGuard.Decision.ALLOW,
            LoopGuard.decide("screen_see", isStateObservation = true, lastAction = "screen_tap", consecutiveObservations = 0, seen = true, failCount = 0)
        )
        // Even after a read-only screenshot (no write in between), looking again is allowed
        // once a different action happened — only same-tool-twice-in-a-row is blocked.
        assertEquals(
            LoopGuard.Decision.ALLOW,
            LoopGuard.decide("screen_screenshot", isStateObservation = true, lastAction = "screen_see", consecutiveObservations = 1, seen = true, failCount = 0)
        )
    }

    @Test
    fun consecutiveSameObservationBlocked() {
        assertEquals(
            LoopGuard.Decision.BLOCK_CONSECUTIVE_OBSERVATION,
            LoopGuard.decide("screen_see", isStateObservation = true, lastAction = "screen_see", consecutiveObservations = 1, seen = true, failCount = 0)
        )
        assertEquals(
            LoopGuard.Decision.BLOCK_CONSECUTIVE_OBSERVATION,
            LoopGuard.decide("screen_screenshot", isStateObservation = true, lastAction = "screen_screenshot", consecutiveObservations = 3, seen = false, failCount = 0)
        )
    }

    @Test
    fun failureCapAppliesToObservationsToo() {
        assertEquals(
            LoopGuard.Decision.BLOCK_FAILED,
            LoopGuard.decide("screen_see", isStateObservation = true, lastAction = "screen_swipe", consecutiveObservations = 0, seen = false, failCount = 2)
        )
    }
}
