package fr.kobrax.remote

import org.junit.Assert.*
import org.junit.Test

class MonitorScopeTest {
    @Test fun connectionOrProfileChangeInvalidatesPreviousScope() {
        val scope = MonitorScope("http://homeassistant:80", "fixture", "A", "1")
        assertNotEquals(scope, scope.copy(host = "http://ha2:80"))
        assertNotEquals(scope, scope.copy(token = "other-fixture"))
        assertNotEquals(scope, scope.copy(profile = "B"))
        assertNotEquals(scope, scope.copy(generation = "2"))
        assertFalse(scope.toString().contains("fixture"))
    }

    @Test fun completionRequiresBaselineAndUnchangedConnection() {
        assertTrue(MonitorTransition.completed(true, true, true, true))
        assertFalse(MonitorTransition.completed(false, true, true, true))
        assertFalse(MonitorTransition.completed(true, true, true, false))
        assertFalse(MonitorTransition.completed(true, false, true, true))
        assertFalse(MonitorTransition.completed(true, true, false, true))
    }
    @Test fun ambiguousStatesNeverTriggerAutomaticCooldown() {
        assertTrue(MonitorTransition.eligibleForAutomaticCooldown("printing", "idle"))
        assertTrue(MonitorTransition.eligibleForAutomaticCooldown("paused", "print_completed"))
        assertFalse(MonitorTransition.eligibleForAutomaticCooldown("printing", "not_ready"))
        assertFalse(MonitorTransition.eligibleForAutomaticCooldown("printing", "incomplete"))
        assertFalse(MonitorTransition.eligibleForAutomaticCooldown("not_printing", "ready"))
        assertFalse(MonitorTransition.eligibleForAutomaticCooldown("unavailable", "ready"))
        assertFalse(MonitorTransition.knownFinished("unknown"))
    }
}
