package com.example.routezar

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit
import androidx.work.workDataOf

object WorkScheduler {
    private const val MORNING_WORK_NAME = "MorningDeduction"
    private const val EVENING_WORK_NAME = "EveningDeduction"

    fun scheduleDeductions(context: Context) {
        val workManager = WorkManager.getInstance(context)

        // Schedule morning work at approx 8:00 AM, repeat every 24 hours
        val morningDelay = calculateDelayUntil(8, 0)
        val morningRequest = PeriodicWorkRequestBuilder<DeductionWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(morningDelay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("deduction_type" to TripPeriod.MORNING.storageValue))
            .build()

        workManager.enqueueUniquePeriodicWork(
            MORNING_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            morningRequest
        )

        // Schedule evening work at approx 6:00 PM (18:00), repeat every 24 hours
        val eveningDelay = calculateDelayUntil(18, 0)
        val eveningRequest = PeriodicWorkRequestBuilder<DeductionWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(eveningDelay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("deduction_type" to TripPeriod.EVENING.storageValue))
            .build()

        workManager.enqueueUniquePeriodicWork(
            EVENING_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            eveningRequest
        )
    }

    /**
     * Calculates the millisecond delay from now until the next occurrence 
     * of the specified target hour and minute.
     */
    private fun calculateDelayUntil(targetHour: Int, targetMinute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, targetMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // If the target time has already passed today, schedule for tomorrow
        if (target.before(now)) {
            target.add(Calendar.DAY_OF_MONTH, 1)
        }

        return target.timeInMillis - now.timeInMillis
    }
}
