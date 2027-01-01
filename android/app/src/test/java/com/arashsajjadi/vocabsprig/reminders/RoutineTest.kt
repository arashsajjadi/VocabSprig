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
}
