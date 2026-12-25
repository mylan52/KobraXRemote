package fr.kobrax.remote

import org.junit.Assert.*
import org.junit.Test

class UpdateCheckGateTest {
    @Test fun startupAndRepeatedManualRequestsShareOneCheck() {
        val gate = UpdateCheckGate()
        assertTrue(gate.start(false))
        assertTrue(gate.inProgress)
        assertFalse(gate.start(true))
        assertFalse(gate.start(true))
        assertTrue(gate.finish())
        assertFalse(gate.inProgress)
    }

    @Test fun automaticChecksStaySilentAndResetForRetry() {
        val gate = UpdateCheckGate()
        assertTrue(gate.start(false))
        assertFalse(gate.start(false))
        assertFalse(gate.finish())
        assertTrue(gate.start(true))
        assertTrue(gate.finish())
        assertFalse(gate.inProgress)
    }

    @Test fun manualThenAutomaticKeepsVisibleFeedback() {
        val gate = UpdateCheckGate()
        assertTrue(gate.start(true))
        assertFalse(gate.start(false))
        assertTrue(gate.finish())
        assertFalse(gate.finish())
    }
}
