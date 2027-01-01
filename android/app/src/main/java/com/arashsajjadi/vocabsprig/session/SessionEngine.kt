package com.arashsajjadi.vocabsprig.session

import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.content.PassageEntity
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.content.SenseDetail
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.DraftEntity
import com.arashsajjadi.vocabsprig.data.learner.FlagEntity
import com.arashsajjadi.vocabsprig.data.learner.LearnerDao
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.data.learner.SessionItemEntity
import com.arashsajjadi.vocabsprig.exercises.Closeness
import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Grader
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Audit
import com.arashsajjadi.vocabsprig.learning.AuditCandidate
import com.arashsajjadi.vocabsprig.learning.AuditRecord
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Durations
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.LessonRules
import com.arashsajjadi.vocabsprig.learning.Material
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.PlanInput
import com.arashsajjadi.vocabsprig.learning.PlannedStep
import com.arashsajjadi.vocabsprig.learning.Planner
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.PracticePlan
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.QuestionKey
import com.arashsajjadi.vocabsprig.learning.Rating
import com.arashsajjadi.vocabsprig.learning.Reason
import com.arashsajjadi.vocabsprig.learning.SenseReducer
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.TaskTag
import com.arashsajjadi.vocabsprig.learning.ProbeOutcome
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.learning.TopicAnswer
import com.arashsajjadi.vocabsprig.learning.TopicStat
import kotlin.random.Random
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The curated first lesson, used until the learner has been taught anything and the goal names no list. */
const val STARTER_COLLECTION = "starter-flood"

/** The kinds of a weekly audit session and of extra practice the learner chose. */
const val AUDIT_SESSION = "audit"
const val PRACTICE_SESSION = "practice"

/** Device capabilities that change which exercises can be asked. */
data class Capabilities(val canSpeak: Boolean = true, val estimatedBand: Int = TierProbe.START_BAND)

data class SessionRequest(
    /** A specific collection, for example the starter lesson; otherwise the planner chooses. */
    val collectionId: String? = null,
    val theme: String? = null,
    val minutes: Int? = null,
    val reviewOnly: Boolean = false,
    /** Review exactly what is due for these words, however long it takes. */
    val senses: Set<String>? = null,
    /** With [senses], only the prompts on this memory channel. */
    val channel: Channel? = null,
    /** Extra practice outside the review schedule; the other choices are then ignored. */
    val practice: Practice? = null,
    /** The weekly audit: a random check of known and retained words; the other choices are then ignored. */
    val audit: Boolean = false,
)

sealed interface StartResult {
    data class Started(val sessionId: String) : StartResult
    data object NothingToLearn : StartResult
    data object NoGoal : StartResult
}

private val HINTABLE = setOf(Purpose.LEARNING, Purpose.SCHEDULED_REVIEW, Purpose.PRACTICE)

/** Everything frozen for one item, so recreation never reshuffles or regrades it. */
@Serializable
data class ItemState(
    val step: PlannedStep,
    val exerciseId: String? = null,
    /** Display order of sentence parts or matching terms. */
    val order: List<Int> = emptyList(),
    val choice: Int? = null,
    val typed: String? = null,
    val arranged: List<Int> = emptyList(),
    val unchanged: Boolean = false,
    val result: AnswerResult? = null,
    val closeness: Closeness = Closeness.NONE,
    val missed: List<String> = emptyList(),
    val hintUsed: Boolean = false,
    val attemptIndex: Int = 1,
    val activeMs: Long = 0,
    val recorded: Boolean = false,
    /** Matching: the term chosen for each definition. */
    val matched: Map<Int, Int> = emptyMap(),
    /** The study card has shown the meaning. */
    val revealed: Boolean = false,
    /** When the answer was given; a correct one is recorded later, after the optional rating. */
    val answeredAtMs: Long? = null,
    /** A synonym was typed, so the answer is asked for again. */
    val synonymTried: String? = null,
    /** The learner marked the chosen answer as a guess. */
    val guessed: Boolean = false,
    /** A listening passage was shown as text because no voice could read it. */
    val readAsText: Boolean = false,
    /** Placement progress, carried by the placement checkpoints. */
    val tier: TierProbe? = null,
    /** What a weekly audit sampled from, carried by its first item. */
    val audit: AuditRecord? = null,
) {
    /** Checks, placement and audits measure what is known without help, so they offer no hint. */
    val hintAllowed: Boolean get() = step.purpose in HINTABLE
}

data class Feedback(
    val result: AnswerResult,
    val closeness: Closeness,
    val missed: List<String>,
    val correctAnswer: String?,
    val explanation: String?,
    /** Hard and Easy are offered only for correct unaided answers that feed the scheduler. */
    val canRate: Boolean,
    val canRetry: Boolean,
    /** After a miss: another example of the word, and for one that keeps slipping how it is used. */
    val closerLook: List<String> = emptyList(),
    val keepsSlipping: Boolean = false,
)

sealed interface ItemView {
    /** [moreCards]: another word is introduced before any practice. */
    data class Study(val detail: SenseDetail, val reason: Reason, val saved: Boolean, val moreCards: Boolean = false) : ItemView
    data class Question(
        val exercise: Exercise,
        val state: ItemState,
        val sense: Sense?,
        val passage: PassageEntity?,
        val feedback: Feedback?,
    ) : ItemView
    data class Production(
        val exercise: Exercise,
        val state: ItemState,
        val targets: List<Sense>,
        /** The text being summarised, when the task is about one. */
        val passage: PassageEntity? = null,
        /** Names this item, so what is typed into it can be kept. */
        val token: String = "",
        val draft: WritingDraft? = null,
    ) : ItemView
}

/** What the learner has typed into a writing task, kept until the task ends so pausing loses nothing. */
@Serializable
data class WritingDraft(val text: String = "", val replies: List<String> = emptyList(), val reply: String = "") {
    val isBlank: Boolean get() = text.isBlank() && replies.isEmpty() && reply.isBlank()
}

data class SessionView(
    val sessionId: String,
    val title: String,
    /** "lesson", "review" or "placement". */
    val kind: String,
    /** 1-based index of the current item among all items planned so far. */
    val position: Int,
    val total: Int,
    val item: ItemView?,
)

data class SessionSummary(
    val answered: Int,
    val correct: Int,
    val introduced: List<Sense>,
    val reviews: Int,
    val activeMs: Long,
    val dueTomorrow: Int,
    val stoppedEarly: Boolean,
    /** First answers given without help, and how many of those were right. */
    val independent: Int,
    val independentCorrect: Int,
    /** Words that met every retention condition during this session. */
    val newlyRetained: Int,
    /** The word missed most often here, if any. */
    val focus: Sense?,
    val kind: String = "lesson",
)

/** What the next lesson would contain, assuming every new word turns out to be new. */
data class LessonPreview(
    val title: String,
    val scenario: String?,
    val task: String?,
    val speaking: Boolean,
    val newWords: Int,
    val reviews: Int,
    val minutes: Int,
)

/**
 * Runs one session: plans it, resolves concrete exercises, records answers once, adapts after the checks,
 * and keeps enough state to resume exactly after rotation or process death.
 */
