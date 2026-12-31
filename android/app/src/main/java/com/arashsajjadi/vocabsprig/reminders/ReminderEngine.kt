package com.arashsajjadi.vocabsprig.reminders

import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.SettingsStore
import com.arashsajjadi.vocabsprig.data.learner.LearnerDao
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.reports.Consistency
import com.arashsajjadi.vocabsprig.reports.History
import com.arashsajjadi.vocabsprig.reports.Outlook
import com.arashsajjadi.vocabsprig.reports.OutlookStatus
import com.arashsajjadi.vocabsprig.reports.ReportEngine
import com.arashsajjadi.vocabsprig.reports.ReportRange
import com.arashsajjadi.vocabsprig.reports.ReportService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one reminder evaluation path. Permissions, completed work, zone, waking hours and the clock are read
 * again immediately before anything is posted.
 */
class ReminderEngine(
    private val settings: SettingsStore,
    private val prefs: ReminderPrefsStore,
    private val store: LearnerStore,
    private val dao: LearnerDao,
    private val reports: ReportService,
    private val notifier: ReminderNotifier,
    private val screen: ScreenActivity,
    private val scheduler: ReminderScheduler,
    private val clock: AppClock,
    private val appVisible: () -> Boolean = { false },
) {
    private val lock = Mutex()

    /** After the app opens or a setting changes: forget what is showing and plan the next evaluation. */
    suspend fun refresh() = lock.withLock {
        val current = settings.current()
        updateScreenEstimate(current)
        scheduler.replace(ReminderPolicy.next(clock.nowMs(), clock.zone(), schedule(current)), clock.nowMs())
    }

    /** The app is in front, so a shown reminder has done its job. */
    fun dismiss() = notifier.cancel()

    /** The scheduled evaluation. It posts at most one reminder and plans the next. */
    suspend fun run(): Decision = lock.withLock {
        val current = settings.current()
        updateScreenEstimate(current)
        val schedule = schedule(current)
        val now = clock.nowMs()
        val zone = clock.zone()
        // Cheap reasons come first, so nothing is loaded when reminders are off.
        val idle = !schedule.enabled || schedule.perDay <= 0 || !schedule.primaryDevice
        val situation = if (idle) NOTHING else gather()
        val decision = ReminderPolicy.decide(now, zone, schedule, situation)
        if (decision is Decision.Post) notifier.post(decision.message, situation.otherDevices)
        prefs.update {
            val posted = decision is Decision.Post
            it.copy(
                // Snoozed repeats do not count toward the daily limit, but they do keep the gap to the next one.
                postedAtMs = if (posted && !(decision as Decision.Post).snoozed) it.postedAtMs + now else it.postedAtMs,
                lastShownMs = if (posted) now else it.lastShownMs,
                // A snooze is used once; one that lands in quiet hours is dropped, not deferred.
                snoozeUntilMs = it.snoozeUntilMs?.takeIf { until -> until > now },
                lastDecision = describe(decision, now),
            )
        }
        scheduler.then(ReminderPolicy.next(now, zone, schedule(current)), now)
        decision
    }

    /** One more reminder in an hour, outside the daily cap. */
    suspend fun snooze() {
        notifier.cancel()
        prefs.update { it.copy(snoozeUntilMs = clock.nowMs() + ReminderPolicy.SNOOZE_MS) }
        refresh()
    }

    /** The reminder times as they would be used today, after quiet hours and spacing. */
    suspend fun times(): List<Int> = ReminderPolicy.times(schedule(settings.current()))

    private suspend fun schedule(current: Settings): ReminderSchedule {
        val own = prefs.current()
        val zone = clock.zone()
        val usual = if (!own.followRoutine) null else {
            val now = clock.nowMs()
            val times = dao.attemptsBetween(now - ROUTINE_DAYS * DAY_MS, now + 1).map { it.occurredAt }
            Routine.usualStudyMinute(times, zone, now)
        }
        return ReminderSchedule(
            enabled = current.remindersEnabled,
            perDay = current.remindersPerDay,
            wakeMinute = current.wakeMinute,
            sleepMinute = current.sleepMinute,
            quietStartMinute = current.quietStartMinute,
            quietEndMinute = current.quietEndMinute,
            primaryDevice = own.primaryDevice,
            firstMinute = own.firstMinute,
            secondMinute = own.secondMinute,
            daysMask = own.daysMask ?: store.activeGoal()?.daysMask ?: ALL_DAYS,
            usualMinute = usual,
            activeHours = own.activeHours.takeIf { current.screenTimeEstimate },
            snoozeUntilMs = own.snoozeUntilMs,
            postedAtMs = own.postedAtMs,
            lastShownMs = own.lastShownMs,
        )
    }

    private suspend fun gather(): Situation {
        val data = reports.load()
        val history = data.history
        val context = data.context
        val today = StudyDay.of(context.nowMs, history.zone)
        val studied = today in Consistency.qualifyingDays(history, reports.completedSessionDays())
        val due = ReportEngine.duePrompts(history, context).size
        val goal = context.goal
        val outlook = reports.report(data, ReportRange.Today).goal?.outlook
        val others = history.origins.size > 1 || dao.devices().any { !it.isCurrent }
        return Situation(
            canPost = notifier.canPost(),
            studiedToday = studied,
            due = due,
            estimatedMinutes = minutes(history, due),
            lessonOpen = context.openSessionId != null,
            behindPlan = (outlook as? Outlook.Projected)?.status == OutlookStatus.BEHIND,
            newWordsReady = goal != null && goal.metric != GoalMetric.OPEN_PRACTICE &&
                context.goalCandidates.any { history.states[it]?.instructedAtMs == null },
            otherDevices = others,
            appVisible = appVisible(),
        )
    }

    /** Time for the due reviews from the learner's own recent answers, or null with too few to measure. */
    private fun minutes(history: History, due: Int): Int? {
        val recent = history.checks.filter { it.purpose != Purpose.DIAGNOSTIC && it.activeMs > 0 }
            .sortedByDescending { it.atMs }.take(SAMPLE).map { it.activeMs }.sorted()
        if (due == 0 || recent.size < MIN_SAMPLE) return null
        return ((recent[recent.size / 2] * due + 59_999) / 60_000).toInt().coerceAtLeast(1)
    }

    /**
     * Refreshes the screen estimate at most once a day. Without the setting or the access it is removed, so
     * nothing derived outlives the permission.
     */
    private suspend fun updateScreenEstimate(current: Settings) {
        val own = prefs.current()
        if (!current.screenTimeEstimate || !screen.granted()) {
            if (own.activeHours != null || own.activeHoursDay != null) {
                prefs.update { it.copy(activeHours = null, activeHoursDay = null) }
            }
            return
        }
        val now = clock.nowMs()
        val day = StudyDay.of(now, clock.zone())
        if (own.activeHoursDay == day) return
        val quiet = schedule(current)
        val mask = Routine.activeHours(screen.screenEvents(now - ESTIMATE_DAYS * DAY_MS, now), clock.zone()) {
            ReminderPolicy.quiet(it, quiet)
        }
        prefs.update { it.copy(activeHours = mask, activeHoursDay = day) }
    }

    private fun describe(decision: Decision, now: Long): String = when (decision) {
        is Decision.Post -> "posted at $now"
        is Decision.Skip -> "${decision.reason} at $now"
    }

    private companion object {
        const val ALL_DAYS = 0x7F
        const val SAMPLE = 50
        const val MIN_SAMPLE = 10
        const val ESTIMATE_DAYS = 14
        const val ROUTINE_DAYS = 15
        const val DAY_MS = 24L * 60 * 60 * 1000
        val NOTHING = Situation(false, false, 0, null, false, false, false, false)
    }
}
