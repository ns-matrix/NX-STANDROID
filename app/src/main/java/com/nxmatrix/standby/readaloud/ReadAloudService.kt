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

    companion object {
        private var instance: ReadAloudService? = null
        private var active = false
        fun session(context: android.content.Context, enabled: Boolean) {
            if (enabled && active && instance != null) return
            active = enabled
            if (enabled) {
                if (instance != null) instance?.restore()
                else if (com.nxmatrix.standby.BuildConfig.READ_ALOUD) runCatching {
                    NotificationListenerService.requestRebind(android.content.ComponentName(context, ReadAloudService::class.java))
                }
            } else {
                instance?.release()
                runCatching { instance?.requestUnbind() }
                instance = null
                MessageHub.messages.clear()
            }
        }
    }

    private fun release() {
        speaker?.shutdown()
        speaker = null
    }

    override fun onListenerConnected() {
        if (!active) { requestUnbind(); return }
        instance = this
        restore()
    }

    private fun restore() {
        if (speaker == null) speaker = Speaker(this)
        // Rebuild reply actions after a process restart without replaying speech or AI requests.
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        MessageHub.messages.clear()
        active.filter { Rules.isWhatsApp(it.packageName) }.sortedBy { it.postTime }
            .forEach { collect(it, restoring = true) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (Rules.isWhatsApp(sbn.packageName)) MessageHub.expire(sbn.key)
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        release()
        MessageHub.messages.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (active && sbn != null && Rules.isWhatsApp(sbn.packageName)) collect(sbn, restoring = false)
    }

    private fun collect(sbn: StatusBarNotification, restoring: Boolean) {
        val previous = MessageHub.messages.firstOrNull { it.chatKey == sbn.key }
        MessageHub.expire(sbn.key)
        val notification = sbn.notification
        val skip = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT
        if (notification.flags and skip != 0) return
        if (notification.category == Notification.CATEGORY_CALL) return

        val extras = notification.extras
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (Rules.isSummaryText(text)) return
        val fresh = recent.add("${sbn.key}|${notification.`when`}|$text")

        var replyAction: Notification.Action? = null
        var replyInput: RemoteInput? = null
        for (action in notification.actions.orEmpty()) {
            val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: continue
            replyAction = action
            replyInput = input
            break
        }
        if (!fresh && previous != null && previous.sender == sender && previous.text == text &&
            previous.replyIntent == replyAction?.actionIntent && previous.replyInput?.resultKey == replyInput?.resultKey) {
            MessageHub.messages.add(0, previous)
            return
        }
        val message = MessageHub.add(sbn.key, sender, text, replyAction?.actionIntent, replyInput)

        if (restoring || !fresh) return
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
        MessageHub.messages.clear()
        speaker?.shutdown()
        speaker = null
        if (instance === this) instance = null
        super.onDestroy()
    }
}
