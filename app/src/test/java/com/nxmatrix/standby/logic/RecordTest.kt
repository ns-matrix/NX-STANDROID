package com.nxmatrix.standby.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordTest {
    @Test
    fun intervalsAreBounded() {
        assertEquals(0, Record.interval(""))
        assertEquals(15, Record.interval("5"))
        assertEquals(1440, Record.interval("9999"))
        assertNull(Record.interval("soon"))
    }

    @Test
    fun missedCheckInsAreSkipped() {
        assertEquals(1_000_000L, Record.nextDue(1_000_000L, 15, 0L))
        assertEquals(1_800_000L, Record.nextDue(0L, 15, 1_000_000L))
    }

    @Test
    fun recordLinesStayOnOneBullet() {
        assertEquals("- 09:05 Call the bank", Record.line("09:05", " Call\nthe   bank "))
    }

    @Test
    fun typedCommands() {
        assertEquals("call Ravi" to 120, Record.taskCommand("Add task call Ravi every 2 hours"))
        assertEquals("buy milk" to 0, Record.taskCommand("add a task: buy milk"))
        assertNull(Record.taskCommand("what is a task"))
        assertEquals("train times", Record.searchCommand("Search train times"))
        assertEquals("https://www.google.com/search?q=a+%26+b", Record.searchUrl("a & b"))
    }
}
