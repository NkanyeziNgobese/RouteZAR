package com.example.routezar

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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
        if (!prefs.remindersEnabledFlow.first()) {
            return Result.success()
        }
        
        val periodName = inputData.getString("period") ?: return Result.failure()
        val period = runCatching { TripPeriod.valueOf(periodName) }.getOrNull()
            ?: return Result.failure()

        // 1. Only weekdays
        val today = LocalDate.now()
        val dayOfWeek = today.dayOfWeek
        if (dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY) {
            rescheduleNext(prefs)
            return Result.success()
        }

        // 2. Check if commute is already logged for today
        val progress = prefs.manualCommuteLegProgressForTodayFlow.first()
        val legacyLocked = prefs.legacyLockedCommutePeriodsForTodayFlow.first()
        
        val fareSettings = prefs.fareSettingsFlow.first()
        val nextLeg = ManualCommuteDayPlanner.nextLeg(fareSettings, progress, legacyLocked)
        
        if (nextLeg != null && nextLeg.period == period) {
            showNotification(period)
        }

        // Always reschedule for the next day
        rescheduleNext(prefs)
        
        return Result.success()
    }

    private suspend fun rescheduleNext(prefs: TransportPreferences) {
        val enabled = prefs.remindersEnabledFlow.first()
        if (!enabled) return

        WorkScheduler.scheduleCommuteReminders(context)
    }

    private fun showNotification(period: TripPeriod) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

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
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_edit, "Log Trip", logPendingIntent)
            .build()

        notificationManager.notify(period.ordinal, notification)
    }
}
