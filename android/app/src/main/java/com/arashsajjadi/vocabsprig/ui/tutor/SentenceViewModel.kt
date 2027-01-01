package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.SENTENCE_CHECK
import com.arashsajjadi.vocabsprig.learning.SentencePractice
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.session.STARTER_COLLECTION
import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.Evaluation
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.SavedMessage
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.tutor.TutorRequest
import com.arashsajjadi.vocabsprig.tutor.TutorRouting
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import com.arashsajjadi.vocabsprig.tutor.TutorInterrupted
import com.arashsajjadi.vocabsprig.tutor.TutorUnavailable
import com.arashsajjadi.vocabsprig.tutor.Verdict
import com.arashsajjadi.vocabsprig.tutor.WordFacts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class ModelState { CHECKING, UNSUPPORTED, MISSING, DOWNLOADING, STOPPED, TOO_LARGE, UNTESTED, READY }

data class CheckedSentence(
    /** The saved feedback message, so it can be flagged. */
    val id: String,
    val sentence: String,
    val feedback: String,
    /** A model judged it, so it can be flagged. */
    val judged: Boolean,
    /** The learning record this verdict made, withdrawn if it is flagged. */
    val evidence: String? = null,
    val hidden: Boolean = false,
)

data class SentenceUi(
    val loading: Boolean = true,
    val model: ModelState = ModelState.CHECKING,
    /** Which checker is in use and its state, once known. */
    val checker: String? = null,
    val word: WordFacts? = null,
    /** The writing task the learner came from, instead of the word's own objective. */
    val task: String? = null,
    /** Writing handed over from a lesson, shown in the field. */
    val prefill: String = "",
    /** No studied word is ready, so there is nothing to practise yet. */
    val nothingReady: Boolean = false,
    val checked: CheckedSentence? = null,
    val busy: Boolean = false,
    val notice: String? = null,
    val history: Boolean = true,
    /** Sentences checked for this word before this visit. */
    val earlier: List<SavedMessage> = emptyList(),
)

/**
 * Practice in one sentence: the app asks for a sentence with a word, the model on the phone judges it, and the
 * learner may rewrite it. A first sentence with a clear verdict counts toward the word's usage skill only,
 * never toward recall or review dates. The model is released when the screen is left.
 */
class SentenceViewModel(private val graph: AppGraph, private val senseId: String?) : ViewModel() {
    private val tutor = graph.tutor
    private val _ui = MutableStateFlow(SentenceUi())
    val ui: StateFlow<SentenceUi> = _ui.asStateFlow()

    private var thread: String? = null
    private var job: Job? = null
    private var generation = 0
    private var handoff: TutorHandoff? = graph.tutorHandoff?.takeIf { it.senseId == senseId }
    /** Words already offered on this visit, so "Another word" moves on. */
    private val offered = mutableSetOf<String>()
    /** Sentences judged per word on this visit: a rewrite after feedback is not independent evidence. */
    private val judgedSentences = mutableMapOf<String, Int>()
    private var shownAtMs = 0L
    private val opened: Job

    init {
        graph.tutorHandoff = null
        opened = viewModelScope.launch {
            _ui.update { it.copy(history = graph.settings.current().tutorHistory) }
            show(senseId ?: choose())
            handoff?.let { context -> _ui.update { it.copy(task = context.task, prefill = context.attempt.orEmpty()) } }
        }
        refreshModel()
        // A download starting, stopping or ending changes what the screen says about the checker.
        viewModelScope.launch {
            graph.downloads.transfers.states()
                .map { states -> states.mapValues { it.value.javaClass } }
                .distinctUntilChanged()
                .drop(1)
                .collect { refreshModel() }
        }
    }

