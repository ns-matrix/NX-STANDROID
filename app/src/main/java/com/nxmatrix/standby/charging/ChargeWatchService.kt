package com.nxmatrix.standby.charging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings as SystemSettings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nxmatrix.standby.MainActivity
import com.nxmatrix.standby.R
import com.nxmatrix.standby.Settings
import com.nxmatrix.standby.StandByActivity
import com.nxmatrix.standby.logic.Rules

/**
 * Android 8+ does not deliver ACTION_POWER_CONNECTED to manifest receivers,
 * so a small foreground service registers for it while auto-launch is on.
 */
class ChargeWatchService : Service(), SensorEventListener {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> onPlugged()
                Intent.ACTION_POWER_DISCONNECTED -> stopSensor()
            }
        }
    }

    private val sensors by lazy { getSystemService(SensorManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        return START_STICKY
    }

    override fun onDestroy() {
        stopSensor()
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    private fun onPlugged() {
        if (!Settings(this).landscapeOnly) {
            launchStandBy()
            return
        }
        val accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accelerometer == null) {
            launchStandBy()
        } else {
            // Keep watching while charging, so turning the phone later also works.
            sensors.unregisterListener(this)
            sensors.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (Rules.isLandscape(event.values[0], event.values[1])) {
            stopSensor()
            launchStandBy()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun stopSensor() = sensors.unregisterListener(this)

    private fun launchStandBy() {
        if (!SystemSettings.canDrawOverlays(this)) {
            Log.w(TAG, "Missing 'display over other apps'; cannot open from background")
            return
        }
        startActivity(
            Intent(this, StandByActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(StandByActivity.EXTRA_FROM_CHARGER, true),
        )
    }

    private fun buildNotification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Charger watch", NotificationManager.IMPORTANCE_MIN),
        )
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_standby)
            .setContentTitle("StandBy is waiting for a charger")
            .setContentIntent(tap)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "ChargeWatch"
        private const val CHANNEL = "charge_watch"
        private const val NOTIFICATION_ID = 1

        /** Starts or stops the service to match the auto-launch setting. */
        fun sync(context: Context) {
            val intent = Intent(context, ChargeWatchService::class.java)
            if (Settings(context).autoLaunch) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.stopService(intent)
            }
        }
    }
}
