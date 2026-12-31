package com.nxmatrix.standby.logic

import java.net.URLEncoder

enum class Mood { NEUTRAL, HAPPY, SAD, SURPRISED, SLEEPY, LOVE }

object Record {
    /** Check-in interval in minutes: 0 is off, otherwise 15 to 1440. */
    fun interval(value: String): Int? {
        val minutes = value.trim().ifEmpty { "0" }.toIntOrNull() ?: return null
        return if (minutes <= 0) 0 else minutes.coerceIn(15, 1440)
    }

    /** First check-in time after [now], skipping any that were missed. */
    fun nextDue(due: Long, everyMinutes: Int, now: Long): Long {
        val step = everyMinutes * 60_000L
        if (step <= 0 || due > now) return due
        return due + ((now - due) / step + 1) * step
    }

    /** One bullet of the day record. */
    fun line(time: String, text: String): String =
        "- $time ${text.replace(Regex("\\s+"), " ").trim()}"

    fun searchUrl(query: String): String =
        "https://www.google.com/search?q=" + URLEncoder.encode(query.trim(), "UTF-8")

    fun mood(name: String): Mood? =
        Mood.entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    private val task = Regex(
        """add (?:a )?task:?\s+(.+?)(?:\s+every\s+(\d+)\s*(minutes?|hours?))?""",
        RegexOption.IGNORE_CASE,
    )

    /** "add task call Ravi every 2 hours" gives the text and interval, without needing AI. */
    fun taskCommand(input: String): Pair<String, Int>? {
        val match = task.matchEntire(input.trim()) ?: return null
        val (text, amount, unit) = match.destructured
        val minutes = (amount.toIntOrNull() ?: 0) *
            if (unit.startsWith("h", ignoreCase = true)) 60 else 1
        return text to (interval(minutes.toString()) ?: 0)
    }

    fun searchCommand(input: String): String? =
        input.trim().takeIf { it.startsWith("search ", ignoreCase = true) }
            ?.drop("search ".length)?.trim()?.ifEmpty { null }
}
