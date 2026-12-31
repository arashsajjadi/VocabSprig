package com.arashsajjadi.vocabsprig.learning

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A study day is a calendar date in the learner's goal zone that rolls over at 04:00, so a late evening
 * session counts for the same day. Day numbers are epoch days, which makes elapsed days simple integers
 * that daylight saving changes cannot distort.
 */
object StudyDay {
    private val ROLLOVER: LocalTime = LocalTime.of(4, 0)

    fun of(epochMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDateTime()
            .minusHours(ROLLOVER.hour.toLong()).toLocalDate().toEpochDay()

    fun of(epochMs: Long, zone: String): Long = of(epochMs, zoneOf(zone))

    /** First instant of [day] in [zone]. Skipped local times move forward, as `atZone` defines. */
    fun startMillis(day: Long, zone: ZoneId): Long =
        LocalDate.ofEpochDay(day).atTime(ROLLOVER).atZone(zone).toInstant().toEpochMilli()

    fun zoneOf(id: String): ZoneId = runCatching { ZoneId.of(id) }.getOrDefault(ZoneId.of("UTC"))
}
