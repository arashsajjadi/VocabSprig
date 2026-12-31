package com.arashsajjadi.vocabsprig

import android.app.Application
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.DeviceClock
import com.arashsajjadi.vocabsprig.data.SettingsStore
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.session.Capabilities
import com.arashsajjadi.vocabsprig.session.SessionEngine
import com.arashsajjadi.vocabsprig.speech.Speaker
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull

/** The app's small object graph. Everything heavy is created on first use. */
class AppGraph(application: Application, val clock: AppClock = DeviceClock) {
    val app: Application = application
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val learnerDatabase by lazy { LearnerDatabase.open(application) }
    val store by lazy { LearnerStore(learnerDatabase, clock) }
    val content by lazy { ContentRepository(application, learnerDatabase.dao(), learnerDatabase.sources()) }
    val settings by lazy { SettingsStore(application) }
    val speaker by lazy { Speaker(application) }
    val sessions by lazy {
        SessionEngine(store, content, learnerDatabase.dao(), clock, capabilities = ::capabilities)
    }

    private suspend fun capabilities(): Capabilities {
        val voice = withTimeoutOrNull(VOICE_TIMEOUT_MS) { speaker.awaitReady() }
        val band = settings.current().estimatedBand ?: TierProbe.START_BAND
        return Capabilities(canSpeak = voice == VoiceStatus.READY, estimatedBand = band)
    }

    private companion object {
        const val VOICE_TIMEOUT_MS = 3_000L
    }
}
