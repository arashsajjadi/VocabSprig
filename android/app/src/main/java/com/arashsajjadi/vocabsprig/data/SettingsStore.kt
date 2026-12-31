package com.arashsajjadi.vocabsprig.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Device-local preferences. They are never synchronised; a backup carries only the portable ones. */
data class Settings(
    val onboarded: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val speechRate: Float = 1.0f,
    val autoPlayAudio: Boolean = true,
    /** Chosen offline voice; null picks the best one for the dialect. */
    val voiceName: String? = null,
    /** An installed embedded voice as "pack:speaker", used instead of the phone's voice. */
    val neuralVoice: String? = null,
    /** The installed recogniser to use; otherwise the first one. */
    val recogniser: String? = null,
    /** Usual waking and sleeping times in minutes after midnight; may cross midnight. */
    val wakeMinute: Int = 7 * 60,
    val sleepMinute: Int = 23 * 60,
    val remindersEnabled: Boolean = false,
    val remindersPerDay: Int = 2,
    val quietStartMinute: Int = 21 * 60,
    val quietEndMinute: Int = 8 * 60,
    val screenTimeEstimate: Boolean = false,
    val rewardsEnabled: Boolean = true,
    /** Estimated band from placement, or null before it. */
    val estimatedBand: Int? = null,
    val placementCheckedAt: Long? = null,
    /** Whether tutor threads are kept on this phone. */
    val tutorHistory: Boolean = true,
)

private val Context.settingsData by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    val flow: Flow<Settings> = context.settingsData.data.map(::read)

    suspend fun current(): Settings = flow.first()

    suspend fun update(change: (Settings) -> Settings) {
        context.settingsData.edit { preferences -> write(preferences, change(read(preferences))) }
    }

    /** Forgets every preference, for erasing all data. */
    suspend fun clear() {
        context.settingsData.edit { it.clear() }
    }

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            onboarded = p[ONBOARDED] ?: d.onboarded,
            theme = p[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            speechRate = p[RATE] ?: d.speechRate,
            autoPlayAudio = p[AUTOPLAY] ?: d.autoPlayAudio,
            voiceName = p[VOICE],
            neuralVoice = p[NEURAL_VOICE],
            recogniser = p[RECOGNISER],
            wakeMinute = p[WAKE] ?: d.wakeMinute,
            sleepMinute = p[SLEEP] ?: d.sleepMinute,
            remindersEnabled = p[REMINDERS] ?: d.remindersEnabled,
            remindersPerDay = p[PER_DAY] ?: d.remindersPerDay,
            quietStartMinute = p[QUIET_START] ?: d.quietStartMinute,
            quietEndMinute = p[QUIET_END] ?: d.quietEndMinute,
            screenTimeEstimate = p[SCREEN_TIME] ?: d.screenTimeEstimate,
            rewardsEnabled = p[REWARDS] ?: d.rewardsEnabled,
            estimatedBand = p[BAND],
            placementCheckedAt = p[PLACED_AT],
            tutorHistory = p[TUTOR_HISTORY] ?: d.tutorHistory,
        )
    }

    private fun write(p: MutablePreferences, s: Settings) {
        p[ONBOARDED] = s.onboarded
        p[THEME] = s.theme.name
        p[RATE] = s.speechRate
        p[AUTOPLAY] = s.autoPlayAudio
        s.voiceName?.let { p[VOICE] = it } ?: p.remove(VOICE)
        s.neuralVoice?.let { p[NEURAL_VOICE] = it } ?: p.remove(NEURAL_VOICE)
        s.recogniser?.let { p[RECOGNISER] = it } ?: p.remove(RECOGNISER)
        p[WAKE] = s.wakeMinute
        p[SLEEP] = s.sleepMinute
        p[REMINDERS] = s.remindersEnabled
        p[PER_DAY] = s.remindersPerDay
        p[QUIET_START] = s.quietStartMinute
        p[QUIET_END] = s.quietEndMinute
        p[SCREEN_TIME] = s.screenTimeEstimate
        p[REWARDS] = s.rewardsEnabled
        s.estimatedBand?.let { p[BAND] = it } ?: p.remove(BAND)
        s.placementCheckedAt?.let { p[PLACED_AT] = it } ?: p.remove(PLACED_AT)
        p[TUTOR_HISTORY] = s.tutorHistory
    }

    private companion object {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val THEME = stringPreferencesKey("theme")
        val RATE = floatPreferencesKey("speech_rate")
        val AUTOPLAY = booleanPreferencesKey("auto_play_audio")
        val VOICE = stringPreferencesKey("voice")
        val NEURAL_VOICE = stringPreferencesKey("neural_voice")
        val RECOGNISER = stringPreferencesKey("recogniser")
        val WAKE = intPreferencesKey("wake_minute")
        val SLEEP = intPreferencesKey("sleep_minute")
        val REMINDERS = booleanPreferencesKey("reminders")
        val PER_DAY = intPreferencesKey("reminders_per_day")
        val QUIET_START = intPreferencesKey("quiet_start")
        val QUIET_END = intPreferencesKey("quiet_end")
        val SCREEN_TIME = booleanPreferencesKey("screen_time_estimate")
        val REWARDS = booleanPreferencesKey("rewards")
        val BAND = intPreferencesKey("estimated_band")
        val PLACED_AT = longPreferencesKey("placed_at")
        val TUTOR_HISTORY = booleanPreferencesKey("tutor_history")
    }
}
