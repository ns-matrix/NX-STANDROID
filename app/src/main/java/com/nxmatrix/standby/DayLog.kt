package com.nxmatrix.standby

import android.content.Context
import com.nxmatrix.standby.logic.Record
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** One private text file per day, one bullet per event. */
object DayLog {
    private fun file(context: Context): File =
        File(File(context.filesDir, "days").apply { mkdirs() }, "${LocalDate.now()}.txt")

    fun add(context: Context, text: String) {
        val time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        runCatching { file(context).appendText(Record.line(time, text) + "\n") }
    }

    fun today(context: Context): String {
        val body = runCatching { file(context).readText().trim() }.getOrDefault("")
        return "Day record ${LocalDate.now()}\n" + body.ifEmpty { "- Nothing recorded yet" }
    }
}