class SessionEngine(
    private val store: LearnerStore,
    private val content: ContentRepository,
    private val dao: LearnerDao,
    private val clock: AppClock,
    private val ids: IdSource = IdSource.RANDOM,
    private val capabilities: suspend () -> Capabilities = { Capabilities() },
) {
    private val lock = Mutex()

    suspend fun openSession(): SessionEntity? = lock.withLock { resumable() }

    /** True once an update has closed a lesson it could not continue, until the next one is started. */
    var closedOldLesson = false
        private set

    /**
     * What "the next lesson" means, wherever it is previewed or started, so every screen agrees on its words
     * and length: until anything is known about the learner, the curated first lesson.
     */
    private suspend fun resolve(request: SessionRequest): SessionRequest {
        if (request != SessionRequest()) return request
        val goal = store.activeGoal() ?: return request
        val unknown = store.allSenseStates().values.none {
            it.instructedAtMs != null || it.recognisedAtMs != null || LessonRules.isGap(it)
        }
        val starter = unknown && goal.collectionIds.isEmpty() && content.collections().any { it.id == STARTER_COLLECTION }
        return if (starter) SessionRequest(collectionId = STARTER_COLLECTION) else request
    }

    /** The unfinished session to continue. One left over from an earlier day is closed first. */
    private suspend fun resumable(): SessionEntity? {
        val open = dao.openSession() ?: return null
        if (retired(open.id)) return null
        val now = clock.nowMs()
        if (StudyDay.of(now, store.learner().zone) <= open.studyDay || now - open.startedAt < STALE_SESSION_MS) return open
        val answered = dao.items(open.id).mapNotNull { decode(it.payload).answeredAtMs }
        close(open.id, maxOf(open.startedAt, answered.maxOrNull() ?: open.startedAt))
        return null
    }

    /**
     * Closes a session planned by an earlier version that still asks an untaught word to be typed; its answers
     * are kept.
     */
    private suspend fun retired(sessionId: String): Boolean {
        val items = dao.items(sessionId)
        val blind = items.any {
            it.status == PENDING && it.kind == StepKind.PROBE.name && decode(it.payload).step.type !in RECOGNITION
        }
        if (!blind) return false
        val answered = items.mapNotNull { decode(it.payload).answeredAtMs }
        close(sessionId, answered.maxOrNull() ?: clock.nowMs())
        closedOldLesson = true
        return true
    }

    /**
     * Continues the paused session if there is one. With [replacing], starts what was asked instead, and ends the
     * paused session only once there is something to put in its place.
     */
    suspend fun start(asked: SessionRequest, replacing: Boolean = false): StartResult = lock.withLock {
        val request = resolve(asked)
        val open = resumable()
        if (open != null && !replacing) return StartResult.Started(open.id)
        val goal = store.activeGoal() ?: return StartResult.NoGoal
        val input = planInput(goal, request)
        val opening = opening(goal, input, request)
        if (opening.steps.isEmpty()) return StartResult.NothingToLearn
        open?.let { close(it.id, clock.nowMs()) }

        val now = clock.nowMs()
        val session = SessionEntity(
            id = ids.next(),
            kind = when {
                request.audit -> AUDIT_SESSION
                request.practice != null -> PRACTICE_SESSION
                opening.words.isNotEmpty() || opening.checks > 0 -> "lesson"
                else -> "review"
            },
            startedAt = now,
            endedAt = null,
            studyDay = input.today,
            status = "active",
            seed = input.seed,
            title = title(request, opening.theme, opening.steps),
            topicId = opening.theme,
            cursor = 0,
        )
        dao.saveSession(session)
        append(session.id, 0, opening.steps, audit = opening.audit)
        closedOldLesson = false
        StartResult.Started(session.id)
    }

    /** Words with a review or a later check waiting today: what a review session would ask about. */
    suspend fun reviewsWaiting(): Int = lock.withLock {
        val goal = store.activeGoal() ?: return 0
        val input = planInput(goal, SessionRequest(reviewOnly = true))
        Planner.recovery(input, Int.MAX_VALUE).mapTo(mutableSetOf()) { it.senseId }.size
    }

    /** Describes a lesson before it starts. Nothing is saved, and starting it gives exactly this plan. */
    suspend fun preview(asked: SessionRequest): LessonPreview? = lock.withLock {
        val goal = store.activeGoal() ?: return null
        val request = resolve(asked)
        val input = planInput(goal, request)
        val opening = opening(goal, input, request)
        if (opening.steps.isEmpty()) return null
        val production = opening.steps.firstOrNull { it.kind == StepKind.PRODUCTION }
        val task = production?.exerciseId?.let { content.exercise(it) }
        val collection = request.collectionId?.let { id -> content.collections().firstOrNull { it.id == id } }
        LessonPreview(
            title = title(request, opening.theme, opening.steps),
            scenario = collection?.description,
            task = task?.payload?.title,
            speaking = task != null && (task.type.interaction == Interaction.SPEAK || task.payload.speakSeconds != null),
            newWords = opening.words.size,
            reviews = opening.reviews,
            minutes = ((opening.steps.sumOf { seconds(it, input) } + 30) / 60).coerceAtLeast(1),
        )
    }

    private data class Opening(
        val steps: List<PlannedStep>,
        val theme: String?,
        /** The words this lesson teaches. */
        val words: List<String> = emptyList(),
        /** Due reviews, before any check. */
        val reviews: Int = 0,
        /** Recall checks of words recognised or claimed earlier. */
        val checks: Int = 0,
        val audit: AuditRecord? = null,
    )

    /** Due work first, then recall checks of words seen in passing, then new words. */
    private suspend fun opening(goal: GoalSpec, input: PlanInput, request: SessionRequest): Opening {
        val budget = (request.minutes ?: goal.minutesPerDay) * 60
        if (request.audit) return auditOpening(input)
        request.practice?.let { return Opening(practiceSteps(input, it), theme = null) }
        val targeted = request.senses
        val recovery = if (targeted == null) {
            Planner.recovery(input, budget)
        } else {
            Planner.recovery(input.copy(states = input.states.filterKeys(targeted::contains)), Int.MAX_VALUE)
                .filter { request.channel == null || it.type?.channel == request.channel }
        }
        var spent = recovery.sumOf { input.durations.of(it.type) }
        val steps = recovery.toMutableList()
        var theme = request.theme
        var words = emptyList<String>()
        var checks = 0
        if (!request.reviewOnly && targeted == null) {
            val affordable = (budget - spent) / input.durations.of(ExerciseType.CLOZE)
            val verify = Planner.verifications(input, minOf(LessonRules.VERIFICATIONS, affordable.coerceAtLeast(0)))
            checks = verify.size
            steps += verify
            spent += verify.sumOf { input.durations.of(it.type) }
            val remaining = budget - spent
            if (remaining >= LessonRules.MIN_BLOCK_SECONDS) {
                if (theme == null && request.collectionId == null) {
                    // The rotation counts lessons that chose a theme, not reviews, checks or placement.
                    val themed = dao.recentSessions(1000).count { it.kind == "lesson" && it.topicId != null }
                    theme = Planner.chooseTheme(input.candidates, input.states, topicStats(), themed)
                }
                val limit = newWordLimit(remaining, input.durations)
                val themed = input.copy(theme = theme)
                val gaps = Planner.untaughtGaps(themed, limit)
                val fresh = Planner.newCandidates(themed, limit - gaps.size, gaps.map { it.senseId }.toSet())
                words = (gaps + fresh).map { it.senseId }
                if (words.isNotEmpty()) {
                    steps += Planner.instruction(input, words, usableMaterials(words.toSet(), goal.profileId), remaining)
                }
            }
        }
        // Counted in words, as Today counts what is due: a word due in both skills is one review.
        return Opening(steps, theme, words, reviews = recovery.mapTo(mutableSetOf()) { it.senseId }.size, checks = checks)
    }

    /** Whether the weekly audit should be offered today. */
    suspend fun auditDue(): Boolean {
        if (store.activeGoal() == null) return false
        val sessions = dao.recentSessions(1000)
        val lastAudit = sessions.firstOrNull { it.kind == AUDIT_SESSION }?.studyDay
        val today = StudyDay.of(clock.nowMs(), store.learner().zone)
        if (!Audit.isDue(today, lastAudit, sessions.lastOrNull()?.studyDay)) return false
        val disputed = store.invalidations()
        var ready = 0
        for (state in store.allSenseStates().values) {
            if (Audit.pool(state) != null && unseenPrompts(state, disputed).isNotEmpty() && ++ready == Audit.MIN_ELIGIBLE) {
                return true
            }
        }
        return false
    }

    private suspend fun auditOpening(input: PlanInput): Opening {
        val candidates = auditCandidates(input)
        val sample = Audit.sample(candidates, input.seed)
        if (sample.size < Audit.MIN_ELIGIBLE) return Opening(emptyList(), theme = null)
        val steps = sample.mapNotNull { (candidate, channel) ->
            val exercise = content.exercise(candidate.prompts.getValue(channel)) ?: return@mapNotNull null
            PlannedStep(StepKind.EXERCISE, Reason.WEEKLY_CHECK, Purpose.AUDIT, candidate.senseId, exercise.type, exercise.id)
        }
        val record = AuditRecord(input.seed, Audit.eligible(candidates), steps.size)
        return Opening(steps, theme = null, reviews = steps.size, audit = record)
    }

    /** Words that may be audited, each with its held-out prompts that have not been seen. */
    private suspend fun auditCandidates(input: PlanInput): List<AuditCandidate> {
        val catalogue = input.candidates.associateBy { it.senseId }
        val disputed = store.invalidations()
        return input.states.values.mapNotNull { state ->
            val pool = Audit.pool(state) ?: return@mapNotNull null
            val prompts = unseenPrompts(state, disputed)
            if (prompts.isEmpty()) return@mapNotNull null
            val known = catalogue[state.senseId]
            val topic = known?.topic ?: content.detail(state.senseId)?.topics?.firstOrNull()?.id.orEmpty()
            AuditCandidate(state.senseId, pool, topic, known?.band ?: content.sense(state.senseId)?.band, prompts)
        }
    }

    /** The held-out prompts, by channel, that the audit can still ask about a word. */
    private suspend fun unseenPrompts(state: SenseState, disputed: Set<QuestionKey>): Map<Channel, String> =
        content.exercisesFor(state.senseId)
            // The starting-point check's items belong to it alone.
            .filter { it.partition == "assessment" && it.type != ExerciseType.SCREEN_CHOICE && it.family !in state.seenStems }
            .filter { QuestionKey(it.id, it.revision) !in disputed }
            .mapNotNull { exercise -> exercise.channel?.let { it to exercise.id } }
            .toMap()

    /** Written exam practice as it is. Without a voice, audio-only items are left out. */
    private suspend fun examSteps(items: List<Exercise>): List<PlannedStep> {
        val canSpeak = capabilities().canSpeak
        return items
            .filter { canSpeak || it.type !in AUDIO_REQUIRED }
            .take(EXAM_ITEMS)
            .map { exercise ->
                val kind = if (exercise.type.interaction in PRODUCED) StepKind.PRODUCTION else StepKind.EXERCISE
                PlannedStep(kind, Reason.PRACTISE_TASK, Purpose.PRACTICE, type = exercise.type, exerciseId = exercise.id,
                    targets = exercise.payload.targets)
            }
    }

    /** A custom goal draws on every exam, so each day brings a different mix. */
    private suspend fun taggedSteps(tag: TaskTag): List<PlannedStep> {
        val items = content.taggedItems(listOf(tag))[tag].orEmpty()
        return examSteps(items.shuffled(kotlin.random.Random(store.today())))
    }

    private suspend fun practiceSteps(input: PlanInput, practice: Practice): List<PlannedStep> {
        val canSpeak = capabilities().canSpeak
        val reason = when (practice) {
            Practice.Difficult -> Reason.PRACTISE_DIFFICULT
            is Practice.OneSkill, Practice.BuildSentences -> Reason.PRACTISE_SKILL
            is Practice.Words -> Reason.PRACTISE_CHOSEN
            is Practice.ExamTask -> return examSteps(content.examTasks(practice.profileId)[practice.task].orEmpty())
            is Practice.Tagged -> return taggedSteps(practice.tag)
        }
        val steps = mutableListOf<PlannedStep>()
        var taken = 0
        for (state in PracticePlan.words(input.states.values, practice)) {
            if (taken == PracticePlan.wordLimit(practice)) break
            val available = content.exercisesFor(state.senseId)
                .filter { it.partition != "assessment" && (canSpeak || it.type !in AUDIO_REQUIRED) }
                .mapTo(mutableSetOf()) { it.type }
            val types = PracticePlan.types(practice, available, taken)
            if (types.isEmpty()) continue
            taken++
            steps += types.map { type ->
                if (type.interaction in PRODUCED) {
                    PlannedStep(StepKind.PRODUCTION, reason, Purpose.PRACTICE, state.senseId, type, targets = listOf(state.senseId))
                } else {
                    PlannedStep(StepKind.EXERCISE, reason, Purpose.PRACTICE, state.senseId, type)
                }
            }
        }
        // Sound pairs train the ear before the learner speaks, and need no learned words.
        if (practice == Practice.OneSkill(Skill.PRONUNCIATION) && canSpeak) {
            return soundPairs(reason, input.seed) + PracticePlan.order(steps)
        }
        if (steps.isEmpty() || practice !is Practice.OneSkill) return PracticePlan.order(steps)
        return when (practice.skill) {
            // A talk or announcement with some of the same words, summarised at the end.
            Skill.LISTENING -> steps + listOfNotNull(summary(reason, steps.mapNotNullTo(mutableSetOf()) { it.senseId }))
            else -> steps
        }
    }

    private suspend fun soundPairs(reason: Reason, seed: Long): List<PlannedStep> =
        content.byType(ExerciseType.MINIMAL_PAIRS).shuffled(Random(seed)).take(SOUND_PAIRS).map {
            PlannedStep(StepKind.EXERCISE, reason, Purpose.PRACTICE, type = it.type, exerciseId = it.id)
        }

    private suspend fun summary(reason: Reason, words: Set<String>): PlannedStep? {
        val task = content.listeningSummaries()
            .maxByOrNull { exercise -> exercise.payload.targets.count(words::contains) }
            ?.takeIf { exercise -> exercise.payload.targets.any(words::contains) } ?: return null
        return PlannedStep(StepKind.PRODUCTION, reason, Purpose.PRACTICE, type = task.type, exerciseId = task.id,
            targets = task.payload.targets.filter(words::contains))
    }

    private fun seconds(step: PlannedStep, input: PlanInput): Int =
        if (step.kind == StepKind.CHECKPOINT) 0 else input.durations.ofStep(step)

    /** A short adaptive check that finds a sensible starting level. It can be stopped at any point. */
    suspend fun startPlacement(): StartResult = lock.withLock {
        resumable()?.let { return StartResult.Started(it.id) }
        if (store.activeGoal() == null) return StartResult.NoGoal
        val now = clock.nowMs()
        val probe = TierProbe(scoringVersion = TierProbe.SCORING_VERSION)
        val first = placementProbe(probe, now, emptyList()) ?: return StartResult.NothingToLearn
        val session = SessionEntity(
            id = ids.next(), kind = PLACEMENT, startedAt = now, endedAt = null,
            studyDay = StudyDay.of(now, store.learner().zone), status = "active", seed = now,
            title = "Starting point", topicId = null, cursor = 0,
        )
        dao.saveSession(session)
        append(session.id, 0, listOf(first, placementCheckpoint()), probe)
        StartResult.Started(session.id)
    }

    /** The placement evidence gathered so far, including from a session stopped early. */
    suspend fun placementResult(sessionId: String): TierProbe? = lock.withLock {
        dao.items(sessionId).lastOrNull { it.kind == StepKind.CHECKPOINT.name }?.let { decode(it.payload).tier }
    }

    /** The current item, with any pending plan step resolved. Null item means the session is finished. */
    suspend fun view(sessionId: String): SessionView? = lock.withLock {
        var session = dao.session(sessionId) ?: return null
        if (session.status == "interrupted") dao.saveSession(session.copy(status = "active"))
        if (session.endedAt == null && retired(sessionId)) session = dao.session(sessionId) ?: return null
        while (true) {
            val items = dao.items(sessionId)
            val current = items.firstOrNull { it.status != DONE && it.status != SKIPPED }
                ?: return SessionView(sessionId, session.title, session.kind, items.size, items.size, null)
            val state = decode(current.payload)
            val view = when (state.step.kind) {
                StepKind.CHECKPOINT -> {
                    if (state.step.reason == Reason.PLACEMENT) {
                        afterPlacementProbe(session, current, state, items)
                    } else {
                        dao.saveItems(listOf(current.copy(status = DONE)))
                    }
                    continue
                }
                StepKind.STUDY -> content.detail(state.step.senseId!!)?.let {
                    // The meaning is on screen with the card, so a check of this word must wait.
                    if (!state.revealed) {
                        store.expose(it.sense.id)
                        save(current, state.copy(revealed = true))
                    }
                    val next = items.firstOrNull { other ->
                        other.position > current.position && other.status == PENDING && other.kind != StepKind.CHECKPOINT.name
                    }
                    val saved = store.senseState(it.sense.id).saved
                    ItemView.Study(it, state.step.reason, saved, moreCards = next?.kind == StepKind.STUDY.name)
                }
                StepKind.PRODUCTION -> production(current, state)
                StepKind.PROBE, StepKind.EXERCISE -> question(current, state)
            }
            if (view == null) {
                dao.saveItems(listOf(current.copy(status = SKIPPED)))
                continue
            }
            return if (session.kind == PLACEMENT) {
                val answered = items.count { it.kind == StepKind.PROBE.name && it.status != PENDING }
                SessionView(sessionId, session.title, session.kind, answered + 1, TierProbe.MAX_PROMPTS, view)
            } else {
                // Checkpoints are planning steps the learner never sees, so they are not counted.
                val visible = items.filter { it.kind != StepKind.CHECKPOINT.name }
                val position = visible.count { it.position < current.position } + 1
                SessionView(sessionId, session.title, session.kind, position, visible.size, view)
            }
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    /** Marks a study card as taught. */
    suspend fun studied(sessionId: String): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        val senseId = state.step.senseId ?: return
        if (store.senseState(senseId).instructedAtMs == null) {
            val revision = content.sense(senseId)?.revision ?: 1
            store.introduce(senseId, revision)
        }
        save(item, state.copy(activeMs = state.activeMs), DONE)
    }

    /**
     * The learner says they know a word on its study card. The word is on screen, so asking now would prove
     * nothing: it leaves this lesson and a later one checks it blind.
     */
    suspend fun claimKnown(sessionId: String): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        val senseId = state.step.senseId ?: return
        if (state.step.kind != StepKind.STUDY) return
        if (!state.revealed) store.expose(senseId)
        store.claimKnown(senseId)
        dao.saveItems(listOf(item.copy(status = SKIPPED)))
        skipRest(sessionId, senseId)
    }

    /** Nothing later in this session asks about the word, including tasks that use several words at once. */
    private suspend fun skipRest(sessionId: String, senseId: String) {
        val changed = dao.items(sessionId).filter { it.status == PENDING }.mapNotNull { item ->
            val state = decode(item.payload)
            val own = item.senseId == senseId || item.exerciseId?.let { content.exercise(it)?.senseId } == senseId
            if (own) return@mapNotNull item.copy(status = SKIPPED)
            if (senseId !in state.step.targets) return@mapNotNull null
            val targets = state.step.targets - senseId
            val tooFew = targets.isEmpty() ||
                state.step.type == ExerciseType.MATCHING && targets.size < Planner.MIN_MATCH
            if (tooFew) {
                item.copy(status = SKIPPED)
            } else {
                item.copy(payload = encode(state.copy(step = state.step.copy(targets = targets))))
            }
        }
        if (changed.isNotEmpty()) dao.saveItems(changed)
    }

    suspend fun hint(sessionId: String): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        if (state.result == null && state.hintAllowed) save(item, state.copy(hintUsed = true))
    }

    /** Grades a closed item. Misses are recorded at once; a correct answer waits for an optional rating. */
    suspend fun answer(
        sessionId: String,
        response: Response,
        activeMs: Long,
        canListen: Boolean = true,
        guessed: Boolean = false,
    ): Feedback? = lock.withLock {
        val (item, state) = current(sessionId) ?: return null
        val exercise = exerciseOf(state) ?: return null
        if (state.result != null) return feedback(exercise, state)
        val grade = Grader.grade(exercise, response)
        if (grade.closeness == Closeness.SYNONYM) {
            // Valid English for another word: neither a miss nor evidence. The first letters are now shown,
            // and what follows is practice.
            save(item, state.copy(synonymTried = (response as Response.Typed).text.trim(), hintUsed = true))
            return null
        }
        var next = state.copy(
            result = grade.result,
            closeness = grade.closeness,
            missed = grade.missed,
            activeMs = activeMs.coerceIn(0, MAX_ITEM_MS),
            answeredAtMs = clock.nowMs(),
            guessed = guessed && response is Response.Choice,
            choice = (response as? Response.Choice)?.index,
            typed = (response as? Response.Typed)?.text,
            arranged = (response as? Response.Order)?.parts.orEmpty(),
            unchanged = response == Response.Unchanged,
            matched = (response as? Response.Matches)?.pairs.orEmpty(),
            readAsText = !canListen && exercise.payload.skill == LISTENING_PASSAGE,
        )
        if (state.step.reason == Reason.PLACEMENT) {
            // Placement measures and does not teach, so no answer is revealed.
            save(item, record(item, next, exercise, null), DONE)
            return null
        }
        if (grade.result != AnswerResult.CORRECT) next = record(item, next, exercise, null)
        save(item, next, ANSWERED)
        requeue(item, next, exercise)
        if (next.step.reason in VERIFICATIONS && grade.result != AnswerResult.CORRECT) teachAfterCheck(item, exercise)
        feedback(exercise, next)
    }

    /** A word that could not be recalled is taught later in the same lesson, unless it already is. */
    private suspend fun teachAfterCheck(item: SessionItemEntity, exercise: Exercise) {
        val senseId = exercise.senseId ?: return
        val items = dao.items(item.sessionId)
        if (items.any { it.senseId == senseId && it.kind == StepKind.STUDY.name }) return
        append(
            item.sessionId, items.size,
            listOf(
                PlannedStep(StepKind.STUDY, Reason.NEW_TO_YOU, Purpose.PRACTICE, senseId = senseId),
                PlannedStep(StepKind.EXERCISE, Reason.PRACTISE_NEW_WORD, Purpose.PRACTICE, senseId = senseId,
                    type = ExerciseType.CLOZE, guided = true),
            ),
        )
    }

    /**
     * A missed recall comes back later in the session, on a different card, until one unaided success.
     * It is practice, so it never changes a review date.
     */
    private suspend fun requeue(item: SessionItemEntity, state: ItemState, exercise: Exercise) {
        val senseId = exercise.senseId ?: state.step.senseId ?: return
        if (state.result != AnswerResult.INCORRECT && state.result != AnswerResult.DONT_KNOW) return
        if (state.attemptIndex > 1 || exercise.type == ExerciseType.MATCHING) return
        if (state.step.purpose !in SCHEDULING && state.step.reason != Reason.RELEARN) return
        val items = dao.items(item.sessionId)
        // A word that keeps being missed is studied with its feedback and asked once more, by ear where the
        // device can speak, not drilled.
        val flagged = store.senseState(senseId).needsNewApproach
        val limit = if (flagged) 1 else MAX_RELEARN
        if (items.count { it.senseId == senseId && decode(it.payload).step.reason == Reason.RELEARN } >= limit) return
        val type = when {
            flagged && capabilities().canSpeak -> ExerciseType.LISTEN_AND_CHOOSE
            exercise.type == ExerciseType.CLOZE -> ExerciseType.DEFINITION_RECALL
            else -> ExerciseType.CLOZE
        }
        append(
            item.sessionId, items.size,
            listOf(PlannedStep(StepKind.EXERCISE, Reason.RELEARN, Purpose.PRACTICE, senseId = senseId, type = type)),
        )
    }

    /** Leaves the feedback screen, recording a correct answer with the learner's optional rating. */
    suspend fun proceed(sessionId: String, rating: Rating? = null): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        val exercise = exerciseOf(state)
        var next = state
        if (exercise != null && state.result != null && !state.recorded) next = record(item, state, exercise, rating)
        save(item, next, DONE)
    }

    /** Another go at a missed item. Retries are practice and never count as evidence. */
    suspend fun retry(sessionId: String): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        if (state.result == null || state.result == AnswerResult.CORRECT) return
        save(
            item,
            state.copy(result = null, synonymTried = null, choice = null, typed = null, arranged = emptyList(), unchanged = false,
                matched = emptyMap(),
                closeness = Closeness.NONE, missed = emptyList(), recorded = false, attemptIndex = state.attemptIndex + 1),
            PENDING,
        )
    }

    suspend fun skip(sessionId: String): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        val exercise = exerciseOf(state)
        var next = state
        if (exercise != null && state.result == null && exercise.type.interaction != Interaction.WRITE &&
            exercise.type.interaction != Interaction.SPEAK
        ) {
            next = record(item, state.copy(result = AnswerResult.SKIPPED), exercise, null)
        }
        save(item, next, SKIPPED)
        dao.deleteDraft(draftKey(item))
    }

    suspend fun productionDone(sessionId: String, spoken: Boolean, activeMs: Long): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        val exercise = state.exerciseId?.let { content.exercise(it) } ?: return
        store.recordProduction(exercise.id, exercise.type.code, state.step.targets.ifEmpty { exercise.payload.targets },
            spoken, activeMs.coerceIn(0, MAX_ITEM_MS * 4))
        save(item, state.copy(activeMs = activeMs), DONE)
        dao.deleteDraft(draftKey(item))
    }

    /** A disputed question stops counting and is kept in the local report list. */
    suspend fun report(sessionId: String, category: String, note: String?): Unit = lock.withLock {
        val (item, state) = current(sessionId) ?: return
        val exercise = exerciseOf(state) ?: return
        // A matching item is built from one packaged item per word, which are what get disputed.
        val disputed = if (exercise.type == ExerciseType.MATCHING) {
            exercise.payload.targets.mapNotNull { matchingSource(it) }
        } else {
            listOf(exercise)
        }
        for (source in disputed) {
            dao.insertFlag(FlagEntity(ids.next(), "question", source.id, source.revision, category, note, clock.nowMs()))
            store.invalidate(source.id, source.revision, category)
        }
        save(item, state.copy(recorded = true), DONE)
        dao.deleteDraft(draftKey(item))
    }

    suspend fun interrupt(sessionId: String): Unit = lock.withLock {
        val session = dao.session(sessionId) ?: return
        if (session.status == "active") dao.saveSession(session.copy(status = "interrupted"))
    }

    /** Ends the session and returns what happened. Unanswered items are simply not counted. */
    suspend fun finish(sessionId: String): SessionSummary? = lock.withLock { close(sessionId, clock.nowMs()) }

    private suspend fun close(sessionId: String, endedAt: Long): SessionSummary? {
        val session = dao.session(sessionId) ?: return null
        val items = dao.items(sessionId)
        for (item in items.filter { it.status == ANSWERED }) {
            val state = decode(item.payload)
            val exercise = exerciseOf(state) ?: continue
            if (!state.recorded) save(item, record(item, state, exercise, null), DONE)
        }
        dao.deleteDrafts("writing:$sessionId:")
        val latest = dao.items(sessionId)
        val stoppedEarly = latest.any { it.status == PENDING }
        if (session.endedAt == null) {
            dao.saveSession(session.copy(status = if (stoppedEarly) "abandoned" else "completed", endedAt = endedAt))
        }
        val tokens = latest.map { it.attemptToken }
        val attempts = tokens.flatMap { token ->
            val pairs = (0 until Planner.MAX_MATCH).map { "$token:$it" }
            (listOf(token, "$token#2", "$token#3") + pairs).mapNotNull { dao.attemptByToken(it) }
        }
        val scored = attempts.filter { it.result == AnswerResult.CORRECT.name || it.result == AnswerResult.INCORRECT.name || it.result == AnswerResult.DONT_KNOW.name }
        val introducedIds = latest.filter { it.kind == StepKind.STUDY.name && it.status == DONE }.mapNotNull { it.senseId }
        val unaided = scored.filter { it.independent }
        val missed = scored.filter { it.result != AnswerResult.CORRECT.name && it.senseId.isNotEmpty() }
            .groupingBy { it.senseId }.eachCount().maxByOrNull { it.value }?.key
        val senses = content.senses(introducedIds + listOfNotNull(missed))
        val newlyRetained = store.allSenseStates().values.count {
            it.isRetainedHere && (it.firstRetainedAtMs ?: 0) >= session.startedAt
        }
        return SessionSummary(
            answered = scored.size,
            correct = scored.count { it.result == AnswerResult.CORRECT.name },
            introduced = introducedIds.mapNotNull(senses::get),
            reviews = attempts.filter { it.purpose == Purpose.SCHEDULED_REVIEW.name || it.purpose == Purpose.DELAYED_CHECK.name }
                .mapTo(mutableSetOf()) { it.senseId }.size,
            activeMs = latest.sumOf { decode(it.payload).activeMs },
            dueTomorrow = dao.dueCount(session.studyDay + 1),
            stoppedEarly = stoppedEarly,
            independent = unaided.size,
            independentCorrect = unaided.count { it.result == AnswerResult.CORRECT.name },
            newlyRetained = newlyRetained,
            focus = missed?.let(senses::get),
            kind = session.kind,
        )
    }

    // Planning helpers

    private suspend fun planInput(goal: GoalSpec, request: SessionRequest): PlanInput {
        val zone = StudyDay.zoneOf(store.learner().zone)
        val now = clock.nowMs()
        val today = StudyDay.of(now, zone)
        val capability = capabilities()
        return PlanInput(
            today = today,
            todayStartMs = StudyDay.startMillis(today, zone),
            nowMs = now,
            states = store.allSenseStates(),
            candidates = content.candidates(goal, request.collectionId),
            durations = durations(),
            estimatedBand = capability.estimatedBand,
            originalOrder = content.inOwnOrder(goal, request.collectionId),
            // The same until a session is added, so a previewed lesson starts as it was shown.
            seed = today * 1_000 + dao.recentSessions(1_000).size,
            delayedExhausted = pendingDelayedChecks(store, content, now),
        )
    }

    private suspend fun usableMaterials(senses: Set<String>, profileId: String): List<Material> {
        val disputed = store.invalidations().mapTo(HashSet()) { it.questionId }
        return content.materials(senses, profileId).filter { material -> material.exerciseIds.none { it in disputed } }
    }

    private suspend fun durations(): Durations = Durations(
        dao.recentDurations(500).groupBy { ExerciseType.of(it.exercise) }.mapNotNull { (type, values) ->
            // A matching step is recorded once for each pair, so its times say nothing about the whole step.
            if (type == null || type == ExerciseType.MATCHING) return@mapNotNull null
            // Far longer than usual means the learner was away.
            type to values.map { it.activeMs }.filter { it <= type.seconds * 1000L * IDLE_FACTOR }
        }.toMap(),
    )

    private suspend fun topicStats(): Map<String, TopicStat> {
        val since = clock.nowMs() - 30L * 24 * 60 * 60 * 1000
        val attempts = dao.attemptsBetween(since, clock.nowMs() + 1).filter {
            val channel = it.channel?.let(Channel::valueOf)
            LessonRules.measuresKnowledge(channel, Purpose.valueOf(it.purpose), AnswerResult.valueOf(it.result), it.independent, it.attemptIndex)
        }
        val taught = dao.senseStates().filter { it.instructedAt != null }.map { it.senseId }
        val details = (attempts.map { it.senseId } + taught).filter { it.isNotEmpty() }.distinct()
            .associateWith { content.detail(it) }
        fun topic(senseId: String) = details[senseId]?.topics?.firstOrNull()?.id
        return LessonRules.topicStats(
            attempts.mapNotNull { attempt ->
                TopicAnswer(
                    attempt.senseId, topic(attempt.senseId) ?: return@mapNotNull null,
                    attempt.result == AnswerResult.CORRECT.name, attempt.occurredAt,
                    channel = attempt.channel?.let(Channel::valueOf), band = details[attempt.senseId]?.sense?.band,
                )
            },
            taught.mapNotNull(::topic),
        )
    }

    private suspend fun newWordLimit(seconds: Int, durations: Durations): Int {
        val now = clock.nowMs()
        val last = dao.recentSessions(1).firstOrNull()
        val daysSinceLast = last?.let { StudyDay.of(now, store.learner().zone) - it.studyDay }
        val recalls = dao.attemptsBetween(now - RECENT_MS, now + 1).filter {
            it.channel == Channel.PRODUCTIVE.name && it.independent && it.attemptIndex == 1 &&
                Purpose.valueOf(it.purpose) in SCHEDULING && AnswerResult.valueOf(it.result).isScored
        }
        val accuracy = recalls.takeIf { it.size >= ENOUGH_RECALLS }
            ?.let { list -> list.count { it.result == AnswerResult.CORRECT.name }.toDouble() / list.size }
        return LessonRules.newWords(seconds, durations, daysSinceLast, accuracy)
    }

    private fun placementCheckpoint() = PlannedStep(StepKind.CHECKPOINT, Reason.PLACEMENT, Purpose.DIAGNOSTIC)

    /**
     * The next check question (docs/assessment.md): drawn at random within the wanted frequency band from the
     * catalogue's screening items, from a topic not yet asked while one is left. The goal plays no part. Words
     * the learner has met or added, and words already shown as a choice in this check, are left out, as are
     * their other meanings.
     */
    private suspend fun placementProbe(tier: TierProbe, seed: Long, items: List<SessionItemEntity>): PlannedStep? {
        val shown = items.filter { it.kind == StepKind.PROBE.name }
            .mapNotNull { item -> decode(item.payload).exerciseId?.let { content.exercise(it) } }
            .flatMapTo(mutableSetOf()) { exercise -> exercise.payload.options.map { it.lowercase() } }
        val met = store.allSenseStates().keys + content.ownSenseIds()
        val excluded = content.senses(met.toList()).values.mapTo(mutableSetOf()) { it.lemma.lowercase() } + shown
        val byBand = content.screeningItems().filter { it.lemma.lowercase() !in excluded }.groupBy { it.band }
        val wanted = tier.receptive.band
        val pool = (0 until TierProbe.MAX_BAND).asSequence()
            .flatMap { sequenceOf(wanted - it, wanted + it) }
            .firstNotNullOfOrNull { byBand[it] } ?: return null
        val order = pool.filter { it.topic.orEmpty() !in tier.domains }.ifEmpty { pool }
            .shuffled(kotlin.random.Random(seed + tier.answered))
        // A choice seen before would be a clue, so a few draws are spent finding four words not yet shown.
        val next = order.take(REDRAWS).firstOrNull { row ->
            content.exercise(row.exerciseId)?.payload?.options?.none { it.lowercase() in shown } == true
        } ?: order.first()
        return PlannedStep(
            StepKind.PROBE, Reason.PLACEMENT, Purpose.DIAGNOSTIC, next.senseId, ExerciseType.SCREEN_CHOICE, next.exerciseId,
        )
    }

    private suspend fun afterPlacementProbe(
        session: SessionEntity,
        item: SessionItemEntity,
        state: ItemState,
        items: List<SessionItemEntity>,
    ) {
        var tier = state.tier ?: TierProbe()
        val probe = items.lastOrNull { it.position < item.position && it.kind == StepKind.PROBE.name }
        if (probe != null) {
            val answered = decode(probe.payload)
            val sense = probe.senseId?.let { content.detail(it) }
            if (sense != null) {
                val outcome = when {
                    answered.hintUsed -> ProbeOutcome.ASSISTED
                    answered.result == AnswerResult.CORRECT && answered.guessed -> ProbeOutcome.GUESSED
                    answered.result == AnswerResult.CORRECT -> ProbeOutcome.CORRECT
                    answered.result == AnswerResult.INCORRECT -> ProbeOutcome.WRONG
                    answered.result == AnswerResult.DONT_KNOW -> ProbeOutcome.DONT_KNOW
                    else -> ProbeOutcome.SKIPPED
                }
                tier = tier.record(outcome, sense.sense.band ?: tier.receptive.band, sense.topics.firstOrNull()?.id.orEmpty())
            }
        }
        val timeUp = items.sumOf { decode(it.payload).activeMs } >= TierProbe.MAX_ACTIVE_MS
        val next = if (tier.finished || timeUp) null else placementProbe(tier, session.seed, items)
        // Running out of unmet words ends the check early, and the result says so.
        if (next == null && !tier.finished && !timeUp) tier = tier.copy(exhausted = true)
        dao.saveItems(listOf(item.copy(status = DONE, payload = encode(state.copy(tier = tier)))))
        if (next != null) append(session.id, items.size, listOf(next, placementCheckpoint()), tier)
    }

    private suspend fun append(
        sessionId: String,
        from: Int,
        steps: List<PlannedStep>,
        tier: TierProbe? = null,
        audit: AuditRecord? = null,
    ) {
        dao.saveItems(
            steps.mapIndexed { index, step ->
                SessionItemEntity(
                    sessionId = sessionId,
                    position = from + index,
                    kind = step.kind.name,
                    exerciseId = step.exerciseId,
                    senseId = step.senseId,
                    purpose = step.purpose.name,
                    attemptToken = "$sessionId:${from + index}",
                    status = PENDING,
                    payload = encode(
                        ItemState(
                            step, step.exerciseId,
                            tier = tier.takeIf { step.kind == StepKind.CHECKPOINT },
                            audit = audit.takeIf { index == 0 },
                        ),
                    ),
                )
            },
        )
    }

    private suspend fun exerciseOf(state: ItemState): Exercise? =
        if (state.step.type == ExerciseType.MATCHING) matching(state.step.targets) else state.exerciseId?.let { content.exercise(it) }

    private suspend fun matchingSource(senseId: String): Exercise? =
        content.exercisesFor(senseId).firstOrNull { it.type == ExerciseType.MATCHING }

    /** One matching item over several words; index i of the terms belongs to index i of the definitions. */
    private suspend fun matching(targets: List<String>): Exercise? {
        val pairs = targets.take(Planner.MAX_MATCH).mapNotNull { senseId -> matchingSource(senseId)?.let { senseId to it } }
        if (pairs.size < Planner.MIN_MATCH) return null
        return Exercise(
            id = MATCHING_ID, revision = 1, type = ExerciseType.MATCHING, senseId = null, passageId = null,
            family = MATCHING_ID, partition = "practice",
            payload = ExercisePayload(
                prompt = pairs.first().second.payload.prompt,
                parts = pairs.map { it.second.payload.definition.orEmpty() },
                options = pairs.map { it.second.payload.term.orEmpty() },
                targets = pairs.map { it.first },
            ),
        )
    }

    private suspend fun question(item: SessionItemEntity, state: ItemState): ItemView? {
        var current = state
        var exercise = exerciseOf(current)
        if (exercise == null) {
            exercise = choose(item, current) ?: return null
            current = current.copy(exerciseId = exercise.id, order = displayOrder(exercise, item))
            save(item, current)
        } else if (current.exerciseId == null ||
            current.order.isEmpty() && (exercise.payload.parts.isNotEmpty() || exercise.payload.options.isNotEmpty())
        ) {
            current = current.copy(exerciseId = exercise.id, order = displayOrder(exercise, item))
            save(item, current)
        }
        val sense = (exercise.senseId ?: current.step.senseId)?.let { content.sense(it) }
        val passage = exercise.passageId?.let { content.passage(it) }
        val feedback = if (current.result != null) feedback(exercise, current) else null
        return ItemView.Question(exercise, current, sense, passage, feedback)
    }

    private suspend fun production(item: SessionItemEntity, state: ItemState): ItemView? {
        val exercise = state.exerciseId?.let { content.exercise(it) } ?: choose(item, state) ?: return null
        val current = if (state.exerciseId == null) state.copy(exerciseId = exercise.id).also { save(item, it) } else state
        val targets = content.senses(current.step.targets.ifEmpty { exercise.payload.targets })
        val draft = dao.draft(draftKey(item))?.let { runCatching { json.decodeFromString(WritingDraft.serializer(), it) }.getOrNull() }
        return ItemView.Production(
            exercise, current, targets.values.toList(), exercise.passageId?.let { content.passage(it) },
            item.attemptToken, draft,
        )
    }

    /** Keeps what was typed into the writing task [token], unless that task or its session is over. */
    suspend fun saveDraft(sessionId: String, token: String, draft: WritingDraft): Unit = lock.withLock {
        val session = dao.session(sessionId) ?: return
        if (session.status != "active" && session.status != "interrupted") return
        val item = dao.items(sessionId).firstOrNull { it.attemptToken == token } ?: return
        if (item.status == DONE || item.status == SKIPPED) return
        if (draft.isBlank) {
            dao.deleteDraft(draftKey(item))
        } else {
            dao.saveDraft(DraftEntity(draftKey(item), json.encodeToString(WritingDraft.serializer(), draft), clock.nowMs()))
        }
    }

    private fun draftKey(item: SessionItemEntity) = "writing:${item.sessionId}:${item.attemptToken}"

    /** The order parts or options are shown in: fixed for this item, different from one meeting to the next. */
    private fun displayOrder(exercise: Exercise, item: SessionItemEntity): List<Int> {
        val parts = exercise.payload.parts
        val indices = if (parts.isNotEmpty()) parts.indices.toList() else exercise.payload.options.indices.toList()
        if (indices.size < 2) return indices
        val random = kotlin.random.Random(item.attemptToken.hashCode().toLong())
        var order = indices.shuffled(random)
        // Parts already in order would show the answer.
        while (parts.isNotEmpty() && order == indices) order = indices.shuffled(random)
        return order
    }

    /**
     * A fresh item of the planned type, else a suitable substitute. Delayed checks use only sentences not yet
     * seen, and guided recall only items that offer words to choose from.
     */
    private suspend fun choose(item: SessionItemEntity, state: ItemState): Exercise? {
        val senseId = state.step.senseId ?: return null
        val wanted = state.step.type ?: return null
        val canSpeak = capabilities().canSpeak
        val seen = store.senseState(senseId).seenStems
        val used = dao.items(item.sessionId).mapNotNullTo(mutableSetOf()) { it.exerciseId?.takeIf { id -> id != item.exerciseId } }
        val disputed = store.invalidations()
        val all = content.exercisesFor(senseId).filter {
            (canSpeak || it.type !in AUDIO_REQUIRED) && QuestionKey(it.id, it.revision) !in disputed
        }
        val delayed = wanted == ExerciseType.DELAYED_RECALL
        val pools = (listOf(wanted) + substitutes(wanted, state.step.guided)).map { type ->
            var options = all.filter { it.type == type }
            options = if (delayed) {
                options.sortedBy { if (it.partition == "verification") 0 else 1 }
            } else {
                options.filter { it.partition != "assessment" }
            }
            if (type != ExerciseType.CLOZE) options
            else if (state.step.guided) options.filter { it.payload.options.isNotEmpty() }
            else options.sortedBy { if (it.payload.options.isEmpty()) 0 else 1 }
        }
        fun first(wanted: (Exercise) -> Boolean) = pools.firstNotNullOfOrNull { pool -> pool.firstOrNull(wanted) }
        val fresh = first { it.family !in seen && it.id !in used }
        if (fresh != null || delayed) return fresh
        return first { it.id !in used } ?: first { true }
    }

    private fun substitutes(type: ExerciseType, guided: Boolean): List<ExerciseType> = when (type) {
        ExerciseType.LISTEN_AND_CHOOSE -> listOf(ExerciseType.MEANING_IN_CONTEXT, ExerciseType.WORD_CHOICE)
        ExerciseType.MEANING_IN_CONTEXT -> listOf(ExerciseType.WORD_CHOICE, ExerciseType.LISTEN_AND_CHOOSE)
        ExerciseType.WORD_CHOICE -> listOf(ExerciseType.MEANING_IN_CONTEXT)
        ExerciseType.CLOZE -> if (guided) {
            listOf(ExerciseType.MEANING_IN_CONTEXT, ExerciseType.WORD_CHOICE)
        } else {
            listOf(ExerciseType.DEFINITION_RECALL)
        }
        ExerciseType.DEFINITION_RECALL -> listOf(ExerciseType.CLOZE)
        ExerciseType.DELAYED_RECALL -> listOf(ExerciseType.CLOZE, ExerciseType.DEFINITION_RECALL)
        ExerciseType.SENTENCE_BUILDING, ExerciseType.COLLOCATION, ExerciseType.ERROR_CORRECTION, ExerciseType.WORD_FORMATION ->
            listOf(ExerciseType.SENTENCE_BUILDING, ExerciseType.COLLOCATION, ExerciseType.ERROR_CORRECTION, ExerciseType.WORD_FORMATION)
        else -> emptyList()
    }

    private suspend fun record(item: SessionItemEntity, state: ItemState, exercise: Exercise, rating: Rating?): ItemState {
        if (exercise.type == ExerciseType.MATCHING) return recordPairs(item, state, exercise)
        val senseId = exercise.senseId ?: state.step.senseId ?: ""
        val token = if (state.attemptIndex == 1) item.attemptToken else "${item.attemptToken}#${state.attemptIndex}"
        // After a miss today the answer has been seen, so neither a review nor a second try counts as recall.
        val again = state.step.purpose in SCHEDULING || state.step.reason == Reason.RELEARN
        val restudy = again && senseId.isNotEmpty() && missedToday(item.sessionId, senseId)
        store.recordAnswer(
            AnswerInput(
                senseId = senseId,
                senseRevision = senseId.takeIf { it.isNotEmpty() }?.let { content.sense(it)?.revision } ?: 1,
                questionId = exercise.id,
                questionRevision = exercise.revision,
                exercise = exercise.type.code,
                channel = if (senseId.isEmpty()) null else exercise.channel,
                // Passage questions record how the text was actually taken in.
                skill = when (exercise.payload.skill) {
                    LISTENING_PASSAGE -> if (state.readAsText) Skill.READING else Skill.LISTENING
                    else -> exercise.type.skill
                },
                purpose = if (state.attemptIndex > 1 || restudy || state.synonymTried != null) {
                    Purpose.PRACTICE
                } else {
                    state.step.purpose
                },
                result = state.result ?: AnswerResult.SKIPPED,
                hintUsed = state.hintUsed,
                attemptIndex = state.attemptIndex,
                independent = !state.hintUsed && state.attemptIndex == 1 && !restudy && state.synonymTried == null,
                activeMs = state.activeMs,
                answeredAtMs = state.answeredAtMs,
                stemId = exercise.family,
                responseMode = exercise.type.interaction.name.lowercase(),
                attemptToken = token,
                learnerRating = rating,
                guessed = state.guessed,
                cued = state.step.cue,
            ),
        )
        return state.copy(recorded = true)
    }

    /** A miss earlier in this session, today, showed the answer: recalling it now proves little. */
    private suspend fun missedToday(sessionId: String, senseId: String): Boolean {
        val started = dao.session(sessionId)?.startedAt ?: return false
        val zone = StudyDay.zoneOf(store.learner().zone)
        val today = StudyDay.startMillis(StudyDay.of(clock.nowMs(), zone), zone)
        return dao.missesSince(senseId, maxOf(started, today)) > 0
    }

    /** Elimination can give a pair away, so matching is practice and never schedules a review. */
    private suspend fun recordPairs(item: SessionItemEntity, state: ItemState, exercise: Exercise): ItemState {
        val graded = state.result == AnswerResult.CORRECT || state.result == AnswerResult.INCORRECT
        val targets = exercise.payload.targets
        targets.forEachIndexed { index, senseId ->
            val source = matchingSource(senseId) ?: return@forEachIndexed
            val result = if (!graded) {
                state.result ?: AnswerResult.SKIPPED
            } else if (state.matched[index] == index) {
                AnswerResult.CORRECT
            } else {
                AnswerResult.INCORRECT
            }
            store.recordAnswer(
                AnswerInput(
                    senseId = senseId,
                    senseRevision = content.sense(senseId)?.revision ?: 1,
                    questionId = source.id,
                    questionRevision = source.revision,
                    exercise = source.type.code,
                    channel = source.channel,
                    skill = null,
                    purpose = Purpose.PRACTICE,
                    result = result,
                    hintUsed = state.hintUsed,
                    attemptIndex = state.attemptIndex,
                    independent = false,
                    activeMs = state.activeMs / targets.size,
                    stemId = source.family,
                    responseMode = exercise.type.interaction.name.lowercase(),
                    attemptToken = "${item.attemptToken}:$index",
                    learnerRating = null,
                ),
            )
        }
        return state.copy(recorded = true)
    }

    private suspend fun feedback(exercise: Exercise, state: ItemState): Feedback {
        val result = state.result ?: AnswerResult.SKIPPED
        val payload = exercise.payload
        val answer = when (exercise.type.interaction) {
            Interaction.CHOICE -> payload.correct?.let { payload.options.getOrNull(it) }
            Interaction.ORDER -> payload.orders.firstOrNull()?.joinToString(" ") { payload.parts[it] }
            Interaction.MATCH -> payload.parts.indices.filter { state.matched[it] != it }
                .joinToString("\n") { "${payload.options[it]}: ${payload.parts[it]}" }.ifEmpty { null }
            else -> payload.accepted.firstOrNull()
        }
        // Only a review's rating is worth asking for; right after teaching it would say little.
        val evidence = state.attemptIndex == 1 && !state.hintUsed &&
            (state.step.purpose == Purpose.SCHEDULED_REVIEW || state.step.purpose == Purpose.DELAYED_CHECK) &&
            exercise.channel != null
        val typedLike = exercise.type.interaction != Interaction.CHOICE && exercise.type.interaction != Interaction.MATCH
        val missedWord = (exercise.senseId ?: state.step.senseId)
            ?.takeIf { result != AnswerResult.CORRECT && result != AnswerResult.SKIPPED }
        val keepsSlipping = missedWord != null && store.senseState(missedWord).needsNewApproach
        return Feedback(
            result = result,
            closeness = state.closeness,
            missed = state.missed,
            correctAnswer = answer,
            explanation = payload.explanation,
            canRate = result == AnswerResult.CORRECT && evidence && !state.recorded && exercise.type != ExerciseType.MATCHING,
            canRetry = result != AnswerResult.CORRECT && result != AnswerResult.SKIPPED && typedLike &&
                state.attemptIndex < 3 && state.step.purpose != Purpose.AUDIT,
            // A second miss of the same item gets the same help as a word that keeps slipping.
            closerLook = missedWord?.let { closerLook(it, payload.explanation, keepsSlipping || state.attemptIndex > 1) }
                .orEmpty(),
            keepsSlipping = keepsSlipping,
        )
    }

    private suspend fun closerLook(senseId: String, shown: String?, full: Boolean): List<String> {
        val detail = content.detail(senseId) ?: return emptyList()
        // The study card shows the first example up front, so a later one is more likely to be new.
        val example = detail.studyExamples.lastOrNull { shown == null || it !in shown }
        if (!full) return listOfNotNull(example)
        return listOfNotNull(
            example,
            detail.collocations.take(3).takeIf { it.isNotEmpty() }?.let { "Goes with: ${it.joinToString()}" },
            detail.sense.usageNote,
        )
    }

    private suspend fun current(sessionId: String): Pair<SessionItemEntity, ItemState>? {
        val item = dao.items(sessionId).firstOrNull { it.status != DONE && it.status != SKIPPED } ?: return null
        return item to decode(item.payload)
    }

    private suspend fun save(item: SessionItemEntity, state: ItemState, status: String? = null) {
        val fresh = dao.items(item.sessionId).firstOrNull { it.position == item.position } ?: item
        dao.saveItems(listOf(fresh.copy(exerciseId = state.exerciseId ?: fresh.exerciseId, status = status ?: fresh.status, payload = encode(state))))
    }

    private suspend fun title(request: SessionRequest, theme: String?, steps: List<PlannedStep>): String {
        request.practice?.let { return practiceTitle(it) }
        if (request.audit) return "Weekly check"
        // With nothing new from the chosen topic or list, this is a review and is called one.
        if (steps.all { it.kind == StepKind.EXERCISE }) return "Review"
        request.collectionId?.let { id -> content.collections().firstOrNull { it.id == id }?.let { return it.title } }
        theme?.let { id -> content.topics().firstOrNull { it.id == id }?.let { return it.title } }
        return "Lesson"
    }

    private fun practiceTitle(practice: Practice): String = when (practice) {
        Practice.Difficult -> "Difficult words"
        is Practice.Words -> "Extra practice"
        is Practice.ExamTask -> practice.task
        is Practice.Tagged -> "${practice.tag.title} practice"
        Practice.BuildSentences -> "Sentence building"
        is Practice.OneSkill -> when (practice.skill) {
            Skill.LISTENING -> "Listening practice"
            Skill.SPELLING -> "Spelling practice"
            Skill.USAGE -> "Usage practice"
            Skill.COLLOCATION -> "Collocation practice"
            Skill.WORD_FORMATION -> "Word form practice"
            Skill.PRONUNCIATION -> "Speaking practice"
            else -> "Extra practice"
        }
    }

    private fun encode(state: ItemState): String = json.encodeToString(ItemState.serializer(), state)
    private fun decode(text: String): ItemState = json.decodeFromString(ItemState.serializer(), text)

    private companion object {
        const val PLACEMENT = "placement"
        const val REDRAWS = 30
        /** One definition and four words: safe to ask before a word is taught. */
        val RECOGNITION = setOf(ExerciseType.WORD_CHOICE, ExerciseType.SCREEN_CHOICE)
        /** Recall of a word before it has been taught; a miss puts its lesson into the same session. */
        val VERIFICATIONS = setOf(Reason.CHECK_WHAT_YOU_KNOW, Reason.CHECK_YOUR_CLAIM)
        const val STALE_SESSION_MS = 12L * 60 * 60 * 1000
        val PRODUCED = setOf(Interaction.WRITE, Interaction.SPEAK, Interaction.DIALOGUE)
        const val SOUND_PAIRS = 3
        const val EXAM_ITEMS = 10
        const val IDLE_FACTOR = 4
        const val RECENT_MS = 14L * 24 * 60 * 60 * 1000
        const val ENOUGH_RECALLS = 10
        val SCHEDULING = setOf(Purpose.LEARNING, Purpose.SCHEDULED_REVIEW, Purpose.DELAYED_CHECK)
        const val PENDING = "pending"
        const val MAX_RELEARN = 2
        const val ANSWERED = "answered"
        const val DONE = "done"
        const val SKIPPED = "skipped"
        const val MAX_ITEM_MS = 5L * 60 * 1000
        const val LISTENING_PASSAGE = "listening"
        const val MATCHING_ID = "vs.match"
        val AUDIO_REQUIRED = setOf(
            ExerciseType.LISTEN_AND_CHOOSE, ExerciseType.DICTATION, ExerciseType.LISTEN_AND_COMPLETE, ExerciseType.MINIMAL_PAIRS,
            ExerciseType.REPEAT_AFTER_MODEL, ExerciseType.SHADOWING,
        )
        val json = Json { ignoreUnknownKeys = true }
    }
}
