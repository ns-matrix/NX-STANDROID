package com.nxmatrix.standby.logic

/** Where the eye should look: -1..1 on each axis, positive is screen right / down. */
data class Gaze(val x: Float, val y: Float, val smile: Float = 0f)

enum class AudioRoute(val label: String) {
    AUTO("Auto"),
    BLUETOOTH("Bluetooth"),
    PHONE("Phone");

    fun next(): AudioRoute = entries[(ordinal + 1) % entries.size]
}

object Helpers {
    /**
     * Maps a face centre in an upright, unmirrored front camera image to a gaze.
     * The user's right appears on the image's left, so x is flipped.
     */
    fun gaze(faceX: Float, faceY: Float, width: Int, height: Int): Gaze {
        if (width <= 0 || height <= 0) return Gaze(0f, 0f)
        return Gaze(
            ((0.5f - faceX / width) * 2.5f).coerceIn(-1f, 1f),
            ((faceY / height - 0.5f) * 2.5f).coerceIn(-1f, 1f),
        )
    }

    /** Returns an https URL, or null if the input cannot be used safely. */
    fun webUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        return when {
            text.startsWith("https://", ignoreCase = true) -> text
            "://" in text -> null
            "." in text -> "https://$text"
            else -> null
        }
    }

    /** Accepts a base URL with or without the /chat/completions suffix. */
    fun chatUrl(base: String): String? {
        val url = webUrl(base)?.trimEnd('/') ?: return null
        return if (url.endsWith("/chat/completions")) url else "$url/chat/completions"
    }

    /** A spoken or typed reply that means "send the AI's suggestion". */
    fun meansSendSuggestion(text: String): Boolean =
        text.trim().trimEnd('.', '!').lowercase() in
            setOf("send suggestion", "send the suggestion", "send it")
}
