package com.nxmatrix.standby

import android.content.Context

/** App settings in private storage. Backup is disabled, so the API key stays on the device. */
class Settings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("settings", Context.MODE_PRIVATE)

    var autoLaunch: Boolean
        get() = prefs.getBoolean("autoLaunch", false)
        set(value) = prefs.edit().putBoolean("autoLaunch", value).apply()

    var landscapeOnly: Boolean
        get() = prefs.getBoolean("landscapeOnly", true)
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

    var widgetIds: List<Int>
        get() = prefs.getString("widgetIds", "").orEmpty()
            .split(',').mapNotNull { it.toIntOrNull() }
        set(value) = prefs.edit().putString("widgetIds", value.joinToString(",")).apply()

    companion object {
        const val DEFAULT_MODEL = "gemini-3.8-live"
    }
}
