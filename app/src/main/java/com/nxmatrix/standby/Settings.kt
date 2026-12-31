package com.nxmatrix.standby

import android.content.Context
import com.nxmatrix.standby.logic.AudioRoute

/** App settings in private storage. Backup is disabled, so the API key stays on the device. */
class Settings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("settings", Context.MODE_PRIVATE)

    var shareCue: Boolean
        get() = prefs.getBoolean("shareCue", false)
        set(value) = prefs.edit().putBoolean("shareCue", value).apply()

    var wave: Boolean
        get() = prefs.getBoolean("wave", true)
        set(value) = prefs.edit().putBoolean("wave", value).apply()

    var departure: Boolean
        get() = prefs.getBoolean("departure", true)
        set(value) = prefs.edit().putBoolean("departure", value).apply()

    var journal: Boolean
        get() = prefs.getBoolean("journal", false)
        set(value) = prefs.edit().putBoolean("journal", value).apply()

    var greet: Boolean
        get() = prefs.getBoolean("greet", false)
        set(value) = prefs.edit().putBoolean("greet", value).apply()

    var wakeEnabled: Boolean
        get() = prefs.getBoolean("wakeEnabled", false)
        set(value) = prefs.edit().putBoolean("wakeEnabled", value).apply()

    var wakePhrase: String
        get() = prefs.getString("wakePhrase", null).orEmpty().ifBlank { "Hey Nova" }
        set(value) = prefs.edit().putString("wakePhrase", value.trim()).apply()

    var gestures: Boolean
        get() = prefs.getBoolean("gestures", false)
        set(value) = prefs.edit().putBoolean("gestures", value).apply()

    var gestureLive: Boolean
        get() = prefs.getBoolean("gestureLive", false)
        set(value) = prefs.edit().putBoolean("gestureLive", value).apply()

    var autoLaunch: Boolean
        get() = prefs.getBoolean("autoLaunch", false)
        set(value) = prefs.edit().putBoolean("autoLaunch", value).apply()

    var landscapeOnly: Boolean
        get() = prefs.getBoolean("landscapeOnly", false)
        set(value) = prefs.edit().putBoolean("landscapeOnly", value).apply()

    var readAloud: Boolean
        get() = prefs.getBoolean("readAloud", false)
        set(value) = prefs.edit().putBoolean("readAloud", value).apply()

    var senderOnly: Boolean
        get() = prefs.getBoolean("senderOnly", false)
        set(value) = prefs.edit().putBoolean("senderOnly", value).apply()

    var apiKey: String
        get() = prefs.getString("apiKey", "").orEmpty()
        set(value) = prefs.edit().putString("apiKey", value.trim()).apply()

    var model: String
        get() = prefs.getString("model", null)?.ifBlank { null } ?: DEFAULT_MODEL
        set(value) = prefs.edit().putString("model", value.trim()).apply()

    var androidAuto: Boolean
        get() = prefs.getBoolean("androidAuto", false)
        set(value) = prefs.edit().putBoolean("androidAuto", value).apply()

    var eyeFollows: Boolean
        get() = prefs.getBoolean("eyeFollows", false)
        set(value) = prefs.edit().putBoolean("eyeFollows", value).apply()

    var lockInApp: Boolean
        get() = prefs.getBoolean("lockInApp", false)
        set(value) = prefs.edit().putBoolean("lockInApp", value).apply()

    var eyeTheme: Int
        get() = prefs.getInt("eyeTheme", 0)
        set(value) = prefs.edit().putInt("eyeTheme", value).apply()

    var audioRoute: AudioRoute
        get() = AudioRoute.entries.firstOrNull { it.name == prefs.getString("audioRoute", null) }
            ?: AudioRoute.AUTO
        set(value) = prefs.edit().putString("audioRoute", value.name).apply()

    var webUrl: String
        get() = prefs.getString("webUrl", "").orEmpty()
        set(value) = prefs.edit().putString("webUrl", value.trim()).apply()

    var aiBaseUrl: String
        get() = prefs.getString("aiBaseUrl", null) ?: "https://api.openai.com/v1"
        set(value) = prefs.edit().putString("aiBaseUrl", value.trim()).apply()

    var aiKey: String
        get() = prefs.getString("aiKey", "").orEmpty()
        set(value) = prefs.edit().putString("aiKey", value.trim()).apply()

    var aiModel: String
        get() = prefs.getString("aiModel", "").orEmpty()
        set(value) = prefs.edit().putString("aiModel", value.trim()).apply()

    val aiReady: Boolean get() = aiBaseUrl.isNotBlank() && aiModel.isNotEmpty()

    var widgetIds: List<Int>
        get() = prefs.getString("widgetIds", "").orEmpty()
            .split(',').mapNotNull { it.toIntOrNull() }
        set(value) = prefs.edit().putString("widgetIds", value.joinToString(",")).apply()

    companion object {
        const val DEFAULT_MODEL = "gemini-3.8-live"
    }
}
