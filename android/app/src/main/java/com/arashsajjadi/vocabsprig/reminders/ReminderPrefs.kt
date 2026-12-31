package com.arashsajjadi.vocabsprig.reminders

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Reminder choices and bookkeeping for this device. Never synchronised or exported. */
data class ReminderPrefs(
    val primaryDevice: Boolean = true,
    val firstMinute: Int = 18 * 60,
    val secondMinute: Int = 20 * 60,
    /** Reminder weekdays, Monday bit 0; null follows the goal's study days. */
    val daysMask: Int? = null,
    val followRoutine: Boolean = false,
    val snoozeUntilMs: Long? = null,
    val postedAtMs: List<Long> = emptyList(),
    val lastShownMs: Long? = null,
    /** Derived from screen events only; removed when the estimate is off or access is withdrawn. */
    val activeHours: Int? = null,
    val activeHoursDay: Long? = null,
    val lastDecision: String? = null,
)

private val Context.reminderData by preferencesDataStore(name = "reminders")

class ReminderPrefsStore(private val context: Context) {
    val flow: Flow<ReminderPrefs> = context.reminderData.data.map(::read)

    suspend fun current(): ReminderPrefs = flow.first()

    suspend fun update(change: (ReminderPrefs) -> ReminderPrefs) {
        context.reminderData.edit { write(it, change(read(it))) }
    }

    private fun read(p: Preferences): ReminderPrefs {
        val d = ReminderPrefs()
        return ReminderPrefs(
            primaryDevice = p[PRIMARY] ?: d.primaryDevice,
            firstMinute = p[FIRST] ?: d.firstMinute,
            secondMinute = p[SECOND] ?: d.secondMinute,
            daysMask = p[DAYS],
            followRoutine = p[ROUTINE] ?: d.followRoutine,
            snoozeUntilMs = p[SNOOZE],
            postedAtMs = p[POSTED]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty(),
            lastShownMs = p[SHOWN],
            activeHours = p[ACTIVE_HOURS],
            activeHoursDay = p[ACTIVE_DAY],
            lastDecision = p[LAST],
        )
    }

    private fun write(p: MutablePreferences, s: ReminderPrefs) {
        p[PRIMARY] = s.primaryDevice
        p[FIRST] = s.firstMinute
        p[SECOND] = s.secondMinute
        s.daysMask?.let { p[DAYS] = it } ?: p.remove(DAYS)
        p[ROUTINE] = s.followRoutine
        s.snoozeUntilMs?.let { p[SNOOZE] = it } ?: p.remove(SNOOZE)
        p[POSTED] = s.postedAtMs.takeLast(KEPT_POSTS).joinToString(",")
        s.lastShownMs?.let { p[SHOWN] = it } ?: p.remove(SHOWN)
        s.activeHours?.let { p[ACTIVE_HOURS] = it } ?: p.remove(ACTIVE_HOURS)
        s.activeHoursDay?.let { p[ACTIVE_DAY] = it } ?: p.remove(ACTIVE_DAY)
        s.lastDecision?.let { p[LAST] = it } ?: p.remove(LAST)
    }

    private companion object {
        const val KEPT_POSTS = 8
        val PRIMARY = booleanPreferencesKey("primary_device")
        val FIRST = intPreferencesKey("first_minute")
        val SECOND = intPreferencesKey("second_minute")
        val DAYS = intPreferencesKey("days")
        val ROUTINE = booleanPreferencesKey("follow_routine")
        val SNOOZE = longPreferencesKey("snooze_until")
        val POSTED = stringPreferencesKey("posted")
        val SHOWN = longPreferencesKey("last_shown")
        val ACTIVE_HOURS = intPreferencesKey("active_hours")
        val ACTIVE_DAY = longPreferencesKey("active_hours_day")
        val LAST = stringPreferencesKey("last_decision")
    }
}
