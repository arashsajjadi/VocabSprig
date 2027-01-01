package com.arashsajjadi.vocabsprig.ui.session

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.Rating
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionView
import com.arashsajjadi.vocabsprig.session.WritingDraft
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.ui.common.studyTimer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class SessionUiState(
    val view: SessionView? = null,
    val busy: Boolean = true,
    val finished: Boolean = false,
    val missing: Boolean = false,
    val canSpeak: Boolean = false,
    /** The last item was skipped; said once on the next. */
    val skipped: Boolean = false,
)

class SessionViewModel(private val graph: AppGraph, private val sessionId: String) : ViewModel() {
    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val actions = Mutex()
    private var shownAt = SystemClock.elapsedRealtime()
    private var shownKey: String? = null
    /** When the app left the screen, so that time away is not counted as time on the item. */
    private var awayAt: Long? = null

    // Foreground study time: segments end on leaving the screen or after 90 s without interaction.
    val studyTime = studyTimer(graph)

    init {
        viewModelScope.launch {
            // Wait briefly, so a listening passage isn't shown as text while the voice is still being checked.
            val ready = withTimeoutOrNull(VOICE_WAIT_MS) { graph.speech.canSpeakNow() }
            _state.value = _state.value.copy(canSpeak = ready == true)
            refresh()
            graph.speech.canSpeak.collect { available ->
                if (available || graph.speaker.status.value != VoiceStatus.STARTING) {
                    _state.value = _state.value.copy(canSpeak = available)
                }
            }
        }
    }

    /** [skipped] changes with the item, so that the notice never shows over the one just skipped. */
    private suspend fun refresh(skipped: Boolean = false) {
        val view = graph.sessions.view(sessionId)
        if (view == null) {
            _state.value = _state.value.copy(busy = false, missing = true, skipped = false)
            return
        }
        _state.value = _state.value.copy(view = view, busy = false, finished = view.item == null, skipped = skipped)
        onShown(view)
    }

    private suspend fun onShown(view: SessionView) {
        val item = view.item
        val key = "${view.position}:${(item as? ItemView.Question)?.state?.attemptIndex}"
        if (key == shownKey) return
        shownKey = key
        shownAt = SystemClock.elapsedRealtime()
        if (awayAt != null) awayAt = shownAt
        if (!graph.settings.current().autoPlayAudio) return
        when (item) {
            is ItemView.Question -> if (item.feedback == null) item.exercise.payload.audio?.let { speak(it, word = item.sense) }
            else -> Unit
        }
    }

    private fun act(skipped: Boolean = false, block: suspend () -> Unit) {
        interaction()
        val shown = _state.value.view?.position
        viewModelScope.launch {
            actions.withLock {
                // A second tap meant for the item that was on screen must not act on the next one.
                if (_state.value.view?.position != shown) return@withLock
                block()
                refresh(skipped)
            }
        }
    }

    private fun elapsed(): Long = SystemClock.elapsedRealtime() - shownAt

    fun answer(response: Response, guessed: Boolean = false) = act {
        graph.sessions.answer(sessionId, response, elapsed(), canListen = _state.value.canSpeak, guessed = guessed)
    }
    fun proceed(rating: Rating? = null) = act {
        graph.speech.stop()
        graph.sessions.proceed(sessionId, rating)
    }
    fun retry() = act { graph.sessions.retry(sessionId) }
    fun hint() = act { graph.sessions.hint(sessionId) }
    fun skip() = act(skipped = true) {
        graph.speech.stop()
        graph.sessions.skip(sessionId)
    }
    fun report(category: String, note: String?) = act { graph.sessions.report(sessionId, category, note) }
    fun studied() = act { graph.sessions.studied(sessionId) }
    fun claimKnown() = act { graph.sessions.claimKnown(sessionId) }
    fun save(senseId: String, saved: Boolean) = act { graph.store.setSaved(senseId, saved) }
    fun productionDone(spoken: Boolean) = act { graph.sessions.productionDone(sessionId, spoken, elapsed()) }

    /** Saved in order on a scope that outlives the screen, so leaving never drops the last words. */
    fun saveDraft(token: String, draft: WritingDraft) {
        interaction()
        graph.scope.launch(draftWrites) { graph.sessions.saveDraft(sessionId, token, draft) }
    }

    fun speak(text: String, slow: Boolean = false, word: Sense? = null) {
        interaction()
        graph.speech.speak(text, slow, word)
    }

    fun interaction() = studyTime.touch()

    fun onForeground() {
        awayAt?.let { shownAt += SystemClock.elapsedRealtime() - it }
        awayAt = null
        interaction()
    }

    fun onBackground() {
        if (awayAt == null) awayAt = SystemClock.elapsedRealtime()
        graph.speaker.stop()
        studyTime.pause()
    }

    /** Ends the session early; answered items stay, the rest are not counted. */
    /** Leaves the session open so it can be continued from Today. */
    fun pause(onDone: () -> Unit) {
        graph.speaker.stop()
        onBackground()
        viewModelScope.launch {
            actions.withLock { graph.sessions.interrupt(sessionId) }
            onDone()
        }
    }

    fun stop(onDone: () -> Unit) {
        graph.speaker.stop()
        onBackground()
        viewModelScope.launch {
            actions.withLock { graph.sessions.finish(sessionId) }
            onDone()
        }
    }

    override fun onCleared() {
        onBackground()
    }

    private val draftWrites = Dispatchers.Default.limitedParallelism(1)

    private companion object {
        const val VOICE_WAIT_MS = 5_000L
    }
}

/** Exercises that play sound. */
val ExerciseType.usesAudio: Boolean
    get() = this == ExerciseType.LISTEN_AND_CHOOSE || this == ExerciseType.DICTATION ||
        this == ExerciseType.LISTEN_AND_COMPLETE || this == ExerciseType.MINIMAL_PAIRS