    /** Checked again whenever the screen returns, for example after installing a model. */
    fun refreshModel() {
        viewModelScope.launch {
            opened.join()
            val transfers = graph.downloads.transfers.states().first()
            val (status, download) = withContext(Dispatchers.IO) {
                tutor.service.status() to modelDownload(tutor.catalog.models, transfers)
            }
            val state = when (status) {
                is TutorStatus.Ready -> ModelState.READY
                TutorStatus.NoModel -> ModelState.MISSING
                TutorStatus.Stopped -> ModelState.STOPPED
                is TutorStatus.TooLittleMemory -> ModelState.TOO_LARGE
                is TutorStatus.Untested -> ModelState.UNTESTED
                TutorStatus.Unsupported, TutorStatus.NoneFits -> ModelState.UNSUPPORTED
            }
            val shown = if (download != null && status !is TutorStatus.Ready) ModelState.DOWNLOADING else state
            _ui.update { it.copy(model = shown, checker = checkerSummary(status, download), loading = false) }
            val attempt = handoff?.attempt
            // Words about self-harm get the reply for that at once, with or without a model.
            if (attempt != null && (shown == ModelState.READY || InputGuard.needsSupport(attempt))) {
                handoff = null
                check(attempt)
            }
        }
    }

    /** Whether practice sentences are kept on this phone. */
    fun keepHistory(on: Boolean) {
        _ui.update { it.copy(history = on) }
        viewModelScope.launch { graph.settings.update { it.copy(tutorHistory = on) } }
    }

