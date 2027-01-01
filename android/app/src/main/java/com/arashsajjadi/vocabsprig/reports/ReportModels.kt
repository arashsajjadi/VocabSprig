package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Skill

/** The periods a report can cover. Days are study days, which roll over at 04:00 in the learner's zone. */
sealed interface ReportRange {
    data object Session : ReportRange
    data object Today : ReportRange
    data class Days(val count: Int) : ReportRange
    data object AllTime : ReportRange

    /** Both ends included. */
    data class Custom(val fromDay: Long, val toDay: Long) : ReportRange

    /** Compact form for navigation arguments and saved state. */
    val code: String
        get() = when (this) {
            Session -> "session"
            Today -> "today"
            is Days -> "$count"
            AllTime -> "all"
            is Custom -> "custom:$fromDay:$toDay"
        }

    companion object {
        val PRESET_DAYS = listOf(3, 7, 14, 30, 90)
        val DEFAULT = Days(30)

        fun parse(code: String): ReportRange = when {
            code == "session" -> Session
            code == "today" -> Today
            code == "all" -> AllTime
            code.startsWith("custom:") -> code.split(':').let { parts ->
                val from = parts.getOrNull(1)?.toLongOrNull()
                val to = parts.getOrNull(2)?.toLongOrNull()
                if (from == null || to == null) DEFAULT else Custom(minOf(from, to), maxOf(from, to))
            }
            else -> code.toIntOrNull()?.takeIf { it > 0 }?.let { Days(it) } ?: DEFAULT
        }
    }
}

/**
 * Which words and answers a report looks at. Profiles and collections arrive as the sets of senses they
 * contain, so a word in two of them is still one word.
 */
data class ReportFilter(
    val profileSenses: Set<String>? = null,
    val collectionSenses: Set<String>? = null,
    val topicId: String? = null,
    val channel: Channel? = null,
    val skill: Skill? = null,
) {
    val narrowsWords: Boolean get() = profileSenses != null || collectionSenses != null || topicId != null
    val isEmpty: Boolean get() = !narrowsWords && channel == null && skill == null
}

/** A collection and the senses in it, for the source breakdown. */
data class CollectionInfo(val id: String, val title: String, val senses: Set<String>)

/** The most recent session on this device. */
data class SessionWindow(val id: String, val fromMs: Long, val toMs: Long, val open: Boolean)

/** Facts about the catalogue and the learner's current plan that the event log does not hold. */
data class ReportContext(
    val nowMs: Long,
    val goal: GoalSpec? = null,
    val topicOf: Map<String, String> = emptyMap(),
    val topicTitles: Map<String, String> = emptyMap(),
    /** Source-supported frequency band 1 (common) to 5 (rare). Not a test level. */
    val bandOf: Map<String, Int> = emptyMap(),
    /** Sourced CEFR tags of the material. They describe the item, never the learner. */
    val cefrOf: Map<String, String> = emptyMap(),
    /** Senses that count toward the goal's number; null counts every sense. */
    val goalScope: Set<String>? = null,
    /** Senses the goal can introduce, including ones already introduced. */
    val goalCandidates: Set<String> = emptySet(),
    val collections: List<CollectionInfo> = emptyList(),
    val session: SessionWindow? = null,
    val openSessionId: String? = null,
    /** Words with a history whose content is no longer installed; they cannot be practised. */
    val unavailable: Set<String> = emptySet(),
    /** Words whose week-later check waits for a question not seen before. */
    val pendingChecks: Set<String> = emptySet(),
)

/** A count of first answers. A report never turns a zero total into a percentage. */
data class Tally(val correct: Int = 0, val total: Int = 0) {
    val percent: Int? get() = if (total == 0) null else (correct * 200 + total) / (2 * total)

    operator fun plus(other: Tally) = Tally(correct + other.correct, total + other.total)

    companion object {
        fun of(checks: List<Check>) = Tally(checks.count { it.correct }, checks.size)
    }
}

/** Delayed first answers split by how long the word had not been studied. */
data class Delays(
    /** Less than 24 hours: immediate success, shown apart from delayed recall. */
    val sameDay: Tally = Tally(),
    val oneToSixDays: Tally = Tally(),
    /** The "7-day" window: from 168 hours to just under 14 days. */
    val week: Tally = Tally(),
    val longer: Tally = Tally(),
)

data class Window(
    val fromMs: Long,
    val toMs: Long,
    val fromDay: Long,
    val toDay: Long,
    /** The learner's history begins inside this window, so it is shorter than it looks. */
    val partial: Boolean,
)

