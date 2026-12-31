package com.nxmatrix.standby.charging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the charger watch after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            com.nxmatrix.standby.Board.restore(context)
            ChargeWatchService.sync(context)
        }
    }
}
