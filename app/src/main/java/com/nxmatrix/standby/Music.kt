package com.nxmatrix.standby

import android.content.Context
import android.media.*
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlin.concurrent.thread

class Music(private val context: Context, private val status: (String) -> Unit) {
    private var player: MediaPlayer? = null
    private var ready = false
    private var tracks = emptyList<Pair<String, Uri>>()
    private var index = 0
    private var generation = 0
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                control("pause", "")
        }.build()

    fun stop() {
        ready = false
        generation++
        player?.release()
        player = null
        audio.abandonAudioFocusRequest(focus)
    }

    fun control(action: String, query: String): String {
        val current = player
        when (action) {
            "pause" -> {
                if (!ready || current == null) stop() else {
                    current.pause()
                    audio.abandonAudioFocusRequest(focus)
                }
                return "Paused"
            }
            "stop" -> { stop(); return "Music stopped" }
            "next", "previous" -> if (tracks.isNotEmpty()) {
                index = (index + tracks.size + (if (action == "next") 1 else -1)) % tracks.size
                return start()
            }
            "play", "resume" -> if (query.isBlank() && tracks.isNotEmpty()) {
                if (current != null) {
                    if (!ready || current.isPlaying) return "Already playing or loading"
                    if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return "Audio is busy"
                    current.start()
                    return "Resumed"
                }
                return start()
            }
            else -> return "Unknown playback command"
        }
        val folder = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("folder", null)
            ?: return "Choose a music folder in Settings"
        stop()
        val token = generation
        thread {
            val files = runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(folder))!!.listFiles()
                    .filter { it.type?.startsWith("audio/") == true && it.name.orEmpty().contains(query, true) }
                    .map { it.name.orEmpty() to it.uri }.sortedBy { it.first }
            }.getOrNull()
            context.mainExecutorCompat {
                if (token == generation) {
                    tracks = files.orEmpty()
                    index = 0
                    status(if (tracks.isEmpty()) "No matching tracks. Check folder access." else start())
                }
            }
        }
        return "Looking for music"
    }

    private fun Context.mainExecutorCompat(block: () -> Unit) {
        android.os.Handler(mainLooper).post { block() }
    }

    private fun start(): String {
        stop()
        val (name, uri) = tracks[index]
        val next = MediaPlayer()
        player = next
        return runCatching {
            next.setDataSource(context, uri)
            next.setOnPreparedListener {
                if (player === it) {
                    if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        ready = true
                        it.start()
                        status("Playing $name")
                    } else { stop(); status("Audio is busy") }
                }
            }
            next.setOnCompletionListener { if (player === it) control("next", "") }
            next.setOnErrorListener { p, _, _ ->
                if (player === p) { stop(); status("Cannot play $name") }
                true
            }
            next.prepareAsync()
            "Opening $name"
        }.getOrElse { stop(); "Unable to open track" }
    }
}
