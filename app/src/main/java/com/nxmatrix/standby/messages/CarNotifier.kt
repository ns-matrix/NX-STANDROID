package com.nxmatrix.standby.messages

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.nxmatrix.standby.R
import com.nxmatrix.standby.logic.Helpers

/**
 * Mirrors a message as a messaging notification that Android Auto can read
 * and answer by voice.
 */
object CarNotifier {
    private const val CHANNEL = "car_messages"
    private const val KEY_REPLY = "reply"
    private const val EXTRA_ID = "messageId"
    private const val EXTRA_SUGGESTION = "suggestion"
    private const val ACTION_REPLY = "com.nxmatrix.standby.CAR_REPLY"
    private const val ACTION_READ = "com.nxmatrix.standby.CAR_READ"
    private const val BASE_ID = 100

    fun show(context: Context, message: Message, suggestion: String?) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Car messages", NotificationManager.IMPORTANCE_HIGH),
        )
        val sender = Person.Builder().setName(message.sender).build()
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build())
            .addMessage(message.text, System.currentTimeMillis(), sender)
        if (suggestion != null) {
            style.addMessage(
                "Suggested reply: $suggestion. Reply 'send it' to use it.",
                System.currentTimeMillis(),
                sender,
            )
        }

        // RemoteInput results require a mutable PendingIntent.
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        fun broadcast(action: String, flags: Int) = PendingIntent.getBroadcast(
            context,
            message.id,
            Intent(context, CarReplyReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_ID, message.id)
                .putExtra(EXTRA_SUGGESTION, suggestion),
            flags or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val reply = NotificationCompat.Action.Builder(
            R.drawable.ic_standby, "Reply", broadcast(ACTION_REPLY, mutable),
        )
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Reply").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
        val read = NotificationCompat.Action.Builder(
            R.drawable.ic_standby, "Mark as read",
            broadcast(ACTION_READ, PendingIntent.FLAG_IMMUTABLE),
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_standby)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true)
            .addInvisibleAction(reply)
            .addInvisibleAction(read)
        try {
            manager.notify(BASE_ID + message.id % 10, builder.build())
        } catch (e: SecurityException) {
            // Notification permission was withdrawn.
        }
    }

    fun handle(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        NotificationManagerCompat.from(context).cancel(BASE_ID + id % 10)
        if (intent.action != ACTION_REPLY) return
        var text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_REPLY)?.toString() ?: return
        val suggestion = intent.getStringExtra(EXTRA_SUGGESTION)
        if (suggestion != null && Helpers.meansSendSuggestion(text)) text = suggestion
        val message = MessageHub.find(id)
        val sent = message != null && MessageHub.reply(context, message, text)
        if (sent) {
            com.nxmatrix.standby.DayLog.add(context, "Replied to ${message?.sender} on WhatsApp")
        } else {
            Toast.makeText(context, "Reply could not be sent", Toast.LENGTH_LONG).show()
        }
    }
}

class CarReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = CarNotifier.handle(context, intent)
}
