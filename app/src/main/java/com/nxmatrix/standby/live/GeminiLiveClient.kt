package com.nxmatrix.standby.live

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.nxmatrix.standby.logic.Rules
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

enum class AiEyeState { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * One voice conversation with the Gemini Live API. Create a new instance per session.
 * Half-duplex: the microphone is not sent while Gemini is speaking, to avoid echo.
 * Callbacks arrive on the main thread.
 */
class GeminiLiveClient(
    private val apiKey: String,
    private val model: String,
    private val onState: (AiEyeState) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onEnded: (error: String?) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val playback = LinkedBlockingQueue<ByteArray>()
    private var socket: WebSocket? = null

    @Volatile private var running = false
    @Volatile private var speaking = false

    fun start() {
        running = true
        sessionActive = true
        emit(AiEyeState.THINKING)
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("x-goog-api-key", apiKey)
            .build()
        socket = http.newWebSocket(request, listener)
    }

    /** Must be called on the main thread. */
    fun stop() = finish(null)

    private fun finish(error: String?) {
        // Called from several threads; only the first caller wins.
        synchronized(this) {
            if (!running) return
            running = false
        }
        sessionActive = false
        socket?.close(1000, null)
        playback.clear()
        http.dispatcher.executorService.shutdown()
        main.post {
            onLevel(0f)
            onState(AiEyeState.IDLE)
            onEnded(error)
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val setup = JSONObject()
                .put("model", "models/$model")
                .put(
                    "generationConfig",
                    JSONObject().put("responseModalities", JSONArray().put("AUDIO")),
                )
            webSocket.send(JSONObject().put("setup", setup).toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(text)

        // The server may send its JSON in binary frames.
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            finish(reason.ifBlank { "Connection closed ($code)" })
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            finish(response?.let { "HTTP ${it.code}" } ?: t.message ?: "Connection failed")
        }
    }

    private fun handle(raw: String) {
        if (!running) return
        try {
            val message = JSONObject(raw)
            if (message.has("setupComplete")) {
                emit(AiEyeState.LISTENING)
                thread(name = "live-mic") { capture() }
                thread(name = "live-speaker") { play() }
                return
            }
            val content = message.optJSONObject("serverContent") ?: return
            if (content.optBoolean("interrupted")) {
                playback.clear()
                playback.offer(TURN_END)
            }
            val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts") ?: JSONArray()
            for (i in 0 until parts.length()) {
                val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data")
                if (!data.isNullOrEmpty()) {
                    speaking = true
                    playback.offer(Base64.decode(data, Base64.DEFAULT))
                }
            }
            if (content.optBoolean("turnComplete")) playback.offer(TURN_END)
        } catch (e: Exception) {
            finish("Unexpected reply: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission") // The caller checks RECORD_AUDIO before start().
    private fun capture() {
        var recorder: AudioRecord? = null
        try {
            val format = AudioFormat.ENCODING_PCM_16BIT
            val channel = AudioFormat.CHANNEL_IN_MONO
            val size = maxOf(AudioRecord.getMinBufferSize(INPUT_RATE, channel, format), 6400)
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, INPUT_RATE, channel, format, size,
            )
            recorder.startRecording()
            val buffer = ByteArray(3200) // 100 ms
            while (running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read < 0) error("Microphone read failed ($read)")
                if (read == 0 || speaking) continue
                level(Rules.level(buffer, read))
                val audio = JSONObject()
                    .put("mimeType", "audio/pcm;rate=$INPUT_RATE")
                    .put("data", Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP))
                socket?.send(
                    JSONObject().put("realtimeInput", JSONObject().put("audio", audio)).toString(),
                )
            }
        } catch (e: Exception) {
            finish("Microphone error: ${e.message}")
        } finally {
            recorder?.release()
        }
    }

    private fun play() {
        var track: AudioTrack? = null
        try {
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val channel = AudioFormat.CHANNEL_OUT_MONO
            val size = maxOf(AudioTrack.getMinBufferSize(OUTPUT_RATE, channel, encoding), 9600)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(OUTPUT_RATE)
                        .setEncoding(encoding)
                        .setChannelMask(channel)
                        .build(),
                )
                .setBufferSizeInBytes(size)
                .build()
            track.play()
            var wasSpeaking = false
            var idleMs = 0L
            while (running) {
                val chunk = playback.poll(POLL_MS, TimeUnit.MILLISECONDS)
                if (chunk != null && chunk !== TURN_END) {
                    if (!wasSpeaking) emit(AiEyeState.SPEAKING)
                    wasSpeaking = true
                    speaking = true
                    idleMs = 0
                    level(Rules.level(chunk))
                    track.write(chunk, 0, chunk.size)
                    continue
                }
                if (!wasSpeaking) {
                    if (chunk === TURN_END) speaking = false
                    continue
                }
                if (chunk == null) idleMs += POLL_MS
                // A pause mid-reply must not reopen the mic; the timeout is only a fallback.
                if (chunk === TURN_END || idleMs >= STALL_MS) {
                    Thread.sleep(DRAIN_MS)
                    if (playback.peek()?.let { it !== TURN_END } == true) continue
                    wasSpeaking = false
                    speaking = false
                    level(0f)
                    emit(AiEyeState.LISTENING)
                }
            }
        } catch (e: Exception) {
            finish("Speaker error: ${e.message}")
        } finally {
            track?.release()
        }
    }

    private fun emit(state: AiEyeState) {
        main.post { if (running) onState(state) }
    }

    private fun level(value: Float) {
        main.post { if (running) onLevel(value) }
    }

    companion object {
        /** True while a conversation is open; read-aloud stays quiet then. */
        @Volatile var sessionActive = false
            private set

        /** Queued after the last audio chunk of a reply. Compared by identity. */
        private val TURN_END = ByteArray(0)
        private const val POLL_MS = 100L
        private const val DRAIN_MS = 300L
        private const val STALL_MS = 5_000L

        private const val INPUT_RATE = 16_000
        private const val OUTPUT_RATE = 24_000
        private const val ENDPOINT = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    }
}
