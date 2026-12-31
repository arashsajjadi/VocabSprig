package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.OutputGuard
import com.arashsajjadi.vocabsprig.tutor.SavedMessage
import com.arashsajjadi.vocabsprig.tutor.Turn
import com.arashsajjadi.vocabsprig.tutor.TutorBusy
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.tutor.TutorRequest
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import com.arashsajjadi.vocabsprig.tutor.TutorStopped
import com.arashsajjadi.vocabsprig.tutor.TutorTask
import com.arashsajjadi.vocabsprig.tutor.TutorUnavailable
import com.arashsajjadi.vocabsprig.tutor.WordFacts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class ChatMessage(
    val id: String,
    val fromLearner: Boolean,
    val text: String,
    val pending: Boolean = false,
    /** Model answers can be flagged; fixed app messages cannot. */
    val flaggable: Boolean = false,
)

enum class ModelState { CHECKING, UNSUPPORTED, MISSING, READY }

enum class QuickAction(val label: String) {
    EXPLAIN("Explain this word"),
    SIMPLER("Simpler"),
    EXAMPLE("Different example"),
    TEST("Test me"),
    WHY("Why?"),
}

data class TutorUi(
    val model: ModelState = ModelState.CHECKING,
    val word: WordFacts? = null,
    val messages: List<ChatMessage> = emptyList(),
    val busy: Boolean = false,
    /** The next message is an answer to a task and will be checked. */
    val awaitingAnswer: Boolean = false,
    val history: Boolean = true,
    val notice: String? = null,
    val canRetry: Boolean = false,
    val loading: Boolean = true,
)

/** One thread about a word, or about general questions. Nothing here changes scores or review dates. */
class TutorViewModel(private val graph: AppGraph, private val senseId: String?) : ViewModel() {
    private val tutor = graph.tutor
    private val _ui = MutableStateFlow(TutorUi())
    val ui: StateFlow<TutorUi> = _ui.asStateFlow()

    private var thread: String? = null
    private var job: Job? = null
    private var handoff: TutorHandoff? = graph.tutorHandoff?.takeIf { it.senseId == senseId }
    private var lastRequest: Pair<String, TutorTask>? = null
    private val opened: Job

    init {
        graph.tutorHandoff = null
        opened = viewModelScope.launch {
            val history = graph.settings.current().tutorHistory
            val saved = if (history) tutor.threads.latest(senseId) else null
            val word = senseId?.let { facts(it) }
            thread = saved?.first
            val messages = saved?.second.orEmpty()
                .map { ChatMessage(it.id, it.fromLearner, it.text, flaggable = it.modelId != null) }
            _ui.update { it.copy(word = word, history = history, messages = messages) }
        }
        refreshModel()
    }

    /** Checked again whenever the screen returns, for example after installing a model. */
    fun refreshModel() {
        viewModelScope.launch {
            // Nothing is asked before the saved thread is shown.
            opened.join()
            val state = when (withContext(Dispatchers.IO) { tutor.service.status() }) {
                is TutorStatus.Ready -> ModelState.READY
                TutorStatus.NoModel -> ModelState.MISSING
                TutorStatus.Unsupported -> ModelState.UNSUPPORTED
            }
            _ui.update { it.copy(model = state, loading = false) }
            if (state == ModelState.READY) startHandoff()
        }
    }

    fun send(text: String) {
        val message = InputGuard.sanitise(text)
        InputGuard.problem(message)?.let { problem -> return notice(problem) }
        if (_ui.value.busy) return
        if (InputGuard.needsSupport(message)) {
            start { keep(message, fromLearner = true); keep(InputGuard.SUPPORT_REPLY, fromLearner = false) }
            return
        }
        if (_ui.value.model != ModelState.READY) return notice("Add a tutor model to ask questions.")
        val answering = _ui.value.awaitingAnswer && !message.endsWith("?")
        if (answering && !gaveUp(message)) check(message) else ask(message, taskFor(message))
    }