    fun next() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            val id = choose()
            if (id == null) {
                notice("No other word is ready yet.")
            } else {
                _ui.update { it.copy(task = null, prefill = "", checked = null, notice = null) }
                show(id)
            }
        }
    }

    fun check(text: String) {
        val sentence = InputGuard.sanitise(text)
        if (sentence.isBlank()) return notice("Write a sentence first.")
        if (_ui.value.busy) return
        start {
            val word = _ui.value.word
            val support = InputGuard.needsSupport(sentence)
            val assessment = if (support) {
                null
            } else {
                val task = _ui.value.task ?: word?.let(Feedback::objective)
                val request = TutorRequest(
                    TutorRouting.checkTask(sentence), sentence, word = word,
                    exercise = task, attempt = sentence,
                )
                tutor.service.assess(request, listOfNotNull(word?.target))
            }
            val feedback = if (assessment == null) InputGuard.SUPPORT_REPLY else Feedback.describe(assessment, word)
            val model = (assessment as? Assessment.Judged)?.model
            val evidence = (assessment as? Assessment.Judged)?.let { record(it.evaluation, word, sentence) }
            save(UUID.randomUUID().toString(), fromLearner = true, text = sentence, modelId = null)
            val id = UUID.randomUUID().toString()
            save(id, fromLearner = false, text = feedback, modelId = model)
            _ui.update {
                it.copy(checked = CheckedSentence(id, sentence, feedback, judged = model != null, evidence = evidence))
            }
        }
    }

    /** Acknowledged at once; the model finishes winding down in the background. */
    fun stop() {
        generation++
        job?.cancel()
        _ui.update { it.copy(busy = false) }
    }

    fun flag(messageId: String, category: String) {
        viewModelScope.launch {
            tutor.threads.flag(messageId, category, hide = true)
            _ui.value.checked?.takeIf { it.id == messageId }?.evidence?.let {
                graph.store.invalidate(it, EVIDENCE_REVISION, category)
            }
            _ui.update { state ->
                val checked = state.checked?.let { if (it.id == messageId) it.copy(hidden = true) else it }
                state.copy(checked = checked, earlier = state.earlier.filterNot { it.id == messageId })
            }
            notice("Hidden. The report stays on this phone; nothing was sent.")
        }
    }

    /** Removes every saved sentence about this word. */
    fun forget() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            thread?.let { graph.sync.data.deleteConversations(listOf(it)) }
            thread = null
            _ui.update { it.copy(earlier = emptyList()) }
        }
    }

    fun dismissNotice() {
        _ui.update { it.copy(notice = null) }
    }

    override fun onCleared() {
        job?.cancel()
        // Nothing else on this screen needs the model; a later visit loads it again.
        tutor.coordinator.closeWhenFree()
    }

    /**
     * A studied word worth using; else a starter word, whose meaning is shown with it; else any other studied one.
     */
    private suspend fun choose(): String? {
        val now = graph.clock.nowMs()
        val practised = tutor.threads.practisedAt() + offered.associateWith { now }
        val states = graph.store.allSenseStates()
        SentencePractice.order(states.values, practised, now)
            .firstOrNull { graph.content.detail(it) != null }
            ?.let { return it }
        val studied = states.values.filter { it.instructedAtMs != null }.sortedByDescending { it.instructedAtMs }
        val starter = graph.content.collectionSenseIds(STARTER_COLLECTION).filter { states[it]?.instructedAtMs == null }
        val usable = (starter + studied.map { it.senseId }).filter { graph.content.detail(it) != null }
        // Once every word has been offered they come round again, so there is always one to write about.
        return usable.firstOrNull { it !in offered }
            ?: usable.randomOrNull()
            ?: graph.content.collectionSenseIds(STARTER_COLLECTION).firstOrNull { graph.content.detail(it) != null }
    }

    /** Shows the word with any sentences saved for it before. */
    private suspend fun show(id: String?) {
        if (id == null) {
            _ui.update { it.copy(nothingReady = true) }
            return
        }
        offered += id
        val word = facts(id) ?: return show(null)
        graph.store.expose(id)
        shownAtMs = graph.clock.nowMs()
        val saved = if (_ui.value.history) tutor.threads.latest(id) else null
        thread = saved?.first
        _ui.update { it.copy(word = word, earlier = saved?.second.orEmpty(), nothingReady = false) }
    }

    /** Records what a clear verdict shows about using the word; returns the record's id, or null. */
    private suspend fun record(evaluation: Evaluation, word: WordFacts?, sentence: String): String? {
        word ?: return null
        val used = Verdict.wordUse(evaluation, Verdict.expectedClass(word.pos), sentence, word.target) ?: return null
        val attempt = judgedSentences.merge(word.senseId, 1, Int::plus) ?: 1
        val questionId = "sentence:${UUID.randomUUID()}"
        val now = graph.clock.nowMs()
        graph.store.recordAnswer(
            AnswerInput(
                senseId = word.senseId, senseRevision = graph.content.sense(word.senseId)?.revision ?: 1,
                questionId = questionId, questionRevision = EVIDENCE_REVISION, exercise = SENTENCE_CHECK,
                channel = null, skill = Skill.USAGE, purpose = Purpose.PRACTICE,
                result = if (used) AnswerResult.CORRECT else AnswerResult.INCORRECT,
                hintUsed = false, attemptIndex = attempt, independent = true,
                activeMs = (now - shownAtMs).coerceIn(0, MAX_ACTIVE_MS), stemId = "sentence:${word.senseId}",
                responseMode = "written", attemptToken = questionId,
            ),
        )
        shownAtMs = now
        return questionId
    }

    private fun start(work: suspend () -> Unit) {
        _ui.update { it.copy(busy = true, notice = null) }
        val mine = ++generation
        job = viewModelScope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                fail(failure)
            } finally {
                // A stopped check can finish after the next one started; only the current one is done.
                if (mine == generation) _ui.update { it.copy(busy = false) }
            }
        }
    }

    private fun fail(failure: Exception) {
        when (failure) {
            is TutorInterrupted -> notice(failure.message.orEmpty())
            is TutorUnavailable -> {
                notice("No sentence checker is ready.")
                refreshModel()
            }
            else -> notice("That didn't work. You can try again, or carry on without the checker.")
        }
    }

    private fun notice(text: String) {
        _ui.update { it.copy(notice = text) }
    }

    private suspend fun save(id: String, fromLearner: Boolean, text: String, modelId: String?) {
        if (!_ui.value.history) return
        val word = _ui.value.word ?: return
        val conversation = thread ?: tutor.threads.create(word.senseId, word.lemma).also { thread = it }
        tutor.threads.add(
            conversation,
            SavedMessage(id, fromLearner, text, graph.clock.nowMs(), modelId),
            promptVersion = modelId?.let { tutor.service.promptVersion },
        )
    }

    private suspend fun facts(id: String): WordFacts? {
        val detail = graph.content.detail(id) ?: return null
        val sense = detail.sense
        return WordFacts(
            senseId = sense.id, lemma = sense.lemma, pos = sense.pos, meaning = sense.definition,
            example = detail.studyExamples.firstOrNull(), collocations = detail.collocations,
            usageNote = sense.usageNote, forms = sense.forms,
        )
    }

    companion object {
        private const val EVIDENCE_REVISION = 1
        private const val MAX_ACTIVE_MS = 5 * 60_000L
    }
}
