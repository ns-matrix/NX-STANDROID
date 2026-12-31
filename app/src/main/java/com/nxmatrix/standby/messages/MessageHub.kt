package com.nxmatrix.standby.messages

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.mutableStateListOf

data class Message(
    val id: Int,
    val chatKey: String,
    val sender: String,
    val text: String,
    val replyIntent: PendingIntent?,
    val replyInput: RemoteInput?,
) {
    val canReply get() = replyIntent != null && replyInput != null
}

/** Recent WhatsApp messages, kept in memory only. Use from the main thread. */
object MessageHub {
    val messages = mutableStateListOf<Message>()
    private var nextId = 1

    fun add(
        chatKey: String,
        sender: String,
        text: String,
        replyIntent: PendingIntent?,
        replyInput: RemoteInput?,
    ): Message {
        val message = Message(nextId++, chatKey, sender, text, replyIntent, replyInput)
        messages.add(0, message)
        while (messages.size > 10) messages.removeAt(messages.lastIndex)
        return message
    }

    fun find(id: Int): Message? = messages.firstOrNull { it.id == id }

    /** Sends through the reply action of WhatsApp's own notification. */
    fun reply(context: Context, message: Message, text: String): Boolean {
        val intent = message.replyIntent ?: return false
        val input = message.replyInput ?: return false
        if (text.isBlank()) return false
        val fill = Intent()
        val results = Bundle().apply { putCharSequence(input.resultKey, text) }
        RemoteInput.addResultsToIntent(arrayOf(input), fill, results)
        return try {
            intent.send(context, 0, fill)
            true
        } catch (e: PendingIntent.CanceledException) {
            false
        }
    }
}
