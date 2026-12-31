package com.nxmatrix.standby.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.nxmatrix.standby.logic.AudioRoute
import java.io.File
import java.util.Locale

/**
 * Text to speech with a selectable output. Speech is rendered to a file and played
 * with MediaPlayer, because TextToSpeech alone cannot choose a device.
 * Use from the main thread.
 */
class Speaker(context: Context, private val playing: (Boolean) -> Unit = {}) {
    companion object {
        // Includes notification read-aloud from the other Speaker instance.
        val activePlayers = androidx.compose.runtime.mutableIntStateOf(0)
    }

    private var audible = false
    private fun updatePlayback(value: Boolean) {
        if (audible == value) return
        audible = value
        activePlayers.intValue += if (value) 1 else -1
        playing(value)
    }

    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Pair<File, AudioRoute>>()
    private val routes = mutableMapOf<String, Pair<File, AudioRoute>>()
    private var player: MediaPlayer? = null
    private var currentFile: File? = null
    private val callbacks = mutableMapOf<String, () -> Unit>()
    private var ready = false
    private var waiting: Pair<String, AudioRoute>? = null
    private var tts: TextToSpeech? = null

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()

    init {
        tts = TextToSpeech(app) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                if (engine.setLanguage(Locale.getDefault()) < TextToSpeech.LANG_AVAILABLE) {
                    engine.setLanguage(Locale.US)
                }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        main.post {
                            routes.remove(utteranceId)?.let { queue.addLast(it) }
                            playNext()
                        }
                    }

                    @Deprecated("Required by the base class")
                    override fun onError(utteranceId: String?) {
                        main.post { routes.remove(utteranceId)?.first?.delete() }
                    }
                })
                ready = true
                waiting?.let { say(it.first, it.second) }
                waiting = null
            }
        }
    }

    fun say(text: String, route: AudioRoute, after: (() -> Unit)? = null) {
        if (route == AudioRoute.BLUETOOTH && AudioDevices.bluetooth(audio) == null) return
        if (!ready) {
            if (after == null) waiting = text to route
            return
        }
        val id = "say-${System.nanoTime()}"
        val file = File(app.cacheDir, "$id.wav")
        if (after != null) callbacks[file.name] = after
        routes[id] = file to route
        if (tts?.synthesizeToFile(text, null, file, id) != TextToSpeech.SUCCESS) {
            routes.remove(id)
        }
    }

    private fun playNext() {
        if (player != null) return
        val (file, route) = queue.removeFirstOrNull() ?: run {
            audio.abandonAudioFocusRequest(focus)
            return
        }
        val next = MediaPlayer()
        player = next
        currentFile = file
        fun done() {
            if (player !== next) return
            updatePlayback(false)
            currentFile = null
            next.release()
            file.delete()
            player = null
            playNext()
        }
        try {
            if (route == AudioRoute.BLUETOOTH && AudioDevices.bluetooth(audio) == null) {
                done()
                return
            }
            next.setAudioAttributes(attributes)
            next.setDataSource(file.path)
            next.setOnCompletionListener {
                val callback = callbacks.remove(file.name)
                done()
                callback?.invoke()
            }
            next.setOnErrorListener { _, _, _ ->
                done()
                true
            }
            next.prepare()
            if (Build.VERSION.SDK_INT >= 28) {
                next.preferredDevice = AudioDevices.preferred(audio, route)
            }
            audio.requestAudioFocus(focus)
            next.start()
            updatePlayback(true)
        } catch (e: Exception) {
            done()
        }
    }

    fun stop() {
        tts?.stop()
        updatePlayback(false)
        currentFile?.delete()
        currentFile = null
        player?.release()
        player = null
        waiting = null
        routes.values.forEach { it.first.delete() }
        callbacks.clear()
        routes.clear()
        queue.forEach { it.first.delete() }
        queue.clear()
        audio.abandonAudioFocusRequest(focus)
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
        audio.abandonAudioFocusRequest(focus)
    }
}
