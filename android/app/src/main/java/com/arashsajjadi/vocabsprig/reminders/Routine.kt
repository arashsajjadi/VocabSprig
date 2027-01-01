package com.arashsajjadi.vocabsprig.reminders

import com.arashsajjadi.vocabsprig.learning.StudyDay
import java.time.Instant
import java.time.ZoneId

/** Coarse habits used only to move reminder times. Nothing finer than an hour is kept. */
object Routine {
    private const val MIN_DAYS = 3
    private const val LOOKBACK_DAYS = 14
    private const val ROLLOVER = 4 * 60

    /** The usual start of study: the median first answer of recent study days, or null with fewer than three. */
    fun usualStudyMinute(answerTimes: List<Long>, zone: ZoneId, nowMs: Long): Int? {
        val from = StudyDay.of(nowMs, zone) - LOOKBACK_DAYS
        // Minutes are counted from 04:00 so that a late night does not average into the morning.
        val starts = answerTimes.groupBy { StudyDay.of(it, zone) }
            .filterKeys { it >= from }
            .map { (_, times) ->
                val first = Instant.ofEpochMilli(times.min()).atZone(zone)
                (first.hour * 60 + first.minute - ROLLOVER).mod(24 * 60)
            }
            .sorted()
        if (starts.size < MIN_DAYS) return null
        return (starts[starts.size / 2] + ROLLOVER).mod(24 * 60)
    }
}
