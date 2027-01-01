package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.LearnerLinked
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.StudyInterval
import com.arashsajjadi.vocabsprig.learning.History as EventLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ReportEngineTest {
    private val zone = ZoneId.of("America/Regina")
    private val log = EventLog(zone = zone.id)
    /** Each prepared word gets its own device clock, so preparing several never runs one clock backwards. */
    private val prepared = mutableListOf<EventLog>()
    private val events: List<LearningEvent> get() = log.events + prepared.flatMap { it.events }
    private val topics = mapOf("a" to "environment", "b" to "environment", "c" to "housing", "d" to "housing")
    private val titles = mapOf("environment" to "Environment", "housing" to "Housing")

    private fun context(today: Int, goal: GoalSpec? = openGoal, hour: Int = 18, openSession: String? = null) = ReportContext(
        nowMs = log.at(today, hour), goal = goal, topicOf = topics, topicTitles = titles, openSessionId = openSession,
    )

    private val openGoal = GoalSpec("g", 1, "general", GoalMetric.OPEN_PRACTICE, 0, 30, 127, 0)

    private fun report(
        context: ReportContext,
        range: ReportRange = ReportRange.Days(30),
        filter: ReportFilter = ReportFilter(),
        events: List<LearningEvent> = this.events,
    ) = ReportEngine.report(History.replay(events, zone), context, range, filter)

    /** A missed baseline, teaching and three successes, the last one a week later, starting on [day]. */
    private fun retain(sense: String, day: Int) {
        val device = EventLog(origin = "device-$sense", zone = zone.id).also { prepared += it }
        device.answer(sense, device.at(day, 9), correct = false, purpose = Purpose.DIAGNOSTIC)
        device.introduce(sense, device.at(day, 10))
        device.answer(sense, device.at(day + 1), purpose = Purpose.LEARNING)
        device.answer(sense, device.at(day + 3))
        device.answer(sense, device.at(day + 8), purpose = Purpose.DELAYED_CHECK)
    }

    @Test
    fun anEmptyHistoryReportsInsufficientEvidenceAndNoInventedNumbers() {
        val report = report(context(1))
        assertEquals(listOf("0 retained · no change in 30 days", "Remembered after a week: nothing checked that long afterwards yet",
            "Too few checks yet to pick a weak area"), ReportText.summary(report).lines)
        assertEquals(ReportAction.StartLesson, report.action)
        assertNull(report.headline.percent)
        assertNull(report.lapses.percent)
        assertTrue(report.trend.isEmpty())
        assertNull(report.previous)
    }

    @Test
    fun aHistoryShorterThanTheRangeSaysWhenItStarted() {
        retain("a", 20)
        val report = report(context(30))
        assertEquals("1 retained · up 1 since you started on 20 Mar", ReportText.changeLine(report))
        assertTrue(report.window!!.partial)
        assertNull("no earlier window is covered", report.previous)
    }

    @Test
    fun aDueWordWhoseContentIsGoneIsNotCounted() {
        retain("a", 1)
        val later = context(60)
        assertEquals(listOf("a"), report(later).due.map { it.senseId })
        assertTrue(report(later.copy(unavailable = setOf("a"))).due.isEmpty())
    }

    @Test
    fun aWordInTwoCollectionsIsCountedOnce() {
        retain("a", 1)
        val context = context(12).copy(
            collections = listOf(CollectionInfo("x", "First", setOf("a")), CollectionInfo("y", "Second", setOf("a", "b"))),
        )
        val report = report(context, filter = ReportFilter(collectionSenses = setOf("a", "b")))
        assertEquals(1, report.words.retained)
        // Each source still lists the word; the total is not the sum of the rows.
        assertEquals(listOf("First" to 1, "Second" to 1), report.sources.map { it.title to it.retained })
    }

    @Test
    fun sourcedTagsDescribeTheItemsAndDueRetainedWordsAreMarked() {
        retain("a", 1)
        retain("b", 1)
        log.answer("b", log.at(12), correct = false)
        val report = report(context(12).copy(cefrOf = mapOf("a" to "B2", "b" to "B2")))
        val tag = report.profile.tagged.single()
        assertEquals("B2", tag.level)
        assertEquals(Tally(1, 2), tag.recalled)
        assertEquals(0, report.words.retainedDue)
        // Long after the last check the one still retained is due again.
        assertEquals(1, report(context(400)).words.retainedDue)
        assertTrue(report(context(12)).profile.tagged.isEmpty())
    }

    @Test
    fun aDeclineIsShownAsADecline() {
        listOf("a", "b", "c", "d").forEach { retain(it, 1) }
        log.answer("a", log.at(20), correct = false)
        log.answer("b", log.at(20), correct = false)
        val report = report(context(21), ReportRange.Days(7))
        assertEquals("2 retained · down 2 in 7 days", ReportText.changeLine(report))
        assertEquals(Movement(4, 2, 0, 0, 2, 0, 0), report.movement)
        assertEquals(2, report.words.waitingForRecovery)
        assertEquals(4, report.words.everRetained)
        assertEquals(Tally(2, 2), report.lapses) // Both reviews after acquisition were missed.
    }

    @Test
    fun aDisputedQuestionLeavesTheDenominator() {
        listOf("a", "b", "c").forEach {
            log.introduce(it, log.at(1))
            log.answer(it, log.at(9), question = "q-$it", correct = it != "c")
        }
        assertEquals(Tally(2, 3), report(context(10)).headline)
        log.invalidate("q-c", log.at(10))
        assertEquals(Tally(2, 2), report(context(10)).headline)
        assertEquals("Remembered after a week: 2 of 2 correct (100%)", ReportText.recallLine(report(context(10))))
    }

    @Test
    fun wordsKnownBeforeTeachingAreNotCountedAsNewGains() {
        log.answer("a", log.at(1, 9), purpose = Purpose.DIAGNOSTIC) // Recalled before teaching: known.
        retain("b", 1)
        log.introduce("c", log.at(1, 11)) // Taught without a baseline check.
        log.answer("c", log.at(2), purpose = Purpose.LEARNING)
        log.answer("c", log.at(4))
        log.answer("c", log.at(10), purpose = Purpose.DELAYED_CHECK)

        val report = report(context(11))
        // Both words taught here count; only one was shown to be new before it was taught.
        assertEquals("2 retained · up 2 since you started on 1 Mar", ReportText.changeLine(report))
        assertEquals(1, report.words.knownBefore)
        assertEquals(1, report.words.retainedProvenNew)
        assertEquals(2, report.words.introduced)
    }

    @Test
    fun aProfileOrTopicFilterNarrowsTheViewWithoutTouchingHistory() {
        listOf("a", "c").forEach { retain(it, 1) }
        val profile = ReportFilter(profileSenses = setOf("c", "d"))
        assertEquals(1, report(context(12), filter = profile).movement.retainedEnd)
        assertEquals(1, report(context(12), filter = ReportFilter(topicId = "environment")).movement.retainedEnd)
        assertEquals(2, report(context(12)).movement.retainedEnd)
        val both = ReportFilter(profileSenses = setOf("a"), collectionSenses = setOf("c"))
        assertEquals(0, report(context(12), filter = both).movement.retainedEnd)
    }

    @Test
    fun recognitionAndRecallAreReportedApart() {
        log.introduce("a", log.at(1))
        log.answer("a", log.at(9), channel = Channel.RECEPTIVE)
        log.answer("a", log.at(17), correct = false)
        val report = report(context(18))
        assertEquals("Remembered after a week: 0 of 1 correct (0%)", ReportText.recallLine(report))
        assertEquals(Tally(1, 1), report.recognition.week)
        val filtered = report(context(18), filter = ReportFilter(channel = Channel.RECEPTIVE))
        assertEquals("Recognised after a week: 1 of 1 correct (100%)", ReportText.recallLine(filtered))
    }

    @Test
    fun immediateSuccessIsNotDelayedRecall() {
        log.introduce("a", log.at(1, 9))
        log.answer("a", log.at(1, 10), purpose = Purpose.LEARNING) // An hour later.
        log.answer("a", log.at(3, 10)) // Two days later.
        log.answer("a", log.at(11, 10)) // Eight days later.
        log.answer("a", log.at(30, 10)) // Nineteen days later.
        log.answer("a", log.at(30, 11), attempt = 2, correct = false) // A retry never counts.
        val recall = report(context(30)).recall
        assertEquals(Delays(Tally(1, 1), Tally(1, 1), Tally(1, 1), Tally(1, 1)), recall)
    }

    @Test
    fun auditAnswersAreKeptApartFromScheduledReviews() {
        log.introduce("a", log.at(1))
        log.answer("a", log.at(9), purpose = Purpose.AUDIT, correct = false)
        val report = report(context(10))
        assertEquals(Tally(0, 1), report.audit)
        assertEquals(Tally(), report.headline)
    }

    @Test
    fun aSecondDeviceAnsweringTheSameReviewIsNotCountedTwice() {
        log.introduce("a", log.at(1))
        log.answer("a", log.at(3), opportunity = "a.productive.after.none")
        val tablet = EventLog(origin = "tablet", zone = zone.id)
        tablet.answer("a", tablet.at(4), opportunity = "a.productive.after.none", correct = false)
        val report = report(context(10), events = log.events + tablet.events)
        assertEquals(1, report.firstPass.total)
        assertEquals(2, report.devices)
    }

    @Test
    fun overlappingStudyTimeCountsOnce() {
        fun interval(id: String, origin: String, seq: Long, fromMinute: Int, toMinute: Int) = StudyInterval(
            eventId = id, learnerId = "learner-1", originId = origin, originSeq = seq,
            occurredAtUtcMs = log.at(5, 11), studyZone = zone.id, offsetMinutes = -360,
            startUtcMs = log.at(5, 10, fromMinute), endUtcMs = log.at(5, 10, toMinute),
        )
        val events = listOf(interval("i1", "phone", 1, 0, 30), interval("i2", "tablet", 1, 20, 40))
        val report = report(context(6), events = events + events)
        assertEquals(40 * 60_000L, report.studyMillis)
        assertEquals(1, report.activeDays)
    }

    @Test
    fun comparisonsUseTheSameLengthOfTimeImmediatelyBefore() {
        retain("a", 1) // Retained on day 9.
        retain("b", 8) // Retained on day 16.
        val report = report(context(20), ReportRange.Days(7))
        val previous = report.previous!!
        assertEquals(StudyDay.of(log.at(7), zone) to StudyDay.of(log.at(13), zone), previous.fromDay to previous.toDay)
        assertEquals(1, previous.net)
        assertEquals(1, report.movement.net)
    }

    @Test
    fun aPastCustomRangeShowsTheCountAtItsEnd() {
        retain("a", 1)
        retain("b", 10)
        val day = { d: Int -> StudyDay.of(log.at(d), zone) }
        val report = report(context(30), ReportRange.Custom(day(2), day(12)))
        assertEquals("1 retained · up 1 from 2 Mar to 12 Mar", ReportText.changeLine(report))
    }

    @Test
    fun theSessionRangeCoversOnlyTheLastSession() {
        retain("a", 1)
        log.answer("b", log.at(20, 9), purpose = Purpose.DIAGNOSTIC, correct = false)
        val session = SessionWindow("s", log.at(20, 8), log.at(20, 10), open = false)
        val report = report(context(21).copy(session = session), ReportRange.Session)
        assertEquals("1 retained · no change in your last session", ReportText.changeLine(report))
        assertEquals(Tally(0, 1), report.firstPass)
        assertEquals(
            listOf("0 min active · 0 of 1 first answers correct", "0 new words met · 0 newly retained"),
            ReportText.summary(report).lines.take(2),
        )
        assertEquals("0 retained · no session yet", ReportText.changeLine(report(context(1), ReportRange.Session, events = emptyList())))
    }

    @Test
    fun aLessonInProgressIsTheNextThingToDo() {
        retain("a", 1)
        assertEquals(ReportAction.Resume("s1"), report(context(12, openSession = "s1")).action)
        assertEquals("Continue your lesson", ReportText.actionLabel(report(context(12, openSession = "s1"))))
        assertEquals(ReportAction.SetGoal, report(context(12, goal = null)).action)
    }

    @Test
    fun rangeCodesRoundTrip() {
        val ranges = listOf(
            ReportRange.Session, ReportRange.Today, ReportRange.Days(3), ReportRange.Days(90), ReportRange.AllTime,
            ReportRange.Custom(100, 120),
        )
        assertEquals(ranges, ranges.map { ReportRange.parse(it.code) })
        assertEquals(ReportRange.DEFAULT, ReportRange.parse("custom:x"))
    }

    @Test
    fun forecastsWaitForEnoughEvidence() {
        val goal = GoalSpec("g", 1, "general", GoalMetric.INTRODUCED, 50, 30, 127, 0, deadlineDay = 1_000_000)
        val none = PaceEvidence(100, null, emptySet(), emptyList(), emptyList(), 0, 0, 0, 500)
        assertEquals(Outlook.TooEarly("Forecasts start after 3 active days."), Forecast.outlook(goal, 0, 50, none))
        val threeDays = none.copy(firstDay = 98, activeDays = setOf(98, 99, 100))
        assertEquals(Outlook.TooEarly("Forecasts start after 20 answered questions."), Forecast.outlook(goal, 0, 50, threeDays))
        val answered = threeDays.copy(answerDays = List(20) { 99L })
        assertEquals(Outlook.TooEarly("Forecasts start once 5 new words have been introduced."),
            Forecast.outlook(goal, 0, 50, answered))
        val introduced = answered.copy(introductionDays = List(6) { 99L })
        assertTrue(Forecast.outlook(goal, 6, 50, introduced) is Outlook.Projected)
        assertEquals(Outlook.TooEarly("Forecasts of retained words need 10 words introduced at least two weeks ago."),
            Forecast.outlook(goal.copy(metric = GoalMetric.RETAINED), 6, 50, introduced))
        assertEquals(Outlook.Reached, Forecast.outlook(goal, 50, 50, none))
        assertEquals(Outlook.PastDeadline, Forecast.outlook(goal.copy(deadlineDay = 99), 0, 50, none))
        assertEquals(Outlook.NotApplicable, Forecast.outlook(goal.copy(deadlineDay = null), 0, 50, none))
    }

    @Test
    fun anEarlyRateOfNewWordsIsCappedByTheTimeEachWillCost() {
        val goal = GoalSpec("g", 1, "general", GoalMetric.INTRODUCED, 200, 10, 127, 0, deadlineDay = 130)
        val evidence = PaceEvidence(
            today = 100, firstDay = 96, activeDays = (96L..100L).toSet(), answerDays = List(40) { 99L },
            introductionDays = List(50) { 98L }, matured = 0, maturedRetained = 0, pipeline = 50, remaining = 500,
            secondsPerDay = 600,
        )
        // Ten minutes a day afford about 1.25 new words with their reviews, not the ten a day seen so far.
        assertEquals(
            Outlook.Projected(OutlookStatus.BEHIND, 78, 97, 130), Forecast.outlook(goal, 50, 200, evidence),
        )
        // After a month the observed rate already carries the reviews.
        assertEquals(
            Outlook.Projected(OutlookStatus.BEHIND, 90, 117, 130),
            Forecast.outlook(goal, 50, 200, evidence.copy(firstDay = 60)),
        )
    }

    @Test
    fun aPlanPastItsDateIsSummedUpFromWhatHappenedSinceItStarted() {
        retain("before", 1) // Retained before the plan began.
        retain("a", 20)
        retain("b", 21)
        val known = EventLog(origin = "device-k", zone = zone.id).also { prepared += it }
        known.answer("k", known.at(20, 9), purpose = Purpose.DIAGNOSTIC)
        val goal = GoalSpec(
            "g", 1, "general", GoalMetric.RETAINED, 10, 30, 127,
            startDay = StudyDay.of(log.at(15), zone), deadlineDay = StudyDay.of(log.at(40), zone),
        )
        assertNull(report(context(40, goal)).planEnd)

        val end = report(context(41, goal)).planEnd!!
        assertEquals(2, end.newDurable)
        assertEquals(2, end.netSinceStart)
        assertEquals(1, end.previouslyKnown)
        assertEquals(0, end.unresolved)
        assertEquals(report(context(41, goal)).due.size, end.dueNow)
    }

    @Test
    fun theReplayAgreesWithTheProjectionThatSchedulesReviews() {
        val regina = EventLog(origin = "phone", zone = "America/Regina")
        regina.answer("a", regina.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC)
        regina.introduce("a", regina.at(1, 10))
        regina.answer("a", regina.at(2, 23), purpose = Purpose.LEARNING)
        val tokyo = EventLog(origin = "tablet", zone = "Asia/Tokyo")
        tokyo.answer("a", regina.at(2, 23, 30), purpose = Purpose.SCHEDULED_REVIEW)
        // Dated after the clock that reads it: not trusted by either.
        regina.answer("a", regina.at(40), purpose = Purpose.SCHEDULED_REVIEW)
        retain("gone", 1)
        val extra = listOf(
            LearnerLinked(1, "link", "learner-1", "phone", 90, regina.at(3), "America/Regina", -360, listOf("x"), "America/Regina"),
            DataErased(1, "erase", "learner-1", "phone", 91, regina.at(12), "America/Regina", -360, "personal_entry", listOf("gone")),
        )
        val all = events + tokyo.events + regina.events + extra
        val now = regina.at(20)
        val projected = Projector.project(all, nowMs = now).senses
        assertEquals(projected, History.replay(all, zone, now).states)
        assertTrue("gone" !in projected)
    }

    @Test
    fun goalProgressCountsOnlyWordsGainedSinceTheGoalStarted() {
        retain("a", 1)
        retain("b", 20)
        val goal = openGoal.copy(metric = GoalMetric.RETAINED, target = 10, startDay = StudyDay.of(log.at(15), zone))
        val report = report(context(30, goal = goal))
        assertEquals(1, report.goal!!.done)
    }
}