/** How the newly retained count moved. The parts always add up to the net change. */
data class Movement(
    val retainedStart: Int,
    val retainedEnd: Int,
    /** Words that met every retention condition for the first time in the window. */
    val newlyQualified: Int,
    val newlyQualifiedLost: Int,
    /** Words retained before the window that were then missed. */
    val earlierMissed: Int,
    val earlierMissedBack: Int,
    /** Words missed before the window that have regained retention in it. */
    val olderRecovered: Int,
) {
    val net: Int get() = retainedEnd - retainedStart
}

/** Counts of words in their current state. */
data class WordCounts(
    val retained: Int,
    /** Of the retained words, those a check before teaching showed were new. */
    val retainedProvenNew: Int,
    val everRetained: Int,
    val knownBefore: Int,
    val introduced: Int,
    val beingLearned: Int,
    val waitingForRecovery: Int,
    val recovered: Int,
    val difficult: Int,
    val untested: Int,
    /** Retained words with a review due now, so the evidence for them is getting old. */
    val retainedDue: Int,
    /** Distinct words recalled or recognised at least once on a first try. */
    val productiveUse: Int,
    val receptiveUse: Int,
    /** Words used correctly in at least one of the learner's own checked sentences. */
    val ownSentences: Int = 0,
    /** Words whose week-later check waits for a question not seen before. */
    val pendingChecks: Int = 0,
)

data class DuePrompt(val senseId: String, val channel: Channel?, val topicId: String?)

data class TopicRow(
    val topicId: String,
    val title: String,
    val week: Tally,
    val delayed: Tally,
    val due: Int,
    val retained: Int,
    val introduced: Int,
)

/** The one thing worth doing next, and why. */
sealed interface Focus {
    /** A topic with enough delayed checks that is clearly behind the rest. */
    data class Weak(val topicId: String, val title: String, val missed: Int, val total: Int, val due: List<String>) : Focus
    data class Due(val prompts: List<String>) : Focus
    data object Sparse : Focus
    data object Clear : Focus
}

sealed interface ReportAction {
    /** Exactly the words due now. [senseIds] repeats a word that is due in two channels. */
    data class Practise(val senseIds: List<String>, val topicId: String?, val channel: Channel? = null) : ReportAction
    data class PracticeTopic(val topicId: String) : ReportAction
    data object ShortCheck : ReportAction
    data object StartLesson : ReportAction
    data class Resume(val sessionId: String) : ReportAction
    data object SetGoal : ReportAction
}

data class GoalProgress(
    val metric: GoalMetric,
    val done: Int,
    val target: Int,
    /** Change in [done] over the report window. */
    val change: Int,
    val outlook: Outlook,
)

data class TrendPoint(val day: Long, val retained: Int)

data class Comparison(val fromDay: Long, val toDay: Long, val net: Int, val week: Tally, val studyMillis: Long)

data class BandEvidence(val band: Int, val recalled: Tally, val recognised: Tally)

data class TaggedEvidence(val level: String, val recalled: Tally, val recognised: Tally)

/** Answers in this app, described without any exam or CEFR claim. */
data class VocabularyProfile(
    val bands: List<BandEvidence>,
    val reading: Tally,
    val listening: Tally,
    val written: Int,
    val spoken: Int,
    val tagged: List<TaggedEvidence> = emptyList(),
    /** Words recalled when their first letters were shown, by each word's latest such answer. */
    val guided: Tally = Tally(0, 0),
)

data class SourceRow(val title: String, val size: Int, val introduced: Int, val retained: Int)

/** Shown once a numeric plan's date has passed. */
data class PlanEnd(
    val netSinceStart: Int,
    val previouslyKnown: Int,
    val newDurable: Int,
    val unresolved: Int,
    val dueNow: Int,
    val dueNextWeek: Int,
)

data class Report(
    val range: ReportRange,
    val filter: ReportFilter,
    val nowMs: Long,
    val today: Long,
    /** Study day of the first event, or null with no history. */
    val historyStartDay: Long?,
    /** Null only for the Session range before any session. */
    val window: Window?,
    val movement: Movement,
    val words: WordCounts,
    val recall: Delays,
    val recognition: Delays,
    /** The headline figure: productive recall, or the channel or skill being filtered on. */
    val headline: Tally,
    val lapses: Tally,
    val audit: Tally,
    /** All first independent answers in the window, the session's first-pass results. */
    val firstPass: Tally,
    val introducedInRange: Int,
    val skills: Map<Skill, Tally>,
    val topics: List<TopicRow>,
    val due: List<DuePrompt>,
    val dueNextWeek: Int,
    val focus: Focus,
    val action: ReportAction,
    val goal: GoalProgress?,
    val trend: List<TrendPoint>,
    val studyMillis: Long,
    val activeDays: Int,
    val previous: Comparison?,
    val profile: VocabularyProfile,
    val sources: List<SourceRow>,
    val devices: Int,
    val planEnd: PlanEnd?,
)
