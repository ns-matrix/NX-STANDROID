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

data class Entry(
    val id: String,
    val kind: String,
    val text: String,
    val due: Long,
    val done: Boolean,
    /** Minutes between check-ins for a task; 0 means none. */
    val every: Int = 0,
)

/** Main-thread board shared by StandBy and the alarm receiver. */
object Board {
    val entries = mutableStateListOf<Entry>()
    private lateinit var app: Context
    private const val CHANNEL = "reminders"
    const val UPDATE = "update:"
    const val KEY_UPDATE = "update"

    /** Set while StandBy is on screen, so a check-in can also be asked aloud. */
    var onCheckIn: ((Entry) -> Unit)? = null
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
                o.getLong("due"), o.getBoolean("done"), o.optInt("every")))
        }
    }

    private fun save() {
        val array = JSONArray()
        entries.forEach {
            array.put(JSONObject().put("id", it.id).put("text", it.text)
                .put("kind", it.kind).put("due", it.due).put("done", it.done)
                .put("every", it.every))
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

    fun add(kind: String, value: String, time: String = "", every: Int = 0): String {
        val text = value.trim()
        if (text.length !in 1..2000) return "Enter 1–2000 characters"
        val repeat = if (kind == "task") every else 0
        if (repeat > 0 && !enabled()) return "Enable notifications to get check-ins"
        val due = if (repeat > 0) {
            System.currentTimeMillis() + repeat * 60_000L
        } else if (kind == "reminder") {
            if (!enabled()) return "Enable reminder notifications in Settings and retry"
            val millis = runCatching {
                LocalDateTime.parse(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull() ?: return "Use local time YYYY-MM-DDTHH:mm"
            if (millis <= System.currentTimeMillis()) return "Choose a future time"
            millis
        } else 0L
        if (entries.any { !it.done && it.kind == kind && it.text == text && (kind == "task" || it.due == due) })
            return "Already on your board"
        val item = Entry(UUID.randomUUID().toString(), kind, text, due, false, repeat)
        if (due > 0 && runCatching { schedule(item) }.isFailure) return "Could not schedule reminder"
        entries.add(0, item)
        save()
        if (kind != "widget") DayLog.add(app, "Added $kind: $text")
        return when {
            repeat > 0 -> "Saved task, checking in every $repeat minutes"
            due > 0 -> "Reminder scheduled around $time"
            else -> "Saved $kind"
        }
    }

    fun complete(id: String, done: Boolean = true): String {
        val index = entries.indexOfFirst { it.id == id && it.kind == "task" }
        if (index < 0) return "Task not found"
        var item = entries[index].copy(done = done)
        if (item.every > 0) {
            if (done) {
                cancel(item)
            } else {
                item = item.copy(due = System.currentTimeMillis() + item.every * 60_000L)
                runCatching { schedule(item) }
            }
        }
        entries[index] = item
        save()
        DayLog.add(app, (if (done) "Completed: " else "Reopened: ") + item.text)
        return if (done) "Task completed" else "Task reopened"
    }

    private fun cancel(item: Entry) {
        alarms.cancel(pending(item))
        notifications.cancel(item.id, 1)
    }

    fun update(id: String, value: String): String {
        val item = entries.firstOrNull { it.id == id && it.kind == "task" } ?: return "Task not found"
        val text = value.trim()
        if (text.length !in 1..2000) return "Enter 1\u20132000 characters"
        DayLog.add(app, "Update on '${item.text}': $text")
        notifications.cancel(item.id, 1)
        return "Update recorded"
    }

    /** Replaces the replied notification, which Android may otherwise leave spinning. */
    fun acknowledge(id: String, result: String) {
        if (!enabled()) return
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_standby).setContentTitle(result)
            .setOnlyAlertOnce(true).setTimeoutAfter(4_000).build()
        try {
            notifications.notify(id, 1, notification)
        } catch (_: SecurityException) { /* Permission revoked. */ }
    }

    private fun checkIn(index: Int) {
        val item = entries[index]
        // Schedule the next one first, so a blocked notification does not end the series.
        val next = item.copy(
            due = com.nxmatrix.standby.logic.Record.nextDue(item.due, item.every, System.currentTimeMillis()),
        )
        entries[index] = next
        save()
        runCatching { schedule(next) }
        onCheckIn?.invoke(next)
        if (!enabled()) return
        // A typed answer needs a mutable PendingIntent.
        val mutable = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val answer = PendingIntent.getBroadcast(
            app, 0, Intent(app, ReminderReceiver::class.java).setAction(UPDATE + item.id),
            mutable or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val action = Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Update", answer)
            .addRemoteInput(RemoteInput.Builder(KEY_UPDATE).setLabel("How is it going?").build())
            .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }
            .build()
        val open = PendingIntent.getActivity(
            app, 0, Intent(app, StandByActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_standby).setContentTitle("Task check-in")
            .setContentText(item.text).setContentIntent(open).addAction(action).build()
        try {
            notifications.notify(item.id, 1, notification)
        } catch (_: SecurityException) { /* Permission revoked while delivering. */ }
    }

    fun remove(item: Entry) {
        if (item.due > 0) cancel(item)
        entries.remove(item)
        save()
    }

    fun fire(id: String?) {
        val i = entries.indexOfFirst { it.id == id && it.due > 0 && !it.done }
        if (i < 0) return
        if (entries[i].every > 0) return checkIn(i)
        if (!enabled()) return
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
        val action = intent.action ?: return
        if (action.startsWith(Board.UPDATE)) {
            val text = RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(Board.KEY_UPDATE)?.toString() ?: return
            val id = action.removePrefix(Board.UPDATE)
            Board.acknowledge(id, Board.update(id, text))
        } else {
            Board.fire(action)
        }
    }
}
