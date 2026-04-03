package com.example.routezar

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class DeductionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val deductionType = inputData.getString("deduction_type") ?: return Result.success()

        val prefs = TransportPreferences(applicationContext)
        val skipToday = prefs.skipTodayFlow.first()
        val lastDeductionDate = prefs.lastDeductionDateFlow(deductionType).first()
        
        // Get current date string
        val calendar = Calendar.getInstance()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val currentDateStr = dateFormat.format(calendar.time)

        // Check if we already deducted for this specific type today
        if (lastDeductionDate == currentDateStr) {
            return Result.success()
        }

        // Check for weekend
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY

        if (isWeekend) {
            return Result.success()
        }

        // Check if skipped
        if (skipToday) {
            return Result.success()
        }

        // Deduct R44 and persist internally
        val currentBalance = prefs.balanceFlow.first()
        val newBalance = currentBalance - 44
        prefs.saveBalance(newBalance)
        
        // Mark this specific deduction type as completed for today
        prefs.saveLastDeductionDate(deductionType, currentDateStr)

        return Result.success()
    }
}
