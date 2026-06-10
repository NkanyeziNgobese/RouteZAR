package com.example.routezar

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.flow.first

class ReminderWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = TransportPreferences(context)
        
        // 1. Only weekdays
        val today = LocalDate.now()
        val dayOfWeek = today.dayOfWeek
        if (dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY) {
            return Result.success()
        }

        // 2. Check if commute is already logged for today
        val progress = prefs.manualCommuteLegProgressForTodayFlow.first()
        val legacyLocked = prefs.legacyLockedCommutePeriodsForTodayFlow.first()
        
        val period = inputData.getString("period")?.let { TripPeriod.valueOf(it) } ?: return Result.failure()
        
        // If the whole period is locked, or if there's any progress for this period, don't notify.
        // Simplified: if nextLeg for this period is null or belongs to another period, we might be done.
        // Actually, let's check specifically if this period has any legs left.
        val fareSettings = prefs.fareSettingsFlow.first()
        val nextLeg = ManualCommuteDayPlanner.nextLeg(fareSettings, progress, legacyLocked)
        
        if (nextLeg == null || nextLeg.period != period) {
            // Already done with this period or no enabled legs for it.
            return Result.success()
        }

        showNotification(period)
        
        return Result.success()
    }

    private fun showNotification(period: TripPeriod) {
        val channelId = "commute_reminders"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Commute Reminders",
                NotificationManager.IMPORTANCE_HIGH
            )
            notificationManager.createNotificationChannel(channel)
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE
        )

        val logIntent = Intent(context, LogTripReceiver::class.java).apply {
            putExtra("period", period.name)
        }
        val logPendingIntent = PendingIntent.getBroadcast(
            context, period.ordinal, logIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (period == TripPeriod.MORNING) "Morning Commute" else "Afternoon Commute"
        val text = "Don't forget to log your ${period.name.lowercase()} trip!"

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground) // Use a better icon if available
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .addAction(0, "Log Trip", logPendingIntent)
            .build()

        notificationManager.notify(period.ordinal, notification)
    }
}
