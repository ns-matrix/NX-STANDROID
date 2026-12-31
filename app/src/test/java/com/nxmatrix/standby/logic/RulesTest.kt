package com.nxmatrix.standby.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test
    fun onlyWhatsAppPackagesMatch() {
        assertTrue(Rules.isWhatsApp("com.whatsapp"))
        assertTrue(Rules.isWhatsApp("com.whatsapp.w4b"))
        assertFalse(Rules.isWhatsApp("org.telegram.messenger"))
    }

    @Test
    fun summariesAreSkippedButRealMessagesAreNot() {
        assertTrue(Rules.isSummaryText("2 new messages"))
        assertTrue(Rules.isSummaryText("5 messages from 2 chats"))
        assertFalse(Rules.isSummaryText("I sent you 2 new messages yesterday"))
    }

    @Test
    fun senderOnlyHidesTheMessage() {
        assertEquals("WhatsApp message from Asha", Rules.spokenText("Asha", "secret", true))
        assertEquals("WhatsApp message from Asha: hi", Rules.spokenText("Asha", "hi", false))
    }

    @Test
    fun landscapeDetection() {
        assertTrue(Rules.isLandscape(9.6f, 0.5f))
        assertTrue(Rules.isLandscape(-8f, 3f))
        assertFalse(Rules.isLandscape(0.2f, 9.7f))
        assertFalse(Rules.isLandscape(0.1f, 0.1f))
    }

    @Test
    fun levelOfSilenceAndFullScale() {
        assertEquals(0f, Rules.level(ByteArray(320)), 0.0001f)
        val loud = ByteArray(4) { if (it % 2 == 0) 0xFF.toByte() else 0x7F.toByte() }
        assertEquals(1f, Rules.level(loud), 0.0001f)
    }

    @Test
    fun recentKeysRejectsDuplicatesAndForgetsOldOnes() {
        val recent = RecentKeys(capacity = 2)
        assertTrue(recent.add("a"))
        assertFalse(recent.add("a"))
        assertTrue(recent.add("b"))
        assertTrue(recent.add("c"))
        assertTrue(recent.add("a"))
    }
}
