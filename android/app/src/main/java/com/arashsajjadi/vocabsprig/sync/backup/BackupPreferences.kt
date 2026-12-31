package com.arashsajjadi.vocabsprig.sync.backup

import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
import kotlinx.serialization.Serializable

/**
 * The preferences worth carrying to another device. Choices tied to one device, such as the voice or
 * screen-time access, stay behind, and reminders are never switched on without asking.
 */
@Serializable
data class BackupPreferences(
    val theme: String,
    val speechRate: Float,
    val autoPlayAudio: Boolean,
    val wakeMinute: Int,
    val sleepMinute: Int,
    val remindersEnabled: Boolean,
    val remindersPerDay: Int,
    val quietStartMinute: Int,
    val quietEndMinute: Int,
    val rewardsEnabled: Boolean,
    val estimatedBand: Int? = null,
    val placementCheckedAt: Long? = null,
    val tutorHistory: Boolean = true,
) {
    /** Applies the carried values, bounded, on top of what this device already has. */
    fun applyTo(current: Settings): Settings = current.copy(
        onboarded = true,
        theme = ThemeMode.entries.firstOrNull { it.name == theme } ?: current.theme,
        speechRate = speechRate.takeIf { it in 0.25f..3f } ?: current.speechRate,
        autoPlayAudio = autoPlayAudio,
        wakeMinute = wakeMinute.minuteOr(current.wakeMinute),
        sleepMinute = sleepMinute.minuteOr(current.sleepMinute),
        remindersEnabled = false,
        remindersPerDay = remindersPerDay.coerceIn(0, 10),
        quietStartMinute = quietStartMinute.minuteOr(current.quietStartMinute),
        quietEndMinute = quietEndMinute.minuteOr(current.quietEndMinute),
        rewardsEnabled = rewardsEnabled,
        estimatedBand = estimatedBand,
        placementCheckedAt = placementCheckedAt,
        tutorHistory = tutorHistory,
    )

    private fun Int.minuteOr(fallback: Int) = if (this in 0 until 24 * 60) this else fallback

    companion object {
        fun of(s: Settings) = BackupPreferences(
            s.theme.name, s.speechRate, s.autoPlayAudio, s.wakeMinute, s.sleepMinute, s.remindersEnabled,
            s.remindersPerDay, s.quietStartMinute, s.quietEndMinute, s.rewardsEnabled, s.estimatedBand,
            s.placementCheckedAt, s.tutorHistory,
        )
    }
}
