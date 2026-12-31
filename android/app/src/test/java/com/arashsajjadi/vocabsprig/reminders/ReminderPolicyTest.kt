package com.arashsajjadi.vocabsprig.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderPolicyTest {
    private val zone = ZoneId.of("America/Regina")

    /** March 2027; the 1st is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0, at: ZoneId = zone): Long =
        LocalDateTime.of(2027, 3, day, hour, minute).atZone(at).toInstant().toEpochMilli()

    private val schedule = ReminderSchedule(
        enabled = true, perDay = 2, wakeMinute = 7 * 60, sleepMinute = 23 * 60,
        quietStartMinute = 21 * 60, quietEndMinute = 8 * 60, primaryDevice = true,
        firstMinute = 18 * 60, secondMinute = 20 * 60, daysMask = 0x7F,
    )

    private val waiting = Situation(
        canPost = true, studiedToday = false, due = 4, estimatedMinutes = 3, lessonOpen = false,
        behindPlan = false, newWordsReady = true, otherDevices = false,
    )

    private fun decide(now: Long, schedule: ReminderSchedule = this.schedule, situation: Situation = waiting) =
        ReminderPolicy.decide(now, zone, schedule, situation)

    private fun reason(decision: Decision) = (decision as Decision.Skip).reason

    @Test
    fun wakingAndQuietHoursMayBothCrossMidnight() {
        val night = schedule.copy(wakeMinute = 14 * 60, sleepMinute = 6 * 60, quietStartMinute = 2 * 60, quietEndMinute = 10 * 60)
        assertTrue(ReminderPolicy.allowed(60, night))
        assertEquals(false, ReminderPolicy.allowed(3 * 60, night)) // Quiet.
        assertEquals(false, ReminderPolicy.allowed(12 * 60, night)) // Asleep.
        assertEquals(false, ReminderPolicy.allowed(22 * 60, schedule)) // Quiet from 21:00.
        assertEquals(false, ReminderPolicy.allowed(7 * 60 + 30, schedule)) // Awake, still quiet until 08:00.
    }

    @Test
    fun quietHoursAlwaysWinAndTimesStayTwoHoursApart() {
        assertEquals(listOf(18 * 60, 20 * 60), ReminderPolicy.times(schedule))
        // Both chosen times fall in quiet hours; the nearest allowed time is used once.
        assertEquals(listOf(16 * 60 + 45), ReminderPolicy.times(schedule.copy(quietStartMinute = 17 * 60, quietEndMinute = 8 * 60)))
        assertEquals(listOf(18 * 60), ReminderPolicy.times(schedule.copy(perDay = 1)))
        assertEquals(listOf(18 * 60), ReminderPolicy.times(schedule.copy(secondMinute = 19 * 60)))
        assertEquals("quiet hours", reason(decide(at(2, 22))))
        assertEquals("quiet hours", reason(decide(at(2, 22), schedule.copy(snoozeUntilMs = at(2, 21, 55)))))
    }

    @Test
    fun aLateRunIsDroppedRatherThanStacked() {
        assertTrue(decide(at(2, 19, 29)) is Decision.Post)
        assertEquals("too late for the last reminder time", reason(decide(at(2, 19, 31))))
        // A run delayed past midnight does not deliver yesterday's reminders in the morning.
        assertEquals("too late for the last reminder time", reason(decide(at(3, 9))))
        assertEquals(at(3, 18), ReminderPolicy.next(at(3, 9), zone, schedule))
    }

    @Test
    fun atMostTheChosenNumberPerDayAndNeverTwiceForOneTime() {
        val once = schedule.copy(postedAtMs = listOf(at(2, 18, 5)), lastShownMs = at(2, 18, 5))
        assertEquals("already reminded", reason(decide(at(2, 18, 30), once)))
        assertTrue(decide(at(2, 20, 6), once) is Decision.Post)
        val twice = once.copy(postedAtMs = once.postedAtMs + at(2, 20, 6), lastShownMs = at(2, 20, 6))
        assertEquals("daily limit reached", reason(decide(at(2, 20, 30), twice)))
        assertEquals("daily limit reached", reason(decide(at(2, 18, 5), once.copy(perDay = 1))))
        // The next day starts afresh.
        assertTrue(decide(at(3, 18), twice) is Decision.Post)
    }

    @Test
    fun aSnoozeRepeatsOutsideTheLimitButStillRespectsQuietHours() {
        val full = schedule.copy(
            postedAtMs = listOf(at(2, 18), at(2, 20)), lastShownMs = at(2, 20), snoozeUntilMs = at(2, 20, 59),
        )
        assertTrue((decide(at(2, 20, 59), full) as Decision.Post).snoozed)
        assertEquals("quiet hours", reason(decide(at(2, 21, 1), full.copy(snoozeUntilMs = at(2, 21)))))
        assertEquals(at(2, 20, 59), ReminderPolicy.next(at(2, 20, 1), zone, full))
    }

    @Test
    fun nothingIsSentAfterStudyOnRestDaysOrFromAnotherDevice() {
        assertEquals("today's study is done", reason(decide(at(2, 18), situation = waiting.copy(studiedToday = true))))
        // Sunday the 7th is a rest day with a Monday to Friday plan.
        assertEquals("rest day", reason(decide(at(7, 18), schedule.copy(daysMask = 0x1F))))
        assertEquals("another device sends reminders", reason(decide(at(2, 18), schedule.copy(primaryDevice = false))))
        assertNull(ReminderPolicy.next(at(2, 9), zone, schedule.copy(primaryDevice = false)))
        assertNull(ReminderPolicy.next(at(2, 9), zone, schedule.copy(enabled = false)))
        assertNull(ReminderPolicy.next(at(2, 9), zone, schedule.copy(perDay = 0)))
        assertEquals("notifications are not allowed", reason(decide(at(2, 18), situation = waiting.copy(canPost = false))))
        assertEquals("the app is open", reason(decide(at(2, 18), situation = waiting.copy(appVisible = true))))
    }

    @Test
    fun dueReviewsComeFirstAndNothingWaitingSendsNothing() {
        fun message(situation: Situation) = (decide(at(2, 18), situation = situation) as Decision.Post).message
        val open = waiting.copy(lessonOpen = true, behindPlan = true)
        assertEquals(Message.Due(4, 3, unfinished = true), message(open))
        assertEquals(Message.Due(4, 3), message(waiting))
        assertEquals(Message.LessonWaiting, message(open.copy(due = 0)))
        assertEquals(Message.PlanBehind, message(open.copy(due = 0, lessonOpen = false)))
        assertEquals(Message.NewLesson, message(waiting.copy(due = 0)))
        assertEquals("nothing is waiting", reason(decide(at(2, 18), situation = waiting.copy(due = 0, newWordsReady = false))))
    }

    @Test
    fun timesFollowTheCurrentZoneAcrossTravelAndDaylightSaving() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals(at(2, 18), ReminderPolicy.next(at(2, 9), zone, schedule))
        assertEquals(at(2, 18, at = tokyo), ReminderPolicy.next(at(2, 9, at = tokyo), tokyo, schedule))
        // Toronto moves its clocks forward on 14 March 2027: the same local time is 23 hours later.
        val toronto = ZoneId.of("America/Toronto")
        val before = at(13, 18, at = toronto)
        val after = ReminderPolicy.next(at(13, 20, at = toronto), toronto, schedule)!!
        assertEquals(at(14, 18, at = toronto), after)
        assertEquals(23L * 60 * 60 * 1000, after - before)
    }

    @Test
    fun routineAndScreenEstimateMoveTimesButNotPastQuietHours() {
        assertEquals(listOf(12 * 60 + 30, 15 * 60), ReminderPolicy.times(schedule.copy(usualMinute = 12 * 60 + 30)))
        // Usually on at 19:00 and not at 18:00.
        assertEquals(listOf(19 * 60), ReminderPolicy.times(schedule.copy(perDay = 1, activeHours = 1 shl 19)))
        assertEquals(listOf(18 * 60), ReminderPolicy.times(schedule.copy(perDay = 1, activeHours = 1 shl 3)))
        assertEquals(listOf(20 * 60), ReminderPolicy.times(schedule.copy(perDay = 1, firstMinute = 20 * 60, activeHours = 1 shl 22)))
    }
}
