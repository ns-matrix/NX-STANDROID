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

    private val reply = Regex("""(?:reply to|whatsapp|send (?:a )?(?:whatsapp )?message to|send to)\s+(.+?)(?:\s*[:,]\s*|\s+saying\s+)(.+)""", RegexOption.IGNORE_CASE)

    fun dictation(text: String): Pair<String, String>? {
        val match = reply.matchEntire(text.trim()) ?: return null
        return match.groupValues[1].trim() to match.groupValues[2].trim()
    }

    fun wakeCommand(words: String, phrase: String): String? {
        if (key(phrase).length < 3) return null
        val parts = phrase.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) }
        val start = Regex("^$parts(?=[\\s,.:!?]|$)", RegexOption.IGNORE_CASE)
            .find(words.trim()) ?: return null
        return words.trim().drop(start.value.length).trimStart(' ', ',', '.', ':', '!', '?')
    }

    fun page(words: String, current: Int, pages: List<String>): String? {
        val command = key(words)
        return when (command) {
            "next page", "next tab", "swipe left" -> pages[(current + 1) % pages.size]
            "previous page", "previous tab", "swipe right" -> pages[(current + pages.size - 1) % pages.size]
            else -> when (val name = command.replaceFirst(Regex("^(show|open|go to|switch to|go) (my )?"), "")) {
                "tasks", "to do", "todo", "reminders", "notes" -> "board"
                "chats", "whatsapp", "chat" -> "messages"
                else -> name.takeIf { it in pages }
            }
        }
    }

    fun voiceApproval(words: String) = key(words) == "confirm send"

    fun confirm(text: String) = text.trim().trimEnd('.', '!').lowercase() in
        setOf("send", "send it", "confirm send")

    fun approveCall(words: String) = key(words) == "confirm call"

    fun call(words: String): Pair<String, String>? {
        val match = Regex("""(?:(?:make a )?(?:whatsapp )?(audio|video) call(?: to)?|whatsapp call|call) (.+)""",
            RegexOption.IGNORE_CASE).matchEntire(words.trim().trimEnd('.', '!')) ?: return null
        val mode = match.groupValues[1].lowercase().ifEmpty {
            if (words.startsWith("whatsapp", true)) "audio" else "phone"
        }
        return match.groupValues[2] to mode
    }
}
