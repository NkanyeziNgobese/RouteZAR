package com.example.routezar

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.LocalDate

class DeductionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val deductionType = inputData.getString("deduction_type")
            ?.let(TripPeriod::fromStorageValue)
            ?: return Result.success()

        val today = LocalDate.now()
        if (DeductionDayKey.isWeekend(today)) {
            return Result.success()
        }

        val prefs = TransportPreferences(applicationContext)
        prefs.applyRecurringDeductionIfEligible(deductionType, today)
        return Result.success()
    }
}
