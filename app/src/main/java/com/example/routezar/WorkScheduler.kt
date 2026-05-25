package com.example.routezar

import android.content.Context
import androidx.work.WorkManager

object WorkScheduler {
    private const val MORNING_WORK_NAME = "MorningDeduction"
    private const val EVENING_WORK_NAME = "EveningDeduction"

    fun cancelDeductions(context: Context) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(MORNING_WORK_NAME)
        workManager.cancelUniqueWork(EVENING_WORK_NAME)
    }

    @Deprecated(
        message = "Automatic commute deductions were removed. Use cancelDeductions instead.",
        replaceWith = ReplaceWith("cancelDeductions(context)")
    )
    fun scheduleDeductions(context: Context) {
        cancelDeductions(context)
    }
}
