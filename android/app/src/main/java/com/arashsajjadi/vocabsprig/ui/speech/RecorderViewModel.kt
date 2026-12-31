package com.arashsajjadi.vocabsprig.ui.speech

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.speech.AudioCheck
import com.arashsajjadi.vocabsprig.speech.Capture
import com.arashsajjadi.vocabsprig.speech.Pcm
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What an offline recogniser made of the recording. It says nothing about pronunciation quality. */
sealed interface Heard {
    data object Listening : Heard
    data object Failed : Heard
    data class Words(val text: String) : Heard
}

sealed interface RecordState {
    data object Idle : RecordState
    data class Recording(val elapsedMs: Long, val level: Float, val maxMs: Long) : RecordState
    data class Recorded(val pcm: Pcm, val check: AudioCheck, val interrupted: Boolean, val heard: Heard? = null) : RecordState
    /** The learner declined the microphone. */
    data object Denied : RecordState
    data object Unavailable : RecordState
}

/**
 * One recording at a time, kept only in memory: it survives rotation and is dropped when the learner moves to
 * another item or leaves the screen.
 */
class RecorderViewModel(private val graph: AppGraph) : ViewModel() {
    private val speech = graph.speech
    private val _state = MutableStateFlow<RecordState>(RecordState.Idle)
    val state: StateFlow<RecordState> = _state.asStateFlow()
    private var key: String? = null
    private var recording: Job? = null
    private var playing: Job? = null
    private var listening: Job? = null

    /** Which task the recording belongs to; a different one discards it. */
    fun bind(task: String) {
        if (task == key) return
        key = task
        discard()
    }

    fun start(maxSeconds: Int) {
        if (recording?.isActive == true) return
        stopPlayback()
        speech.stop() // Nothing the app says should end up in the recording.
        listening?.cancel()
        _state.value = RecordState.Recording(0, 0f, maxSeconds * 1000L)
        recording = viewModelScope.launch {
            val meter = launch {
                speech.recorder.level.collect { level ->
                    _state.update {
                        if (it is RecordState.Recording) it.copy(elapsedMs = level.elapsedMs, level = level.level) else it
                    }
                }
            }
            val capture = try {
                speech.recorder.record(maxSeconds)
            } finally {
                meter.cancel()
            }
            _state.value = when (capture) {
                is Capture.Done -> RecordState.Recorded(capture.pcm, capture.check, capture.interrupted)
                Capture.Unavailable -> RecordState.Unavailable
            }
        }
    }

    fun stop() = speech.recorder.stop()

    fun denied() {
        _state.value = RecordState.Denied
    }

    fun discard() {
        recording?.cancel()
        listening?.cancel()
        stopPlayback()
        _state.value = RecordState.Idle
    }

    fun playRecording() {
        val pcm = (_state.value as? RecordState.Recorded)?.pcm ?: return
        stopPlayback()
        playing = viewModelScope.launch { speech.play(pcm) }
    }

    /** The model voice, a short pause, then the learner's own recording. */
    fun compare(model: String) {
        val pcm = (_state.value as? RecordState.Recorded)?.pcm ?: return
        stopPlayback()
        playing = viewModelScope.launch {
            speech.speakAndWait(model)
            delay(PAUSE_MS)
            speech.play(pcm)
        }
    }

    fun transcribe() {
        val recorded = _state.value as? RecordState.Recorded ?: return
        if (recorded.heard == Heard.Listening) return
        _state.value = recorded.copy(heard = Heard.Listening)
        listening = viewModelScope.launch {
            val heard = speech.transcribe(recorded.pcm)?.let { Heard.Words(it) } ?: Heard.Failed
            _state.update { if (it is RecordState.Recorded && it.pcm === recorded.pcm) it.copy(heard = heard) else it }
        }
    }

    /** Stops only what this recorder is playing, never a lesson's own audio. */
    private fun stopPlayback() {
        if (playing?.isActive != true) return
        playing?.cancel()
        speech.stop()
    }

    override fun onCleared() = discard()

    private companion object {
        const val PAUSE_MS = 400L
    }
}
