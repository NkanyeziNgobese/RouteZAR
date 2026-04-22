package com.example.routezar

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.Calendar
import java.util.concurrent.TimeUnit

object WorkScheduler {
    private const val MORNING_WORK_NAME = "MorningDeduction"
    private const val EVENING_WORK_NAME = "EveningDeduction"
    private const val REPEAT_INTERVAL_HOURS = 24L
    private const val FLEX_INTERVAL_MINUTES = 15L

    fun scheduleDeductions(context: Context) {
        val workManager = WorkManager.getInstance(context)

        // WorkManager is best-effort, not exact. A small flex window keeps the work
        // close to the intended time without redesigning this recurring model.
        val morningDelay = calculateDelayUntil(8, 0)
        val morningRequest = PeriodicWorkRequestBuilder<DeductionWorker>(
            REPEAT_INTERVAL_HOURS,
            TimeUnit.HOURS,
            FLEX_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        )
            .setInitialDelay(morningDelay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("deduction_type" to TripPeriod.MORNING.storageValue))
            .build()

        workManager.enqueueUniquePeriodicWork(
            MORNING_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            morningRequest
        )

        val eveningDelay = calculateDelayUntil(18, 0)
        val eveningRequest = PeriodicWorkRequestBuilder<DeductionWorker>(
            REPEAT_INTERVAL_HOURS,
            TimeUnit.HOURS,
            FLEX_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        )
            .setInitialDelay(eveningDelay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("deduction_type" to TripPeriod.EVENING.storageValue))
            .build()

        workManager.enqueueUniquePeriodicWork(
            EVENING_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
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
