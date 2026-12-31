package com.nxmatrix.standby.logic

import org.junit.Assert.*
import org.junit.Test

class ActivityTest {
    @Test fun walkingNeedsAlternation() {
        val movement = Movement()
        assertFalse(movement.walking(100, .3f))
        assertFalse(movement.walking(400, .3f))
        assertFalse(movement.walking(700, -.3f))
        assertFalse(movement.walking(1000, .3f))
        assertTrue(movement.walking(1300, -.3f))
        assertFalse(movement.walking(1700, null))
        assertFalse(movement.walking(4000, .3f))
    }

    @Test fun browserCommandsAreScoped() {
        assertEquals(WebAction.BOTTOM, WebAction.parse("Scroll to the bottom"))
        assertEquals(WebAction.DOWN, WebAction.parse("Scroll the page down"))
        assertEquals(WebAction.AUTO, WebAction.parse("Start scrolling"))
        assertEquals(WebAction.STOP, WebAction.parse("Stop scrolling."))
        assertNull(WebAction.parse("Send a message to Priya saying scroll down"))
    }

    @Test fun smallWave() {
        val detector = Wave()
        assertFalse(detector.sample(100, 1, 0f))
        assertFalse(detector.sample(300, 1, .36f))
        assertFalse(detector.sample(500, 1, .01f))
        assertTrue(detector.sample(700, 1, .38f))
    }
}
