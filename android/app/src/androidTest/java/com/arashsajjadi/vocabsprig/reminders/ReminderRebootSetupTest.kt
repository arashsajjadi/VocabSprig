package com.arashsajjadi.vocabsprig.reminders

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Turns reminders on, for the reboot check done by hand. Set a goal first (SmokeTest does), run this, open
 * the app once, reboot the device and confirm with `adb shell dumpsys jobscheduler` that the app's job is
 * back although nothing was opened.
 */
@RunWith(AndroidJUnit4::class)
class ReminderRebootSetupTest {
    @Test
    fun turnRemindersOn() = runBlocking {
        val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
        graph.settings.update { it.copy(remindersEnabled = true) }
        graph.reminders.refresh()
    }
}
