package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDao
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.MilestoneEntity
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.pendingDelayedChecks
import com.arashsajjadi.vocabsprig.session.PRACTICE_SESSION
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** A filter option the learner can pick by name. */
data class Option(val id: String, val title: String)

data class FilterOptions(val profiles: List<Option>, val collections: List<Option>, val topics: List<Option>)

/** The learner's choice on the Progress screen, by id. */
data class ReportChoice(
    val profileId: String? = null,
    val collectionId: String? = null,
    val topicId: String? = null,
    val channel: Channel? = null,
    val skill: Skill? = null,
)

/** Gathers the event log and catalogue facts the report engines need. */
class ReportService(
    private val store: LearnerStore,
    private val content: ContentRepository,
    private val dao: LearnerDao,
    private val clock: AppClock,
) {
    data class Data(val history: History, val context: ReportContext)

    suspend fun load(): Data = withContext(Dispatchers.Default) {
        val zone = StudyDay.zoneOf(store.learner().zone)
        val history = History.replay(store.events(), zone, clock.nowMs())
        Data(history, context(history))
    }

    suspend fun report(data: Data, range: ReportRange, choice: ReportChoice = ReportChoice()): Report {
        val filter = filter(choice)
        return withContext(Dispatchers.Default) { ReportEngine.report(data.history, data.context, range, filter) }
    }

    private suspend fun context(history: History): ReportContext {
        val now = clock.nowMs()
        val goal = store.activeGoal()
        val catalogue = content.database().dao()
        val topics = content.topics()
        val topicIds = topics.mapTo(mutableSetOf()) { it.id }
        val overlayTopics = dao.allOverlaySenses().mapNotNull { sense ->
            strings(sense.topics).firstOrNull { it in topicIds }?.let { sense.id to it }
        }.toMap()
        val topicOf = catalogue.allSenseTopics().filter { it.isPrimary }.associate { it.senseId to it.topicId } + overlayTopics
        val memberships = dao.memberships()
        val collections = (content.collections().map { it.id to it.title } +
            memberships.map { it.collectionId to it.collectionTitle })
            .distinctBy { it.first }
            .map { (id, title) -> CollectionInfo(id, title, content.collectionSenseIds(id).toSet()) }
        val scope = goal?.collectionIds?.takeIf { it.isNotEmpty() }
            ?.flatMapTo(mutableSetOf()) { id -> content.collectionSenseIds(id) }
        val latest = dao.recentSessions(1).firstOrNull()
        val open = dao.openSession()
        val available = content.senses(history.states.keys.toList())
        return ReportContext(
            nowMs = now,
            goal = goal,
            topicOf = topicOf,
            topicTitles = topics.associate { it.id to it.title },
            unavailable = history.states.keys - available.keys,
            bandOf = available.values
                .mapNotNull { sense -> sense.band?.let { sense.id to it } }.toMap(),
            cefrOf = content.database().dao().cefrTags().associate { it.id to it.cefr },
            goalScope = scope,
            goalCandidates = goal?.let { content.candidates(it).mapTo(mutableSetOf()) { c -> c.senseId } }.orEmpty(),
            collections = collections,
            session = latest?.let {
                val active = it.status == "active" || it.status == "interrupted"
                SessionWindow(it.id, it.startedAt, it.endedAt?.takeIf { !active } ?: now, active)
            },
            openSessionId = open?.id,
            pendingChecks = pendingDelayedChecks(store, content, now),
        )
    }

    suspend fun options(): FilterOptions = FilterOptions(
        profiles = content.profiles().map { Option(it.id, it.title) },
        collections = (content.collections().map { Option(it.id, it.title) } +
            dao.memberships().map { Option(it.collectionId, it.collectionTitle) }).distinctBy { it.id },
        topics = content.topics().map { Option(it.id, it.title) },
    )

    private suspend fun filter(choice: ReportChoice) = ReportFilter(
        profileSenses = choice.profileId?.let { id -> content.database().dao().candidates(id).mapTo(mutableSetOf()) { it.id } },
        collectionSenses = choice.collectionId?.let { content.collectionSenseIds(it).toSet() },
        topicId = choice.topicId,
        channel = choice.channel,
        skill = choice.skill,
    )

    /**
     * The motivation view, recording any improvement award it finds. Recording ignores keys already there, so
     * an award is earned once. Null when achievements are switched off.
     */
    suspend fun motivation(data: Data, enabled: Boolean): Motivation? {
        val improvements = withContext(Dispatchers.Default) {
            MotivationEngine.improvements(data.history, data.context.topicOf)
        }
        dao.addMilestones(improvements.map { MilestoneEntity(it.key, it.atMs, seen = false) })
        val awards = dao.milestones().map { Triple(it.key, it.achievedAt, it.seen) }
        val completed = completedSessionDays()
        return withContext(Dispatchers.Default) {
            MotivationEngine.build(data.history, data.context, awards, completed, enabled)
        }
    }

    suspend fun acknowledgeMilestones() = dao.markMilestonesSeen()

    /** The latest award the learner has not looked at yet, by title. */
    suspend fun unseenMilestone(): String? {
        val latest = dao.milestones().filter { !it.seen }.maxByOrNull { it.achievedAt } ?: return null
        val titles = content.topics().associate { it.id to it.title }
        return MotivationEngine.evidence(latest.key, emptyList(), titles).first
    }

    /** Days a set session was finished. Practice is chosen freely, so finishing it alone does not count. */
    suspend fun completedSessionDays(): Set<Long> = dao.recentSessions(Int.MAX_VALUE)
        .filter { it.status == "completed" && it.kind != PRACTICE_SESSION }
        .mapTo(mutableSetOf()) { it.studyDay }

    private fun strings(json: String): List<String> =
        runCatching { Json.decodeFromString(ListSerializer(String.serializer()), json) }.getOrDefault(emptyList())
}
