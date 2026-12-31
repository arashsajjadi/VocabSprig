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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.BuildConfig
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.reminders.ReminderNotifier
import com.arashsajjadi.vocabsprig.reminders.ReminderPrefs
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.TimeField
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The opt-in switch. Notification permission is asked here and nowhere else. */
@Composable
fun ReminderOptIn(graph: AppGraph) {
    val context = LocalContext.current
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val scope = rememberCoroutineScope()
    var denied by rememberSaveable { mutableStateOf(false) }
    val canPost by loadOnResume(settings.remindersEnabled) { ReminderNotifier(context).canPost() }

    fun set(enabled: Boolean) {
        scope.launch {
            graph.settings.update { it.copy(remindersEnabled = enabled) }
            graph.reminders.refresh()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) set(true)
    }

    SwitchRow(
        "Remind me when study is waiting", settings.remindersEnabled,
        { on ->
            val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else set(on)
        },
        detail = "Off until you turn it on. At most two a day, never in quiet hours.",
    )
    val blocked = settings.remindersEnabled && canPost == false
    if (blocked || (denied && !settings.remindersEnabled)) {
        Secondary("Notifications are not allowed for VocabSprig, so no reminder can appear.")
        SecondaryButton("Open notification settings", { context.startActivity(notificationSettings(context)) })
    }
}

/** U23 reminders: times, quiet hours, days, this device, and the optional screen estimate. */
@Composable
fun RemindersSection(graph: AppGraph) {
    val context = LocalContext.current
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val prefs by graph.reminderPrefs.flow.collectAsStateWithLifecycle(ReminderPrefs())
    val scope = rememberCoroutineScope()
    val times by produceState(emptyList<Int>(), settings, prefs) { value = graph.reminders.times() }

    fun settings(change: (Settings) -> Settings) {
        scope.launch {
            graph.settings.update(change)
            graph.reminders.refresh()
        }
    }
    fun prefs(change: (ReminderPrefs) -> ReminderPrefs) {
        scope.launch {
            graph.reminderPrefs.update(change)
            graph.reminders.refresh()
        }
    }
    // Waking hours are edited elsewhere on this screen.
    LaunchedEffect(settings.wakeMinute, settings.sleepMinute) { graph.reminders.refresh() }

    SectionTitle("Reminders")
    ReminderOptIn(graph)
    if (!settings.remindersEnabled) return

    ChoiceRow("Up to two a day", settings.remindersPerDay == 2, { settings { it.copy(remindersPerDay = 2) } })
    ChoiceRow("One a day", settings.remindersPerDay == 1, { settings { it.copy(remindersPerDay = 1) } })
    ChoiceRow("None for now", settings.remindersPerDay == 0, { settings { it.copy(remindersPerDay = 0) } })
    TimeField("First reminder", prefs.firstMinute) { minute -> prefs { it.copy(firstMinute = minute) } }
    if (settings.remindersPerDay == 2) {
        TimeField("Second reminder", prefs.secondMinute) { minute -> prefs { it.copy(secondMinute = minute) } }
    }
    TimeField("Quiet hours from", settings.quietStartMinute) { minute -> settings { it.copy(quietStartMinute = minute) } }
    TimeField("Quiet hours until", settings.quietEndMinute) { minute -> settings { it.copy(quietEndMinute = minute) } }
    if (settings.remindersPerDay > 0) {
        val shown = times.joinToString(" and ") { clockText(context, it) }
        Secondary(
            if (times.isEmpty()) "Your waking and quiet hours leave no time for a reminder."
            else "Reminders come at $shown, inside your waking hours and outside quiet hours, at least two hours " +
                "apart. Android may deliver one late; after 90 minutes it is dropped.",
        )
    }

    SwitchRow("On my study days", prefs.daysMask == null, { on ->
        prefs { it.copy(daysMask = if (on) null else ALL_DAYS) }
    })
    prefs.daysMask?.let { mask -> DayChips(mask) { changed -> prefs { it.copy(daysMask = changed) } } }
    SwitchRow(
        "Around the time I usually study", prefs.followRoutine, { on -> prefs { it.copy(followRoutine = on) } },
        detail = "Uses only when you answered in this app. Needs three study days.",
    )
    SwitchRow(
        "This device sends reminders", prefs.primaryDevice, { on -> prefs { it.copy(primaryDevice = on) } },
        detail = "Use one device for reminders. If your devices are apart, this one may not know what you did " +
            "on another.",
    )
    ScreenEstimate(graph, settings) { change -> settings(change) }
    if (BuildConfig.DEBUG) Secondary("Last evaluation: ${prefs.lastDecision ?: "none yet"}")
}

@Composable
private fun DayChips(mask: Int, onChange: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        DayOfWeek.entries.forEach { day ->
            val bit = 1 shl (day.value - 1)
            FilterChip(
                selected = mask and bit != 0,
                onClick = { onChange(mask xor bit) },
                label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) },
                modifier = Modifier.semantics {
                    contentDescription = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                },
            )
        }
    }
}

/** Behind a disclosure, with the breadth of the access explained before it can be granted. */
@Composable
private fun ScreenEstimate(graph: AppGraph, settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val prefs by graph.reminderPrefs.flow.collectAsStateWithLifecycle(ReminderPrefs())
    var open by rememberSaveable { mutableStateOf(false) }
    val granted by loadOnResume(settings.screenTimeEstimate) {
        graph.screenActivity.granted().also { graph.reminders.refresh() }
    }
    LinkButton(if (open) "Hide screen routine estimate" else "Advanced: screen routine estimate", { open = !open })
    if (!open) return
    if (!graph.screenActivity.supported) {
        Secondary("Not available on this Android version.")
        return
    }
    Secondary(
        "Optional and off unless you turn it on. Android's Usage Access is a broad permission: it lets an app " +
            "see which apps you use and when. VocabSprig reads only when the screen turns on or off, keeps just " +
            "the hours you are usually active, and uses them to move reminders by up to two hours. It never keeps " +
            "app names, ignores quiet hours and draws no conclusion about sleep. The hours are deleted when you " +
            "turn this off or withdraw access.",
    )
    SwitchRow("Use my screen routine", settings.screenTimeEstimate, { on ->
        update { it.copy(screenTimeEstimate = on) }
        if (on && !graph.screenActivity.granted()) context.startActivity(graph.screenActivity.settingsIntent())
    })
    if (!settings.screenTimeEstimate) return
    if (granted != true) {
        Secondary("Waiting for Usage Access for VocabSprig in system settings.")
        SecondaryButton("Open Usage Access settings", { context.startActivity(graph.screenActivity.settingsIntent()) })
    } else {
        Secondary(prefs.activeHours?.let { "Usually active: ${hours(it)}." } ?: "Not enough days of screen history yet.")
    }
}

/** Contiguous active hours as ranges, for example 07–09 and 18–22. */
private fun hours(mask: Int): String {
    val ranges = mutableListOf<String>()
    var start: Int? = null
    for (hour in 0..24) {
        val on = hour < 24 && mask and (1 shl hour) != 0
        if (on && start == null) start = hour
        if (!on && start != null) {
            ranges += "%02d–%02d".format(start, hour)
            start = null
        }
    }
    return if (ranges.isEmpty()) "no hour on most days" else ranges.joinToString()
}

private fun clockText(context: Context, minute: Int): String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern(pattern))
}

private fun notificationSettings(context: Context) = Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)

private const val ALL_DAYS = 0x7F
