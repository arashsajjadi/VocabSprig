package com.arashsajjadi.vocabsprig

import android.app.Application
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.DeviceClock
import com.arashsajjadi.vocabsprig.data.SettingsStore
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.sources.ImportStaging
import com.arashsajjadi.vocabsprig.data.sources.SourceRepository
import com.arashsajjadi.vocabsprig.data.sources.TrustList
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.reminders.ReminderEngine
import com.arashsajjadi.vocabsprig.reminders.ReminderNotifier
import com.arashsajjadi.vocabsprig.reminders.ReminderPrefsStore
import com.arashsajjadi.vocabsprig.reminders.ReminderScheduler
import com.arashsajjadi.vocabsprig.reports.ReportService
import com.arashsajjadi.vocabsprig.session.Capabilities
import com.arashsajjadi.vocabsprig.session.SessionEngine
import com.arashsajjadi.vocabsprig.speech.Speaker
import com.arashsajjadi.vocabsprig.speech.SpeechService
import com.arashsajjadi.vocabsprig.tutor.FeedbackSetup
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.sync.SyncModule
import com.arashsajjadi.vocabsprig.tutor.ResourceCoordinator
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/** The app's small object graph. Everything heavy is created on first use. */
class AppGraph(application: Application, val clock: AppClock = DeviceClock) {
    val app: Application = application
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val learnerDatabase by lazy { LearnerDatabase.open(application) }
    val store by lazy { LearnerStore(learnerDatabase, clock) }
    val content by lazy { ContentRepository(application, learnerDatabase.dao(), learnerDatabase.sources()) }
    val settings by lazy { SettingsStore(application) }
    val speaker by lazy {
        Speaker(application).also { speaker ->
            // Read in the variety of English the learner chose for their goal.
            scope.launch(Dispatchers.Main) {
                store.activeGoalFlow().collect { goal -> goal?.let { speaker.dialect = Locale.forLanguageTag(it.dialect) } }
            }
        }
    }
    val reports by lazy { ReportService(store, content, learnerDatabase.dao(), clock) }
    val reminderPrefs by lazy { ReminderPrefsStore(application) }
    val reminders by lazy {
        ReminderEngine(
            settings, reminderPrefs, store, learnerDatabase.dao(), reports,
            ReminderNotifier(application), ReminderScheduler(application), clock,
            appVisible = { appVisible },
        )
    }
    /** Set by the activity while it is on screen. */
    @Volatile var appVisible = false
    /** Set when a reminder asks for a short review; the navigation starts it once. */
    val shortReviewRequested = MutableStateFlow(false)
    val sync by lazy { SyncModule(this) }
    /** Tutor, voices and recognisers share it, so only one model is in memory at a time. */
    private val coordinatorModels = lazy { ResourceCoordinator(scope) }
    val coordinator by coordinatorModels
    val speech by lazy { SpeechService(application, scope, coordinator, speaker, settings) }
    /** Replaced by tests before first use, because they cannot load a real model. */
    var tutorFactory: () -> TutorModule = { TutorModule(this) }
    private val tutorModule = lazy { tutorFactory() }
    val tutor by tutorModule
    /** Replaced by tests before first use, so nothing reaches the network. */
    var downloadsFactory: () -> Downloads = { Downloads(this) }
    val downloads by lazy { downloadsFactory() }
    val feedback by lazy { FeedbackSetup(this) }
    /** Context handed to the tutor screen; learner text never goes into navigation arguments. */
    var tutorHandoff: TutorHandoff? = null

    /** Stops speech and frees any model in memory. */
    fun releaseModels() {
        if (coordinatorModels.isInitialized()) coordinator.release()
    }
    val sessions by lazy {
        SessionEngine(store, content, learnerDatabase.dao(), clock, capabilities = ::capabilities)
    }

    val sources by lazy {
        SourceRepository(learnerDatabase, store, content, clock, trust = { trustList }, freeBytes = { app.filesDir.usableSpace })
    }
    val importStaging by lazy { ImportStaging(File(app.noBackupFilesDir, "import")) }

    private val trustList by lazy {
        app.assets.open(TrustList.ASSET).bufferedReader().use { TrustList.parse(it.readText()) }
    }

    private suspend fun capabilities(): Capabilities {
        val voice = withTimeoutOrNull(VOICE_TIMEOUT_MS) { speech.canSpeakNow() }
        val band = settings.current().estimatedBand ?: TierProbe.START_BAND
        return Capabilities(canSpeak = voice == true, estimatedBand = band)
    }

    private companion object {
        const val VOICE_TIMEOUT_MS = 3_000L
    }
}
