package com.arashsajjadi.vocabsprig.reminders

import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.StudyDay
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Everything that fixes when a reminder may appear, read fresh before each evaluation. */
data class ReminderSchedule(
    val enabled: Boolean,
    val perDay: Int,
    val wakeMinute: Int,
    val sleepMinute: Int,
    val quietStartMinute: Int,
    val quietEndMinute: Int,
    val primaryDevice: Boolean,
    val firstMinute: Int,
    val secondMinute: Int,
    /** Reminder weekdays, Monday bit 0. */
    val daysMask: Int,
    /** Usual start of study, only when the learner asked for reminders around it. */
    val usualMinute: Int? = null,
    /** Hours the screen is usually on, only with the optional estimate. */
    val activeHours: Int? = null,
    val snoozeUntilMs: Long? = null,
    /** Reminders that count toward the daily limit. */
    val postedAtMs: List<Long> = emptyList(),
    /** The last reminder shown, snoozed repeats included. */
    val lastShownMs: Long? = null,
)

/** What is waiting, gathered just before posting. */
data class Situation(
    val canPost: Boolean,
    val studiedToday: Boolean,
    val due: Int,
    /** From measured answer times, or null without enough of them. */
    val estimatedMinutes: Int?,
    val lessonOpen: Boolean,
    val behindPlan: Boolean,
    val newWordsReady: Boolean,
    val otherDevices: Boolean,
    /** The learner is looking at the app, which already shows what is waiting. */
    val appVisible: Boolean = false,
)

sealed interface Message {
    /** [unfinished]: an open session has to be continued before a new review can start. */
    data class Due(val count: Int, val minutes: Int?, val unfinished: Boolean = false) : Message
    data object LessonWaiting : Message
    data object PlanBehind : Message
    data object NewLesson : Message
}

sealed interface Decision {
    data class Post(val message: Message, val snoozed: Boolean) : Decision

    /** [reason] is for the debug view; nothing is posted. */
    data class Skip(val reason: String) : Decision
}

/**
 * When and what to remind (section 14.4). Quiet hours and waking hours may cross midnight, a late run is
 * dropped rather than delivered stale, and nothing is stacked.
 */
object ReminderPolicy {
    const val FRESH_MS = 90L * 60 * 1000
    const val MIN_GAP_MS = 2L * 60 * 60 * 1000
    const val SNOOZE_MS = 60L * 60 * 1000
    private const val DAY_MINUTES = 24 * 60
    private const val MIN_SPACING = 120
    private const val ROUTINE_GAP = 150
    private const val SEARCH_STEP = 15

    private fun within(minute: Int, start: Int, end: Int): Boolean =
        if (start <= end) minute >= start && minute < end else minute >= start || minute < end

    fun quiet(minute: Int, schedule: ReminderSchedule): Boolean =
        within(minute, schedule.quietStartMinute, schedule.quietEndMinute)

    /** Inside waking hours and outside quiet hours; quiet hours always win. */
    fun allowed(minute: Int, schedule: ReminderSchedule): Boolean {
        val awake = schedule.wakeMinute == schedule.sleepMinute ||
            within(minute, schedule.wakeMinute, schedule.sleepMinute)
        return awake && !quiet(minute, schedule)
    }

    /** The day's reminder times in minutes after midnight, moved into allowed hours and spaced apart. */
    fun times(schedule: ReminderSchedule): List<Int> {
        val chosen = schedule.usualMinute?.let { listOf(it, (it + ROUTINE_GAP) % DAY_MINUTES) }
            ?: listOf(schedule.firstMinute, schedule.secondMinute)
        return chosen.take(schedule.perDay.coerceIn(0, 2))
            .mapNotNull { nearestAllowed(towardScreenUse(it, schedule), schedule) }
            .fold(emptyList<Int>()) { kept, minute ->
                if (kept.any { apart(it, minute) < MIN_SPACING }) kept else kept + minute
            }
            .sorted()
    }

    private fun apart(a: Int, b: Int): Int = minOf((a - b).mod(DAY_MINUTES), (b - a).mod(DAY_MINUTES))

