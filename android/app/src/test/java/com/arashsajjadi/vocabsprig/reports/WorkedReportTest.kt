package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Rating
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.History as EventLog
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

/**
 * The worked 30-day report of section 14.1, built from real events so every number comes out of the reducer
 * and planner. All words and figures are synthetic.
 *
 * 320 words are retained before the period. In it, 96 new words meet every condition, 12 older ones are
 * missed and 5 of those recover. A separate sample of 200 words is checked eight days after teaching:
 * 178 correct, 32 of 40 in Environment. Six Environment reviews are due.
 */
class WorkedReportTest {
    private val zone = ZoneId.of("America/Regina")
    private val log = EventLog(zone = zone.id)

    private val baseline = (0 until 320).map { "b%03d".format(it) }
    private val gains = (0 until 96).map { "n%02d".format(it) }
    private val sample = (0 until 200).map { "s%03d".format(it) }
    private val environmentDue = baseline.take(6)
    private val lapsed = baseline.subList(6, 18)
    private val recovered = lapsed.take(5)

    private val topicOf: Map<String, String> = buildMap {
        environmentDue.forEach { put(it, "environment") }
        baseline.drop(6).forEach { put(it, "finance") }
        gains.forEach { put(it, "science") }
        val sampleTopics = listOf("environment", "housing", "health", "travel", "media")
        sample.forEachIndexed { index, id -> put(id, sampleTopics[index / 40]) }
    }
    private val titles = mapOf(
        "environment" to "Environment", "finance" to "Finance", "science" to "Science", "housing" to "Housing",
        "health" to "Health", "travel" to "Travel", "media" to "Media",
    )
    private val collection = (baseline + gains + sample).toSet()

    /** One device records in time order, so steps are collected first and then written oldest first. */
    private fun buildHistory() {
        val steps = mutableListOf<Pair<Long, () -> Unit>>()
        fun at(day: Int, step: (Long) -> Unit) {
            val time = log.at(day)
            steps += time to { step(time) }
        }
        fun answer(sense: String, day: Int, purpose: Purpose, correct: Boolean = true, rating: Rating? = null) = at(day) {
            log.answer(sense, it, correct = correct, purpose = purpose,
                rating = rating ?: if (correct) Rating.Good else Rating.Again)
        }
        fun teach(sense: String, day: Int) {
            answer(sense, day - 1, Purpose.DIAGNOSTIC, correct = false)
            at(day) { log.introduce(sense, it) }
        }
        for (sense in baseline) {
            teach(sense, 40)
            answer(sense, 41, Purpose.LEARNING)
            answer(sense, 43, Purpose.SCHEDULED_REVIEW)
            answer(sense, 49, Purpose.DELAYED_CHECK)
        }
        // Only the six Environment words are left to fall due; the rest are pushed far ahead.
        (baseline - environmentDue.toSet()).forEach { answer(it, 65, Purpose.SCHEDULED_REVIEW, rating = Rating.Easy) }
        for (sense in gains) {
            teach(sense, 72)
            answer(sense, 73, Purpose.LEARNING)
            answer(sense, 75, Purpose.SCHEDULED_REVIEW)
            answer(sense, 80, Purpose.DELAYED_CHECK)
        }
        lapsed.forEach { answer(it, 90, Purpose.SCHEDULED_REVIEW, correct = false) }
        sample.forEach { teach(it, 92) }
        recovered.forEach { answer(it, 93, Purpose.SCHEDULED_REVIEW) }
        // Seven-day checks: 32 of 40 in Environment, 146 of 160 elsewhere.
        val wrongPerGroup = listOf(8, 3, 3, 4, 4)
        sample.forEachIndexed { index, sense ->
            answer(sense, 100, Purpose.SCHEDULED_REVIEW, correct = index % 40 >= wrongPerGroup[index / 40])
        }
        steps.sortedBy { it.first }.forEach { it.second() }
    }

    private fun context(goal: GoalSpec, candidates: Set<String> = collection) = ReportContext(
        nowMs = log.at(100, 18),
        goal = goal,
        topicOf = topicOf,
        topicTitles = titles,
        goalScope = candidates,
        goalCandidates = candidates,
        collections = listOf(CollectionInfo("fixture", "Fixture collection", collection)),
    )

    private val collectionGoal = GoalSpec(
        goalId = "g", revision = 1, profileId = "general", metric = GoalMetric.COLLECTION_COVERAGE, target = 0,
        minutesPerDay = 60, daysMask = 127, startDay = 0, collectionIds = listOf("fixture"),
    )

    @Test
    fun theThirtyDayReportReadsExactlyAsSpecified() {
        buildHistory()
        val history = History.replay(log.events, zone)
        val report = ReportEngine.report(history, context(collectionGoal), ReportRange.Days(30))
        val summary = ReportText.summary(report)

        assertEquals(
            listOf(
                "409 retained · up 89 in 30 days",
                "Remembered after a week: 178 of 200 correct (89%)",
                "Environment · 6 reviews due",
            ),
            summary.lines,
        )
        assertEquals("Practise those 6", summary.actionLabel)
        val action = summary.action as ReportAction.Practise
        assertEquals(environmentDue, action.senseIds.sorted())

        // Details explain why 96 new achievements are a net gain of 89.
        assertEquals(Movement(320, 409, 96, 0, 12, 5, 0), report.movement)
        assertEquals(
            "96 words newly met every retention check; 12 retained earlier were missed and 5 of them recovered. " +
                "Net change: +89.",
            ReportText.movementSentence(report.movement),
        )
        assertEquals(Tally(178, 200), report.recall.week)

        // The eight missed checks and the six due prompts are different things.
        val environment = report.topics.single { it.topicId == "environment" }
        assertEquals(Tally(32, 40), environment.week)
        assertEquals(8, environment.week.total - environment.week.correct)
        assertEquals(6, environment.due)
        assertEquals(Tally(146, 160), report.topics.filter { it.topicId != "environment" }
            .fold(Tally()) { total, row -> total + row.week })

        // Last point of the trend is the current count, with the losses and recoveries visible.
        assertEquals(409, report.trend.last().retained)
        assertEquals(listOf(320, 320, 320, 416, 404), report.trend.take(5).map { it.retained })
    }

    @Test
    fun aDeadlineGoalAddsProgressAndOutlookToTheFirstLine() {
        buildHistory()
        val more = (0 until 2000).mapTo(mutableSetOf()) { "x$it" }
        val goal = collectionGoal.copy(
            metric = GoalMetric.RETAINED, target = 1200, deadlineDay = StudyDay.of(log.at(200), zone),
        )
        val report = ReportEngine.report(History.replay(log.events, zone), context(goal, collection + more), ReportRange.Days(30))

        assertEquals("409 of 1,200 retained · up 89 in 30 days · outlook: could go either way", ReportText.changeLine(report))
        assertEquals(
            "At your pace over the last four weeks: about 990 to 1,450 by 16 Sep 2026. " +
                "The target of 1,200 is inside that range but not assured.",
            ReportText.outlookDetail(report.goal!!),
        )
    }

    @Test
    fun deliveringEveryEventTwiceChangesNothing() {
        buildHistory()
        val once = ReportEngine.report(History.replay(log.events, zone), context(collectionGoal), ReportRange.Days(30))
        val twice = History.replay((log.events + log.events).reversed(), zone)
        val again = ReportEngine.report(twice, context(collectionGoal), ReportRange.Days(30))
        assertEquals(once, again)
    }
}
