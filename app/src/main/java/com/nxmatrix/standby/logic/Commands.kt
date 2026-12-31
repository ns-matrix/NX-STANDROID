package com.nxmatrix.standby.logic

import java.time.LocalTime

object Commands {
    fun alarm(value: String): LocalTime? =
        runCatching { LocalTime.parse(value.takeIf { it.length == 5 } ?: return null) }.getOrNull()

    private val decorations = Regex("[^\\p{L}\\p{M}\\p{N}]+")
    private fun key(value: String) = decorations.replace(value.lowercase(), " ").trim()

    fun <T> unique(items: List<T>, name: String, label: (T) -> String): T? {
        val wanted = key(name)
        if (wanted.isEmpty()) return null
        return items.singleOrNull { key(label(it)) == wanted }
    }

    private val reply = Regex("""(?:reply to|whatsapp)\s+(.+?)(?:\s*[:,]\s*|\s+saying\s+)(.+)""", RegexOption.IGNORE_CASE)

    fun dictation(text: String): Pair<String, String>? {
        val match = reply.matchEntire(text.trim()) ?: return null
        return match.groupValues[1].trim() to match.groupValues[2].trim()
    }

    fun confirm(text: String) = text.trim().trimEnd('.', '!').lowercase() in
        setOf("send", "send it", "confirm send")
}
