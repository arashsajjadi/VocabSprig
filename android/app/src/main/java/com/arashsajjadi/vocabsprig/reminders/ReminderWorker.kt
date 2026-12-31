package com.arashsajjadi.vocabsprig.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlin.coroutines.cancellation.CancellationException

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as VocabSprigApp).graph.reminders.run()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Retrying keeps the chain alive; a late retry is dropped as stale.
        Log.w("Reminders", "Evaluation failed", e)
        Result.retry()
    }
}
