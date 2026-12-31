package com.nxmatrix.standby.readaloud

import android.app.Notification
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.nxmatrix.standby.Settings
import com.nxmatrix.standby.live.GeminiLiveClient
import com.nxmatrix.standby.logic.RecentKeys
import com.nxmatrix.standby.logic.Rules
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Reads new WhatsApp messages aloud, only when Bluetooth audio is connected. */
class ReadAloudService : NotificationListenerService() {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val recent = RecentKeys()
    private val pending: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                if (engine.setLanguage(Locale.getDefault()) < TextToSpeech.LANG_AVAILABLE) {
                    engine.setLanguage(Locale.US)
                }
                engine.setAudioAttributes(attributes)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = finished(utteranceId)

                    override fun onStop(utteranceId: String?, interrupted: Boolean) =
                        finished(utteranceId)

                    @Deprecated("Required by the base class")
                    override fun onError(utteranceId: String?) = finished(utteranceId)
                })
                ttsReady = true
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !Rules.isWhatsApp(sbn.packageName)) return
        val settings = Settings(this)
        if (!settings.readAloud || !ttsReady || GeminiLiveClient.sessionActive) return
        if (!isBluetoothConnected()) return

        val notification = sbn.notification
        val skip = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT
        if (notification.flags and skip != 0) return
        if (notification.category == Notification.CATEGORY_CALL) return

        val extras = notification.extras
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val message = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (Rules.isSummaryText(message)) return
        if (!recent.add("${sbn.key}|${notification.`when`}|$message")) return

        val id = "wa-${System.nanoTime()}"
        pending.add(id)
        audio.requestAudioFocus(focus)
        val result = tts?.speak(
            Rules.spokenText(sender, message, settings.senderOnly),
            TextToSpeech.QUEUE_ADD,
            null,
            id,
        )
        if (result != TextToSpeech.SUCCESS) finished(id)
    }

    private fun finished(id: String?) {
        pending.remove(id)
        if (pending.isEmpty()) audio.abandonAudioFocusRequest(focus)
    }

    private fun isBluetoothConnected(): Boolean =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }

    override fun onDestroy() {
        tts?.shutdown()
        tts = null
        audio.abandonAudioFocusRequest(focus)
        super.onDestroy()
    }
}
