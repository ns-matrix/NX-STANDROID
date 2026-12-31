package com.nxmatrix.standby

import android.content.Context
import android.content.Intent
import android.os.*
import android.speech.*

/** Main-thread, foreground-only recognition. Never fall back to a network recognizer. */
class WakeListener(
    private val context: Context,
    private val allowed: () -> Boolean,
    private val status: (String) -> Unit,
    private val heard: (String) -> Unit,
    private val failed: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var errors = 0
    private var active = false
    private var generation = 0
    private var followUp: ((String) -> Unit)? = null

    fun stop() {
        generation++
        handler.removeCallbacksAndMessages(null)
        active = false
        followUp = null
        recognizer?.destroy()
        recognizer = null
        status("")
    }

    fun resume() {
        if (active || !allowed()) return
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            status("On-device speech unavailable · Use Speak")
            return
        }
        active = true
        errors = 0
        schedule(450)
    }

    fun once(callback: (String) -> Unit) {
        stop()
        followUp = callback
        resume()
        if (!active) {
            followUp = null
            failed("Voice unavailable. Review the draft manually.")
        }
    }

    private fun schedule(delay: Long) {
        handler.postDelayed({ listen() }, delay)
    }

    private fun listen() {
        if (!allowed() || Build.VERSION.SDK_INT < 31) return stop()
        val token = ++generation
        val engine = runCatching {
            recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also { recognizer = it }
        }.getOrElse {
            stop()
            failed("Install an on-device speech model")
            return
        }
        fun finish(words: String, error: Int = 0) {
            if (token != generation) return
            generation++
            handler.removeCallbacksAndMessages(null)
            if (!allowed()) return stop()
            val next = followUp
            if (next != null) {
                stop()
                next(words)
                return
            }
            if (words.isNotBlank()) {
                errors = 0
                heard(words)
                if (!active || generation != token + 1) return
            }
            if (error in listOf(0, SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                errors = 0
            } else if (++errors >= 3) {
                stop()
                failed("Wake paused · Check microphone and offline speech language, then reopen StandBy")
                return
            }
            schedule(if (errors == 0) 550L else 2000L * errors)
        }
        engine.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (token == generation) status(if (followUp == null) "Wake ready" else "Listening…")
            }
            override fun onResults(results: Bundle?) {
                finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim())
            }
            override fun onError(error: Int) = finish("", error)
            override fun onBeginningOfSpeech() {}
            override fun onEndOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        handler.postDelayed({
            if (generation == token) {
                finish("", SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                if (recognizer === engine) engine.cancel()
            }
        }, if (followUp == null) 30000L else 14000L)
        runCatching {
            engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        }.onFailure { finish("", SpeechRecognizer.ERROR_CLIENT) }
    }
}
