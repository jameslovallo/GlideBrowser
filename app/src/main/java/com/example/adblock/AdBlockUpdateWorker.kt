package com.example.adblock

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Downloads the latest filter lists in the background on the user's update schedule. */
class AdBlockUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val updated = AdBlocker.getInstance(applicationContext).runScheduledUpdate()
        return if (updated) Result.success() else Result.retry()
    }
}
