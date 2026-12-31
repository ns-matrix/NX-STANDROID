package com.nxmatrix.standby.logic

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Pure Kotlin rules with no Android imports, so they can be unit tested. */
object Rules {
    private val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val SUMMARY = Regex(
        """^\d+ (new )?messages?( from \d+ chats?)?$""",
        RegexOption.IGNORE_CASE,
    )

    fun isWhatsApp(packageName: String) = packageName in WHATSAPP

    fun isSummaryText(text: String) = SUMMARY.matches(text.trim())

    fun spokenText(sender: String, message: String, senderOnly: Boolean): String =
        if (senderOnly) "WhatsApp message from $sender"
        else "WhatsApp message from $sender: ${message.take(400)}"

    /** Gravity mostly along the device's x axis means the phone is on its side. */
    fun isLandscape(x: Float, y: Float): Boolean = abs(x) > 6.5f && abs(x) > abs(y)

    /** Loudness of 16-bit little-endian PCM, scaled to 0..1. */
    fun level(pcm: ByteArray, length: Int = pcm.size): Float {
        val samples = min(length, pcm.size) / 2
        if (samples == 0) return 0f
        var sum = 0.0
        for (i in 0 until samples) {
            val low = pcm[2 * i].toInt() and 0xFF
            val high = pcm[2 * i + 1].toInt()
            val value = ((high shl 8) or low) / 32768.0
            sum += value * value
        }
        return min(1.0, sqrt(sum / samples) * 4).toFloat()
    }
}

/** Remembers recent keys so a re-posted notification is not read twice. */
class RecentKeys(private val capacity: Int = 100) {
    private val keys = LinkedHashSet<String>()

    /** Returns true if [key] has not been seen recently. */
    fun add(key: String): Boolean {
        if (!keys.add(key)) return false
        if (keys.size > capacity) keys.remove(keys.first())
        return true
    }
}
