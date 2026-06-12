package com.example.routezar

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

object WorkScheduler {
    private const val MORNING_WORK_NAME = "MorningReminder"
    private const val EVENING_WORK_NAME = "EveningReminder"

    fun cancelDeductions(context: Context) {
        val workManager = WorkManager.getInstance(context)
        // Keep these for backward compatibility with old versions that might have scheduled them
        workManager.cancelUniqueWork("MorningDeduction")
        workManager.cancelUniqueWork("EveningDeduction")
    }

    fun scheduleCommuteReminders(context: Context, morningTime: String, eveningTime: String, enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        
        if (!enabled) {
            workManager.cancelUniqueWork(MORNING_WORK_NAME)
            workManager.cancelUniqueWork(EVENING_WORK_NAME)
            return
        }

        scheduleReminder(context, MORNING_WORK_NAME, morningTime, TripPeriod.MORNING, ExistingWorkPolicy.REPLACE)
        scheduleReminder(context, EVENING_WORK_NAME, eveningTime, TripPeriod.EVENING, ExistingWorkPolicy.REPLACE)
    }

    // Called from MainActivity startup and ReminderWorker re-schedule.
    // Uses KEEP so opening the app does not cancel a pending (possibly Doze-delayed) job.
    suspend fun scheduleCommuteReminders(context: Context) {
        val prefs = TransportPreferences(context)
        val enabled = prefs.remindersEnabledFlow.first()
        if (!enabled) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(MORNING_WORK_NAME)
            workManager.cancelUniqueWork(EVENING_WORK_NAME)
            return
        }
        scheduleReminder(context, MORNING_WORK_NAME, prefs.morningReminderTimeFlow.first(), TripPeriod.MORNING, ExistingWorkPolicy.KEEP)
        scheduleReminder(context, EVENING_WORK_NAME, prefs.eveningReminderTimeFlow.first(), TripPeriod.EVENING, ExistingWorkPolicy.KEEP)
    }

    private fun scheduleReminder(context: Context, workName: String, timeStr: String, period: TripPeriod, policy: ExistingWorkPolicy) {
        val workManager = WorkManager.getInstance(context)
        val targetTime = try { LocalTime.parse(timeStr) } catch (e: Exception) {
            if (period == TripPeriod.MORNING) LocalTime.of(8, 0) else LocalTime.of(17, 30)
        }
        val now = LocalDateTime.now()
        var targetDateTime = LocalDateTime.of(now.toLocalDate(), targetTime)

        if (targetDateTime.isBefore(now)) {
            targetDateTime = targetDateTime.plusDays(1)
        }

        val delay = Duration.between(now, targetDateTime)

        val data = Data.Builder()
            .putString("period", period.name)
            .build()

        val workRequest = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
            .setInputData(data)
            .addTag("reminder")
            .build()

        workManager.enqueueUniqueWork(workName, policy, workRequest)
    }

    @Deprecated(
        message = "Automatic commute deductions were removed. Use cancelDeductions instead.",
        replaceWith = ReplaceWith("cancelDeductions(context)")
    )
    fun scheduleDeductions(context: Context) {
        cancelDeductions(context)
    }
}
