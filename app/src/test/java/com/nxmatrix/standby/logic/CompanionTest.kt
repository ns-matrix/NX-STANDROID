package com.nxmatrix.standby.logic

import org.junit.Assert.*
import org.junit.Test

class CompanionTest {
    @Test fun raisedHandNeedsTwoReversals() {
        val wave = Wave()
        assertFalse(wave.sample(0, 1, 1f))
        assertFalse(wave.sample(200, 1, 1.6f))
        assertFalse(wave.sample(400, 1, 1f))
        assertTrue(wave.sample(600, 1, 1.6f))
        assertFalse(wave.sample(800, 1, 1f))
    }

    @Test fun handChangesAndGapsReset() {
        val wave = Wave()
        assertFalse(wave.sample(0, 1, 0f))
        assertFalse(wave.sample(200, 1, 1f))
        assertFalse(wave.sample(400, 2, 0f))
        assertFalse(wave.sample(600, 2, 1f))
        assertFalse(wave.sample(1800, 2, 0f))
    }

    @Test fun separateCallConfirmation() {
        assertEquals("Priya" to "video", Commands.call("WhatsApp video call Priya"))
        assertEquals("Priya" to "audio", Commands.call("WhatsApp call Priya"))
        assertEquals("Priya" to "phone", Commands.call("Call Priya"))
        assertFalse(Commands.approveCall("Do not confirm call"))
        assertFalse(Commands.approveCall("Confirm send"))
        assertTrue(Commands.approveCall("Confirm call."))
    }
}
