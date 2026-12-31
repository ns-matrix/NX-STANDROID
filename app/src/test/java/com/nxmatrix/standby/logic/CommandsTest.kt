package com.nxmatrix.standby.logic

import org.junit.Assert.*
import org.junit.Test

class CommandsTest {
    @Test fun exactOnly() {
        val chats = listOf("Priya 💜", "Priya Singh")
        assertEquals(chats.first(), Commands.unique(chats, "priya") { it })
        assertNull(Commands.unique(chats, "Pri") { it })
        assertNull(Commands.unique(chats + "Priya", "Priya") { it })
        assertNull(Commands.unique(chats, "") { it })
    }

    @Test fun verbatim() {
        assertEquals("Anil Kumar" to "Call at 6:30, please!",
            Commands.dictation("Reply to Anil Kumar saying Call at 6:30, please!"))
        assertNull(Commands.dictation("Reply to Anil"))
        assertFalse(Commands.confirm("don't send"))
        assertTrue(Commands.confirm("Send it!"))
    }

    @Test fun clock() {
        assertNull(Commands.alarm("24:00"))
        assertNull(Commands.alarm("12:60"))
        assertEquals(5, Commands.alarm("00:05")!!.minute)
    }
}
