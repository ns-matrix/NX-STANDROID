package com.nxmatrix.standby.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.nxmatrix.standby.ai.ToolExecutor
import com.nxmatrix.standby.ai.Tools
import com.nxmatrix.standby.audio.AudioDevices
import com.nxmatrix.standby.logic.AudioRoute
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
 * Callbacks and tool calls arrive on the main thread.
 */
class GeminiLiveClient(
    context: Context,
    private val apiKey: String,
    private val model: String,
    private val route: AudioRoute,
    private val tools: ToolExecutor,
    private val onState: (AiEyeState) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onEnded: (error: String?) -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val playback = LinkedBlockingQueue<ByteArray>()
    private var socket: WebSocket? = null

    /** True when the Bluetooth headset microphone and call audio are in use. */
    private var headsetCall = false

    @Volatile private var running = false
    @Volatile private var speaking = false

    fun start() {
        running = true
        sessionActive = true
        emit(AiEyeState.THINKING)
        useHeadsetMic()
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("x-goog-api-key", apiKey)
            .build()
        socket = http.newWebSocket(request, listener)
    }

    /** Must be called on the main thread. */
    fun stop() = finish(null)

    private fun useHeadsetMic() {
        if (route == AudioRoute.PHONE || Build.VERSION.SDK_INT < 31) return
        val headset = audioManager.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        } ?: return
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        headsetCall = audioManager.setCommunicationDevice(headset)
        if (!headsetCall) audioManager.mode = AudioManager.MODE_NORMAL
    }

    private fun releaseHeadsetMic() {
        if (!headsetCall || Build.VERSION.SDK_INT < 31) return
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
        headsetCall = false
    }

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
            releaseHeadsetMic()
            onLevel(0f)
            onState(AiEyeState.IDLE)
            onEnded(error)
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val setup = JSONObject()
                .put("model", "models/${model.trim().removePrefix("models/")}")
                .put(
                    "generationConfig",
                    JSONObject().put("responseModalities", JSONArray().put("AUDIO")),
                )
                .put("systemInstruction", JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", Tools.instructions()))))
                .put("tools", Tools.forGemini())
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
            if (message.has("error")) {
                finish(message.getJSONObject("error").optString("message", "Gemini setup failed").take(200))
                return
            }
            if (message.has("setupComplete")) {
                thread(name = "live-mic") { capture() }
                thread(name = "live-speaker") { play() }
                return
            }
            message.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { runTools(it) }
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

    private fun runTools(calls: JSONArray) {
        main.post {
            if (!running) return@post
            val responses = JSONArray()
            for (i in 0 until calls.length()) {
                if (!running) return@post
                val call = calls.getJSONObject(i)
                val name = call.getString("name")
                val result = runCatching {
                    tools.run(name, call.optJSONObject("args") ?: JSONObject())
                }.getOrElse { "Failed: ${it.message}" }
                responses.put(
                    JSONObject()
                        .put("id", call.optString("id"))
                        .put("name", name)
                        .put("response", JSONObject().put("result", result)),
                )
            }
            val reply = JSONObject().put("functionResponses", responses)
            socket?.send(JSONObject().put("toolResponse", reply).toString())
        }
    }

    @SuppressLint("MissingPermission") // The caller checks RECORD_AUDIO before start().
    private fun capture() {
        var recorder: AudioRecord? = null
        try {
            val format = AudioFormat.ENCODING_PCM_16BIT
            val channel = AudioFormat.CHANNEL_IN_MONO
            val size = maxOf(AudioRecord.getMinBufferSize(INPUT_RATE, channel, format), 6400)
            val source = if (headsetCall) {
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            } else {
                MediaRecorder.AudioSource.VOICE_RECOGNITION
            }
            recorder = AudioRecord(source, INPUT_RATE, channel, format, size)
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone unavailable" }
            emit(AiEyeState.LISTENING)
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
            val usage = if (headsetCall) {
                AudioAttributes.USAGE_VOICE_COMMUNICATION
            } else {
                AudioAttributes.USAGE_MEDIA
            }
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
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
            if (!headsetCall) {
                track.preferredDevice = AudioDevices.preferred(audioManager, route)
            }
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
