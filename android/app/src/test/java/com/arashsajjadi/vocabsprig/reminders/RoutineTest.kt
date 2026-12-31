package com.arashsajjadi.vocabsprig.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RoutineTest {
    private val zone = ZoneId.of("America/Regina")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2027, 3, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun theUsualStudyTimeIsTheMedianStartOfRecentDays() {
        val answers = listOf(at(1, 19), at(1, 21), at(2, 19, 30), at(3, 20))
        assertEquals(19 * 60 + 30, Routine.usualStudyMinute(answers, zone, at(4, 9)))
        // 00:30 belongs to the previous study day and counts as late, not early.
        val late = listOf(at(1, 23), at(3, 0, 30), at(4, 0, 45))
        assertEquals(30, Routine.usualStudyMinute(late, zone, at(5, 9)))
        assertNull(Routine.usualStudyMinute(answers.take(3), zone, at(4, 9)))
        assertNull("old habits are forgotten", Routine.usualStudyMinute(answers, zone, at(25, 9)))
    }

    private fun screen(day: Int, from: Int, to: Int) =
        listOf(Routine.Screen(at(day, from, 10), on = true), Routine.Screen(at(day, to, 5), on = false))

    @Test
    fun onlyHoursUsedOnHalfTheDaysSurviveAndQuietHoursAreNeverKept() {
        val quiet = { minute: Int -> minute >= 21 * 60 || minute < 8 * 60 }
        val events = screen(1, 7, 9) + screen(1, 18, 19) + screen(1, 22, 23) + screen(2, 18, 19) + screen(2, 22, 23) +
            screen(3, 12, 13)
        val mask = Routine.activeHours(events, zone, quiet)!!
        val hours = (0 until 24).filter { mask and (1 shl it) != 0 }
        assertEquals(listOf(18, 19), hours)
        assertNull("two days are not a routine", Routine.activeHours(screen(1, 18, 19) + screen(2, 18, 19), zone, quiet))
    }
}
