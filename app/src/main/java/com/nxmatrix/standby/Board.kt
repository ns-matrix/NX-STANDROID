package com.nxmatrix.standby

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

data class Entry(val id: String, val kind: String, val text: String, val due: Long, val done: Boolean)

/** Main-thread board shared by StandBy and the alarm receiver. */
object Board {
    val entries = mutableStateListOf<Entry>()
    val celebrations = androidx.compose.runtime.mutableIntStateOf(0)
    private lateinit var app: Context
    private const val CHANNEL = "reminders"
    private val alarms get() = app.getSystemService(AlarmManager::class.java)
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private val prefs get() = app.getSharedPreferences("board", Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        val array = JSONArray(prefs.getString("items", "[]")!!)
        repeat(array.length()) { i ->
            val o = array.getJSONObject(i)
            entries.add(Entry(o.getString("id"), o.getString("kind"), o.getString("text"),
                o.getLong("due"), o.getBoolean("done")))
        }
    }

    private fun save() {
        val array = JSONArray()
        entries.forEach {
            array.put(JSONObject().put("id", it.id).put("text", it.text)
                .put("kind", it.kind).put("due", it.due).put("done", it.done))
        }
        prefs.edit().putString("items", array.toString()).apply()
    }

    private fun pending(item: Entry) = PendingIntent.getBroadcast(
        app, 0, Intent(app, ReminderReceiver::class.java).setAction(item.id),
        PendingIntent.FLAG_IMMUTABLE
    )

    private fun schedule(item: Entry) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.due, pending(item))
    }

    fun restore(context: Context) {
        init(context)
        entries.filter { it.due > 0 && !it.done }.forEach(::schedule)
    }

    private fun enabled() = notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun add(kind: String, value: String, time: String = ""): String {
        val text = value.trim()
        if (text.length !in 1..2000) return "Enter 1–2000 characters"
        val due = if (kind == "reminder") {
            if (!enabled()) return "Enable reminder notifications in Settings and retry"
            val millis = runCatching {
                LocalDateTime.parse(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull() ?: return "Use local time YYYY-MM-DDTHH:mm"
            if (millis <= System.currentTimeMillis()) return "Choose a future time"
            millis
        } else 0L
        if (entries.any { !it.done && it.kind == kind && it.text == text && it.due == due })
            return "Already on your board"
        val item = Entry(UUID.randomUUID().toString(), kind, text, due, false)
        if (due > 0 && runCatching { schedule(item) }.isFailure) return "Could not schedule reminder"
        entries.add(0, item)
        save()
        return if (due > 0) "Reminder scheduled around $time" else "Saved $kind"
    }

    fun complete(id: String, done: Boolean = true): String {
        val index = entries.indexOfFirst { it.id == id && it.kind == "task" }
        if (index < 0) return "Task not found"
        if (done && !entries[index].done) celebrations.intValue++
        entries[index] = entries[index].copy(done = done)
        save()
        return if (done) "Task completed" else "Task reopened"
    }

    fun remove(item: Entry) {
        if (item.due > 0) {
            alarms.cancel(pending(item))
            notifications.cancel(item.id, 1)
        }
        entries.remove(item)
        save()
    }

    fun fire(id: String?) {
        val i = entries.indexOfFirst { it.id == id && it.due > 0 && !it.done }
        if (i < 0 || !enabled()) return
        val item = entries[i]
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_standby).setContentTitle("NX reminder")
            .setContentText(item.text).setStyle(Notification.BigTextStyle().bigText(item.text))
            .setAutoCancel(true).setContentIntent(PendingIntent.getActivity(app, 0,
                Intent(app, StandByActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
        try {
            notifications.notify(item.id, 1, notification)
            entries[i] = item.copy(done = true)
            save()
        } catch (_: SecurityException) { /* Permission revoked while delivering. */ }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Board.init(context)
        Board.fire(intent.action)
    }
}
