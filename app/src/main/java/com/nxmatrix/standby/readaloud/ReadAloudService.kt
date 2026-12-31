package com.nxmatrix.standby.readaloud

import android.app.Notification
import android.app.RemoteInput
import android.media.AudioManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.nxmatrix.standby.Settings
import com.nxmatrix.standby.ai.Assistant
import com.nxmatrix.standby.audio.AudioDevices
import com.nxmatrix.standby.audio.Speaker
import com.nxmatrix.standby.live.GeminiLiveClient
import com.nxmatrix.standby.logic.AudioRoute
import com.nxmatrix.standby.logic.RecentKeys
import com.nxmatrix.standby.logic.Rules
import com.nxmatrix.standby.messages.CarNotifier
import com.nxmatrix.standby.messages.MessageHub

/** Collects new WhatsApp messages from notifications and optionally reads them aloud. */
class ReadAloudService : NotificationListenerService() {

    private var speaker: Speaker? = null
    private val recent = RecentKeys()

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(this)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        MessageHub.expire(sbn.key)
    }

    override fun onListenerDisconnected() {
        MessageHub.messages.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !Rules.isWhatsApp(sbn.packageName)) return
        val notification = sbn.notification
        val skip = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT
        if (notification.flags and skip != 0) return
        if (notification.category == Notification.CATEGORY_CALL) return

        val extras = notification.extras
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (Rules.isSummaryText(text)) return
        if (!recent.add("${sbn.key}|${notification.`when`}|$text")) return

        var replyAction: Notification.Action? = null
        var replyInput: RemoteInput? = null
        for (action in notification.actions.orEmpty()) {
            val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: continue
            replyAction = action
            replyInput = input
            break
        }
        val message = MessageHub.add(sbn.key, sender, text, replyAction?.actionIntent, replyInput)

        val settings = Settings(this)
        if (settings.androidAuto && message.canReply) {
            CarNotifier.show(this, message, null)
            if (settings.aiReady) {
                Assistant.draftReply(settings, message) { result ->
                    result.onSuccess { if (MessageHub.find(message.id) === message) CarNotifier.show(this, message, it) }
                }
            }
        }

        if (!settings.readAloud || GeminiLiveClient.sessionActive) return
        val route = settings.audioRoute
        val audio = getSystemService(AudioManager::class.java)
        // Bluetooth mode stays silent without a headset; Phone and Auto always speak.
        if (route == AudioRoute.BLUETOOTH && AudioDevices.bluetooth(audio) == null) return
        speaker?.say(Rules.spokenText(sender, text, settings.senderOnly), route)
    }

    override fun onDestroy() {
        speaker?.shutdown()
        speaker = null
        super.onDestroy()
    }
}
