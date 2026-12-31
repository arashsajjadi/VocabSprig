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

    /** A screen turning on or off, without any app or package information. */
    data class Screen(val atMs: Long, val on: Boolean)

    /**
     * A 24-bit mask of hours in which the screen was on on at least half of the observed days. Quiet hours are
     * never recorded, and fewer than three observed days give no estimate.
     */
    fun activeHours(events: List<Screen>, zone: ZoneId, quiet: (minute: Int) -> Boolean): Int? {
        val seen = mutableMapOf<Long, MutableSet<Int>>()
        var onSince: Long? = null
        for (event in events.sortedBy { it.atMs }) {
            if (event.on) {
                onSince = onSince ?: event.atMs
            } else {
                onSince?.let { cover(it, event.atMs, zone, seen) }
                onSince = null
            }
        }
        if (seen.size < MIN_DAYS) return null
        var mask = 0
        for (hour in 0 until 24) {
            if (quiet(hour * 60) || quiet(hour * 60 + 30)) continue
            if (seen.values.count { hour in it } * 2 >= seen.size) mask = mask or (1 shl hour)
        }
        return mask
    }

    private fun cover(from: Long, to: Long, zone: ZoneId, seen: MutableMap<Long, MutableSet<Int>>) {
        var time = Instant.ofEpochMilli(from).atZone(zone)
        val end = Instant.ofEpochMilli(to).atZone(zone)
        // A screen left on for more than a day says nothing about routine.
        if (to - from > 24L * 60 * 60 * 1000) return
        while (time < end) {
            seen.getOrPut(time.toLocalDate().toEpochDay()) { mutableSetOf() } += time.hour
            time = time.plusHours(1).withMinute(0).withSecond(0).withNano(0)
        }
    }
}
