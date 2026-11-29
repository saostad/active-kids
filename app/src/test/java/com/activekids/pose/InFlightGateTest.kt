package com.activekids.pose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InFlightGateTest {
    @Test
    fun gateBlocksWhileFrameInFlightAndClearsOnMatchingCompletion() {
        val gate = InFlightGate(timeoutMs = 350L)
        assertFalse(gate.isBusy(1000L))

        gate.markStarted(1000L)
        assertTrue(gate.isBusy(1016L))
        assertTrue(gate.isBusy(1349L))

        // Late completion from an older timestamp must not clear a newer active request.
        gate.markFinished(950L)
        assertTrue(gate.isBusy(1050L))

        // Matching timestamp frees the gate immediately.
        gate.markFinished(1000L)
        assertFalse(gate.isBusy(1050L))
    }

    @Test
    fun gateAutoRecoversAfterTimeoutAndOnReset() {
        val gate = InFlightGate(timeoutMs = 350L)
        gate.markStarted(2000L)
        assertTrue(gate.isBusy(2200L))

        // Never freeze forever if a frame callback is dropped by the native runtime.
        assertFalse(gate.isBusy(2350L))

        gate.markStarted(3000L)
        assertTrue(gate.isBusy(3050L))
        gate.reset()
        assertFalse(gate.isBusy(3050L))
    }
}
