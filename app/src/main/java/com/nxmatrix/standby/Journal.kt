package com.nxmatrix.standby

import android.content.Context
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors

object Journal {
    private val io = Executors.newSingleThreadExecutor()
    private fun file(context: Context) = File(context.filesDir, "observations.txt")
    fun record(context: Context, event: String) {
        if (!Settings(context).journal) return
        val line = "${Instant.now()}  ${event.replace('\n', ' ').take(300)}\n"
        val log = file(context)
        io.execute {
            runCatching {
                if (log.length() > 256000) log.writeText(log.readText().takeLast(128000).substringAfter('\n'))
                log.appendText(line)
            }
        }
    }
    fun read(context: Context) = runCatching { file(context).readText().takeLast(8000) }.getOrDefault("")
    fun clear(context: Context) {
        val log = file(context)
        io.execute { log.delete() }
    }
}
