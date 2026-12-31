package com.nxmatrix.standby.logic

import org.junit.Assert.*
import org.junit.Test

class WakeTest {
    @Test fun phraseRequiresBoundary() {
        assertNull(Commands.wakeCommand("say hey nova", "Hey Nova"))
        assertNull(Commands.wakeCommand("hey novak", "Hey Nova"))
        assertNull(Commands.wakeCommand("go", ""))
        assertEquals("", Commands.wakeCommand("hey nova!", "Hey Nova"))
        assertEquals("Open tasks", Commands.wakeCommand("Hey Nova, Open tasks", "hey nova"))
    }

    @Test fun voiceApprovalIsSeparate() {
        assertTrue(Commands.voiceApproval("Confirm send."))
        assertFalse(Commands.voiceApproval("Don't confirm send"))
        assertFalse(Commands.voiceApproval("send"))
        assertFalse(Commands.voiceApproval(""))
        assertEquals("Priya" to "See you at six",
            Commands.dictation("Send a WhatsApp message to Priya saying See you at six"))
    }

    @Test fun navigate() {
        val pages = listOf("home", "messages", "board")
        assertEquals("home", Commands.page("Next tab", 2, pages))
        assertEquals("board", Commands.page("Previous page", 0, pages))
        assertEquals("board", Commands.page("Show my reminders", 0, pages))
        assertNull(Commands.page("add a task", 0, pages))
    }
}
