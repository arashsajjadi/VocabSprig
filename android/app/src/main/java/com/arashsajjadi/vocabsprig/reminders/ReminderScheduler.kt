package com.arashsajjadi.vocabsprig.reminders

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * One uniquely named, inexact piece of WorkManager work holds the next evaluation. No exact alarms and no
 * battery exemptions; late delivery is handled by the policy.
 */
class ReminderScheduler(private val context: Context) {
    private val work: WorkManager get() = WorkManager.getInstance(context)

    /** Replaces whatever was pending, so repeating this any number of times leaves one evaluation. */
    fun replace(atMs: Long?, nowMs: Long) {
        if (atMs == null) {
            work.cancelUniqueWork(NAME)
        } else {
            work.enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request(atMs, nowMs))
        }
    }

    /** Called from inside the running work, which must not be replaced by its own successor. */
    fun then(atMs: Long?, nowMs: Long) {
        if (atMs != null) work.enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request(atMs, nowMs))
    }

    private fun request(atMs: Long, nowMs: Long) = OneTimeWorkRequestBuilder<ReminderWorker>()
        .setInitialDelay((atMs - nowMs).coerceAtLeast(0), TimeUnit.MILLISECONDS)
        .build()

    companion object {
        const val NAME = "study-reminder"
    }
}
