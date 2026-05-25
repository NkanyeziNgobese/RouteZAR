package com.example.routezar

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class DeductionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // Compatibility no-op for unique periodic work scheduled by older app versions.
        // Startup cancels those jobs, but this keeps a racing stale worker from charging balance.
        return Result.success()
    }
}