    /** Moves a time up to two hours toward an allowed hour when the screen is usually on. */
    private fun towardScreenUse(minute: Int, schedule: ReminderSchedule): Int {
        val active = schedule.activeHours ?: return minute
        if (active and (1 shl minute / 60) != 0) return minute
        return listOf(1, -1, 2, -2)
            .map { (minute / 60 + it).mod(24) * 60 + minute % 60 }
            .firstOrNull { active and (1 shl it / 60) != 0 && allowed(it, schedule) }
            ?: minute
    }

    private fun nearestAllowed(minute: Int, schedule: ReminderSchedule): Int? {
        if (allowed(minute, schedule)) return minute
        return (SEARCH_STEP..DAY_MINUTES / 2 step SEARCH_STEP).asSequence()
            .flatMap { sequenceOf((minute - it).mod(DAY_MINUTES), (minute + it).mod(DAY_MINUTES)) }
            .firstOrNull { allowed(it, schedule) }
    }

    private fun minuteOf(epochMs: Long, zone: ZoneId): Int =
        Instant.ofEpochMilli(epochMs).atZone(zone).let { it.hour * 60 + it.minute }

    /** Slot instants on the calendar dates around [nowMs]; `atZone` handles daylight-saving gaps. */
    private fun slots(nowMs: Long, zone: ZoneId, schedule: ReminderSchedule, days: IntRange): List<Long> {
        val date = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val times = times(schedule)
        return days.flatMap { offset ->
            times.map { date.plusDays(offset.toLong()).atTime(LocalTime.of(it / 60, it % 60)).atZone(zone).toInstant().toEpochMilli() }
        }.sorted()
    }

    fun decide(nowMs: Long, zone: ZoneId, schedule: ReminderSchedule, situation: Situation): Decision {
        if (!schedule.enabled || schedule.perDay <= 0) return Decision.Skip("reminders are off")
        if (!schedule.primaryDevice) return Decision.Skip("another device sends reminders")
        if (!situation.canPost) return Decision.Skip("notifications are not allowed")
        if (situation.appVisible) return Decision.Skip("the app is open")
        if (!allowed(minuteOf(nowMs, zone), schedule)) return Decision.Skip("quiet hours")
        if (situation.studiedToday) return Decision.Skip("today's study is done")

        val snoozed = schedule.snoozeUntilMs?.let { nowMs >= it && nowMs - it <= FRESH_MS } == true
        if (!snoozed) {
            val slot = slots(nowMs, zone, schedule, -1..0).lastOrNull { it <= nowMs }
            if (slot == null || nowMs - slot > FRESH_MS) return Decision.Skip("too late for the last reminder time")
            if (!Feasibility.isStudyDay(StudyDay.of(slot, zone), schedule.daysMask)) return Decision.Skip("rest day")
            val today = StudyDay.of(nowMs, zone)
            val posted = schedule.postedAtMs.filter { StudyDay.of(it, zone) == today }
            if (posted.size >= schedule.perDay) return Decision.Skip("daily limit reached")
            val recent = schedule.lastShownMs?.let { nowMs - it < MIN_GAP_MS } == true
            if (recent || posted.any { it >= slot }) return Decision.Skip("already reminded")
        }
        val message = when {
            situation.due > 0 -> Message.Due(situation.due, situation.estimatedMinutes, situation.lessonOpen)
            situation.lessonOpen -> Message.LessonWaiting
            situation.behindPlan -> Message.PlanBehind
            situation.newWordsReady -> Message.NewLesson
            else -> return Decision.Skip("nothing is waiting")
        }
        return Decision.Post(message, snoozed)
    }

    /**
     * The next moment to evaluate, or null when this device should not remind at all. Rest days and finished
     * study are decided at that moment, so a changed plan is honoured without rescheduling.
     */
    fun next(nowMs: Long, zone: ZoneId, schedule: ReminderSchedule): Long? {
        if (!schedule.enabled || schedule.perDay <= 0 || !schedule.primaryDevice) return null
        val slot = slots(nowMs, zone, schedule, 0..2).firstOrNull { it > nowMs }
        val snooze = schedule.snoozeUntilMs?.takeIf { it > nowMs }
        return listOfNotNull(slot, snooze).minOrNull()
    }
}
