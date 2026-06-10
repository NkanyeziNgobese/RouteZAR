package com.example.routezar

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LogTripReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val periodName = intent.getStringExtra("period") ?: return
        val period = runCatching { TripPeriod.valueOf(periodName) }.getOrNull() ?: return
        
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(period.ordinal)

        val prefs = TransportPreferences(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                prefs.recordNextManualCommuteLegDeduction(requiredPeriod = period)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
