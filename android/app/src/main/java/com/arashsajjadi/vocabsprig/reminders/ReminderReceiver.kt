package com.arashsajjadi.vocabsprig.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlinx.coroutines.launch

/** Handles Snooze, and reschedules after the clock or time zone changes. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as VocabSprigApp).graph
        val pending = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    ACTION_SNOOZE -> graph.reminders.snooze()
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> graph.reminders.refresh()
                }
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE = "com.arashsajjadi.vocabsprig.action.SNOOZE_REMINDER"
    }
}
