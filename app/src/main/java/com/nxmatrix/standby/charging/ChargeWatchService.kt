package com.nxmatrix.standby.charging

import android.app.*
import android.app.job.*
import android.content.*
import android.os.BatteryManager
import com.nxmatrix.standby.R
import com.nxmatrix.standby.Settings
import com.nxmatrix.standby.StandByActivity

/** Android queues the request. There is no foreground polling service. */
class ChargeWatchService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val settings = Settings(this)
        if (!settings.autoLaunch || !plugged(this) || consumed) return false
        watchDisconnect(this)
        consumed = true
        val intent = Intent(this, StandByActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("dock", "Charger connected",
            NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.areNotificationsEnabled()) runCatching {
            manager.notify(42, Notification.Builder(this, "dock")
                .setSmallIcon(R.drawable.ic_standby).setContentTitle("Open NX StandBy")
                .setContentText("Charger connected").setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(this, 42, intent, PendingIntent.FLAG_IMMUTABLE))
                .build())
        }
        if (android.provider.Settings.canDrawOverlays(this) &&
            (!settings.landscapeOnly || resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE)) {
            runCatching { startActivity(intent) }
        }
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private var consumed = false
        private var watching = false
        fun plugged(context: Context) = (context.registerReceiver(null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

        private val disconnected = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                consumed = false
                watching = false
                context.applicationContext.unregisterReceiver(this)
                context.getSystemService(NotificationManager::class.java).cancel(42)
                sync(context)
            }
        }

        private fun watchDisconnect(context: Context) {
            if (watching) return
            androidx.core.content.ContextCompat.registerReceiver(context.applicationContext, disconnected,
                IntentFilter(Intent.ACTION_POWER_DISCONNECTED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            watching = true
        }

        fun opened(context: Context) {
            consumed = true
            watchDisconnect(context)
            context.getSystemService(NotificationManager::class.java).cancel(42)
        }

        fun sync(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (!Settings(context).autoLaunch) {
                jobs.cancel(81)
                jobs.cancel(82)
                return
            }
            fun request(id: Int) = JobInfo.Builder(id, ComponentName(context, ChargeWatchService::class.java))
                .setRequiresCharging(true).setPersisted(true)
            if (!consumed && jobs.getPendingJob(81) == null)
                jobs.schedule(request(81).build())
            // Recovery if Android killed the process before the unplug broadcast.
            if (jobs.getPendingJob(82) == null)
                jobs.schedule(request(82).setPeriodic(15 * 60_000L).build())
        }
    }
}
