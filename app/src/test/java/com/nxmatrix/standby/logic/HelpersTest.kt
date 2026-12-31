package com.nxmatrix.standby.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpersTest {
    @Test
    fun gazeFollowsTheUser() {
        assertEquals(Gaze(0f, 0f), Helpers.gaze(320f, 240f, 640, 480))
        // Face on the image's left is the user on the screen's right.
        assertTrue(Helpers.gaze(100f, 240f, 640, 480).x > 0f)
        assertEquals(1f, Helpers.gaze(0f, 480f, 640, 480).y, 0.001f)
    }

    @Test
    fun onlyHttpsPagesAreAllowed() {
        assertEquals("https://example.com", Helpers.webUrl(" example.com "))
        assertEquals("https://a.in/x", Helpers.webUrl("https://a.in/x"))
        assertNull(Helpers.webUrl("http://example.com"))
        assertNull(Helpers.webUrl("file:///sdcard/a"))
        assertNull(Helpers.webUrl("javascript:alert(1)"))
    }

    @Test
    fun chatUrlHandlesBothForms() {
        val full = "https://api.openai.com/v1/chat/completions"
        assertEquals(full, Helpers.chatUrl("https://api.openai.com/v1/"))
        assertEquals(full, Helpers.chatUrl(full))
    }

    @Test
    fun sendSuggestionPhrases() {
        assertTrue(Helpers.meansSendSuggestion("Send it."))
        assertFalse(Helpers.meansSendSuggestion("send it tomorrow"))
    }

    @Test
    fun audioRouteCycles() {
        assertEquals(AudioRoute.AUTO, AudioRoute.PHONE.next())
    }
}