    fun quick(action: QuickAction) {
        if (_ui.value.busy || _ui.value.model != ModelState.READY) return
        when (action) {
            QuickAction.EXPLAIN -> ask("What does this word mean?", TutorTask.EXPLAIN_WORD)
            QuickAction.SIMPLER -> ask("Please explain that more simply.", TutorTask.SIMPLIFY)
            QuickAction.EXAMPLE -> ask("Give me a different example.", TutorTask.EXPLAIN_DIFFERENTLY)
            QuickAction.TEST -> ask("Test me on this word.", TutorTask.PRACTICE)
            QuickAction.WHY -> ask("Why is that?", TutorTask.FOLLOW_UP)
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun retry() {
        val (message, task) = lastRequest ?: return
        if (_ui.value.busy) return
        ask(message, task, repeated = true)
    }

    fun flag(id: String, category: String) {
        viewModelScope.launch {
            tutor.threads.flag(id, category, hide = true)
            _ui.update { state -> state.copy(messages = state.messages.filterNot { it.id == id }) }
            notice("Hidden. The report stays on this phone; nothing was sent.")
        }
    }

    fun deleteThread() {
        viewModelScope.launch {
            job?.cancelAndJoin()
            thread?.let { graph.sync.data.deleteConversations(listOf(it)) }
            thread = null
            lastRequest = null
            _ui.update { it.copy(messages = emptyList(), awaitingAnswer = false, canRetry = false) }
        }
    }

    fun setHistory(on: Boolean) {
        viewModelScope.launch {
            graph.settings.update { it.copy(tutorHistory = on) }
            _ui.update { it.copy(history = on) }
        }
    }

    fun dismissNotice() {
        _ui.update { it.copy(notice = null) }
    }

    private fun startHandoff() {
        val context = handoff ?: return
        handoff = null
        val question = context.question
        when {
            question != null -> ask(question, TutorTask.FOLLOW_UP, context)
            context.attempt != null -> check(context.attempt, context)
        }
    }

    private fun ask(message: String, task: TutorTask, context: TutorHandoff? = null, repeated: Boolean = false) {
        lastRequest = message to task
        start {
            // A repeated question keeps only what came before it.
            val history = turns().let { all ->
                val asked = all.indexOfLast { it.fromLearner }
                if (repeated && asked >= 0) all.take(asked) else all
            }
            if (!repeated) keep(message, fromLearner = true)
            val request = TutorRequest(
                task = task,
                message = message,
                words = words(message),
                exercise = context?.exercise,
                attempt = context?.attempt,
                history = history,
            )
            val model = installedModel()
            val reply = pending()
            val text = StringBuilder()
            try {
                tutor.service.reply(request).collect { piece ->
                    text.append(piece)
                    show(reply, OutputGuard.stream(text.toString()))
                }
                finish(reply, text.toString(), model)
                _ui.update { it.copy(awaitingAnswer = task == TutorTask.PRACTICE || task == TutorTask.CHECK_UNDERSTANDING) }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { finish(reply, text.toString(), model, stopped = true) }
                throw cancelled
            } catch (stopped: TutorStopped) {
                finish(reply, text.toString(), model, stopped = true)
            } catch (failure: Exception) {
                remove(reply)
                fail(failure)
            }
        }
    }

    private fun check(attempt: String, context: TutorHandoff? = null) {
        lastRequest = null
        start {
            keep(attempt, fromLearner = true)
            val reply = pending("Checking your sentence…")
            try {
                val word = _ui.value.word
                val request = TutorRequest(
                    TutorTask.EVALUATE_SENTENCE, attempt, words = listOfNotNull(word),
                    exercise = context?.exercise, attempt = attempt,
                )
                val assessment = tutor.service.assess(request, listOfNotNull(word?.target))
                finish(reply, Feedback.describe(assessment, word), (assessment as? Assessment.Judged)?.model)
                _ui.update { it.copy(awaitingAnswer = assessment is Assessment.MissingTarget) }
            } catch (cancelled: CancellationException) {
                remove(reply)
                throw cancelled
            } catch (failure: Exception) {
                remove(reply)
                fail(failure)
            }
        }
    }

    private fun start(work: suspend () -> Unit) {
        _ui.update { it.copy(busy = true, notice = null, canRetry = false) }
        job = viewModelScope.launch {
            try {
                work()
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private fun fail(failure: Exception) {
        when (failure) {
            is TutorBusy -> notice(failure.message.orEmpty())
            is TutorUnavailable -> {
                notice("No tutor model is ready.")
                refreshModel()
            }
            is TutorStopped -> notice("The tutor stopped.")
            else -> _ui.update {
                it.copy(notice = "The tutor couldn't answer. You can try again or carry on without it.", canRetry = lastRequest != null)
            }
        }
    }

    private fun notice(text: String) {
        _ui.update { it.copy(notice = text) }
    }

    private fun turns(): List<Turn> = _ui.value.messages.filterNot { it.pending }.map { Turn(it.fromLearner, it.text) }

    /** Adds a finished message that no model wrote, and saves it when history is on. */
    private suspend fun keep(text: String, fromLearner: Boolean) {
        val message = ChatMessage(UUID.randomUUID().toString(), fromLearner, text)
        _ui.update { it.copy(messages = it.messages + message) }
        save(message.id, fromLearner, text, modelId = null)
    }

    private fun pending(text: String = ""): String {
        val message = ChatMessage(UUID.randomUUID().toString(), fromLearner = false, text = text, pending = true)
        _ui.update { it.copy(messages = it.messages + message) }
        return message.id
    }

    private fun show(id: String, text: String) {
        _ui.update { state -> state.copy(messages = state.messages.map { if (it.id == id) it.copy(text = text) else it }) }
    }

    private fun remove(id: String) {
        _ui.update { state -> state.copy(messages = state.messages.filterNot { it.id == id }) }
    }

    /** Completes a pending reply; [modelId] is null when the app, not a model, wrote it. */
    private suspend fun finish(id: String, raw: String, modelId: String?, stopped: Boolean = false) {
        val text = OutputGuard.stream(raw).trim()
        if (text.isEmpty()) {
            remove(id)
            if (stopped) _ui.update { it.copy(canRetry = lastRequest != null, notice = "Stopped.") }
            return
        }
        val shown = if (stopped) "$text …(stopped)" else text
        _ui.update { state ->
            state.copy(
                messages = state.messages.map {
                    if (it.id == id) it.copy(text = shown, pending = false, flaggable = modelId != null) else it
                },
                canRetry = stopped && lastRequest != null,
            )
        }
        save(id, fromLearner = false, text = shown, modelId = modelId)
    }

    private suspend fun save(id: String, fromLearner: Boolean, text: String, modelId: String?) {
        if (!_ui.value.history) return
        val conversation = thread
            ?: tutor.threads.create(senseId, _ui.value.word?.lemma ?: "General questions").also { thread = it }
        tutor.threads.add(
            conversation,
            SavedMessage(id, fromLearner, text, graph.clock.nowMs(), modelId),
            promptVersion = modelId?.let { tutor.service.promptVersion },
        )
    }

    private suspend fun installedModel(): String? =
        withContext(Dispatchers.IO) { (tutor.service.status() as? TutorStatus.Ready)?.model?.spec?.id }

    /** The selected word, plus a second one when the learner asks to compare two. */
    private suspend fun words(message: String): List<WordFacts> {
        val current = _ui.value.word
        val named = PAIR.find(message)?.groupValues?.drop(1)?.filter { it.isNotEmpty() }.orEmpty()
        val others = named
            .filterNot { term -> current != null && current.target.usedIn(term) }
            .mapNotNull { term -> graph.content.matches(term).firstOrNull()?.let { facts(it.id) } }
        return (listOfNotNull(current) + others).distinctBy { it.senseId }.take(2)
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

    private fun taskFor(message: String): TutorTask {
        val text = " ${message.lowercase()} "
        fun says(vararg phrases: String) = phrases.any { it in text }
        return when {
            says("test me", "quiz me", "give me a task") -> TutorTask.PRACTICE
            says("don't understand", "do not understand", "still confused", "not clear", "simpler") -> TutorTask.SIMPLIFY
            says("differ", " vs ", " vs. ", "versus", "compare") -> TutorTask.COMPARE_WORDS
            says("collocation", "goes with", "go with") -> TutorTask.EXPLAIN_COLLOCATION
            says("grammar") -> TutorTask.CHECK_GRAMMAR
            says("in detail", "explain more", "longer explanation") -> TutorTask.DETAILED
            gaveUp(message) -> TutorTask.SIMPLIFY
            _ui.value.messages.isNotEmpty() -> TutorTask.FOLLOW_UP
            _ui.value.word != null -> TutorTask.EXPLAIN_WORD
            else -> TutorTask.CHAT
        }
    }

    private fun gaveUp(message: String): Boolean =
        message.trim().trimEnd('.', '!').lowercase() in setOf("i don't know", "i do not know", "idk", "skip", "no idea")

    private companion object {
        /** "between X and Y", "X or Y", "X vs Y". */
        val PAIR = Regex(
            "(?i)(?:between\\s+([\\p{L}'-]+)\\s+and\\s+([\\p{L}'-]+))|(?:\\b([\\p{L}'-]+)\\s+(?:and|or|vs\\.?|versus)\\s+([\\p{L}'-]+))",
        )
    }
}
