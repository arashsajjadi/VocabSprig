package com.arashsajjadi.vocabsprig.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as SystemSettings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.reminders.ReminderNotifier
import com.arashsajjadi.vocabsprig.reminders.ReminderPrefs
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.TimeField
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/**
 * One switch and a time. Notification permission is asked when the switch is turned on, and nowhere else.
 * Quiet hours are only shown when they would move the chosen time.
 */
@Composable
fun DailyReminder(graph: AppGraph) {
    val context = LocalContext.current
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val prefs by graph.reminderPrefs.flow.collectAsStateWithLifecycle(ReminderPrefs())
    val scope = rememberCoroutineScope()
    val times by produceState(emptyList<Int>(), settings, prefs) { value = graph.reminders.times() }
    var denied by rememberSaveable { mutableStateOf(false) }
    var quietOpen by rememberSaveable { mutableStateOf(false) }
    val canPost by loadOnResume(settings.remindersEnabled) { ReminderNotifier(context).canPost() }

    fun save(settingsChange: (Settings) -> Settings = { it }, prefsChange: (ReminderPrefs) -> ReminderPrefs = { it }) {
        scope.launch {
            graph.settings.update(settingsChange)
            graph.reminderPrefs.update(prefsChange)
            graph.reminders.refresh()
        }
    }
    // A time chosen here is the time: only quiet hours can move it.
    fun choose(change: (ReminderPrefs) -> ReminderPrefs) =
        save({ it.copy(wakeMinute = 0, sleepMinute = 0) }) { change(it).copy(followRoutine = false) }
    fun turnOn() = save({ it.copy(remindersEnabled = true, remindersPerDay = 1) }) { it.copy(primaryDevice = true) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) turnOn()
    }

    SwitchRow(
        "Daily reminders", settings.remindersEnabled,
        { on ->
            val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            when {
                needsPermission -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                on -> turnOn()
                else -> save({ it.copy(remindersEnabled = false) })
            }
        },
        icon = R.drawable.ic_setting_reminder,
    )
    // Gone as soon as notifications are allowed, whether or not reminders are on yet.
    if (canPost == false && (settings.remindersEnabled || denied)) {
        Secondary("Notifications are not allowed for VocabSprig, so no reminder can appear.")
        SecondaryButton("Open notification settings", { context.startActivity(notificationSettings(context)) })
    }
    if (!settings.remindersEnabled) return

    TimeField("Time", prefs.firstMinute) { minute -> choose { it.copy(firstMinute = minute) } }
    // Two a day is only kept for someone who already had it.
    val twice = settings.remindersPerDay == 2
    if (twice) TimeField("Second time", prefs.secondMinute) { minute -> choose { it.copy(secondMinute = minute) } }

    val chosen = if (twice) listOf(prefs.firstMinute, prefs.secondMinute).sorted() else listOf(prefs.firstMinute)
    if (times != chosen) {
        val quiet = "${clockText(context, settings.quietStartMinute)} to ${clockText(context, settings.quietEndMinute)}"
        Secondary(
            if (times.isEmpty()) "Quiet hours, $quiet, leave no time for a reminder."
            else "Because of quiet hours, $quiet, it comes at ${times.joinToString(" and ") { clockText(context, it) }}.",
        )
        if (!quietOpen) LinkButton("Change quiet hours", { quietOpen = true })
    }
    if (quietOpen) {
        TimeField("Quiet from", settings.quietStartMinute) { minute -> save({ it.copy(quietStartMinute = minute) }) }
        TimeField("Quiet until", settings.quietEndMinute) { minute -> save({ it.copy(quietEndMinute = minute) }) }
    }
}

private fun clockText(context: Context, minute: Int): String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern(pattern))
}

private fun notificationSettings(context: Context) = Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)
