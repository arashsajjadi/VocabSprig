package com.arashsajjadi.vocabsprig.reminders

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.SettingsStore
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.reports.ReportService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowUsageStatsManager
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class ReminderEngineTest {
    private val zone = ZoneId.of("America/Regina")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = 0L
        fun at(day: Int, hour: Int, minute: Int = 0) {
            now = LocalDateTime.of(2027, 3, day, hour, minute).atZone(zoneId).toInstant().toEpochMilli()
        }
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val calendar = Calendar(zone).apply { at(1, 9) }
    private val settings = SettingsStore(app)
    private val prefs = ReminderPrefsStore(app)
    private lateinit var db: LearnerDatabase
    private lateinit var store: LearnerStore
    private lateinit var engine: ReminderEngine
    private var token = 0
    /** Real words from the packaged content; only those can be due. */
    private lateinit var words: List<String>

    @Before
    fun open() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        db = Room.inMemoryDatabaseBuilder(app, LearnerDatabase::class.java).allowMainThreadQueries().build()
        store = LearnerStore(db, calendar)
        val content = ContentRepository(app, db.dao())
        words = content.database().dao().allSenseTopics().map { it.senseId }.distinct()
        val reports = ReportService(store, content, db.dao(), calendar)
        engine = ReminderEngine(
            settings, prefs, store, db.dao(), reports, ReminderNotifier(app), ScreenActivity(app),
            ReminderScheduler(app), calendar,
        )
        settings.update { Settings(remindersEnabled = true) }
        prefs.update { ReminderPrefs() }
    }

    @After
    fun close() = db.close()

    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun pending() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(ReminderScheduler.NAME).get()
        .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }

    private suspend fun answer(sense: String, correct: Boolean = true) {
        token++
        store.recordAnswer(
            AnswerInput(
                senseId = sense, senseRevision = 1, questionId = "q$token", questionRevision = 1, exercise = "E03",
                channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.SCHEDULED_REVIEW,
                result = if (correct) AnswerResult.CORRECT else AnswerResult.INCORRECT, hintUsed = false,
                attemptIndex = 1, independent = true, activeMs = 20_000, stemId = "stem$token", responseMode = "typed",
                attemptToken = "t$token",
            ),
        )
    }

    /** Words met once long ago, so their reviews are due. */
    private suspend fun wordsDue(count: Int) {
        calendar.at(1, 9)
        repeat(count) { index ->
            store.introduce(words[index], 1)
            answer(words[index])
        }
        calendar.at(20, 18, 2)
    }

    private fun title(notification: Notification) = notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun nothingAppearsWithoutPermissionAndOnlyOneDiscreetReminderWithIt() = runBlocking {
        wordsDue(3)
        assertEquals(Decision.Skip("notifications are not allowed"), engine.run())
        assertTrue(notifications.isEmpty())

        allow()
        val decision = engine.run() as Decision.Post
        assertEquals(Message.Due(3, null), decision.message) // Too few timed answers to quote minutes.
        val shown = notifications.single()
        assertEquals("3 reviews due", title(shown))
        assertEquals("Time to study", shown.publicVersion!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("Start a short review", "Snooze"), shown.actions.map { it.title.toString() })

        calendar.at(20, 18, 10)
        assertEquals(Decision.Skip("already reminded"), engine.run())
        assertEquals(1, notifications.size)
        // Outside the worker each run chains its successor; opening the app leaves exactly one.
        engine.refresh()
        assertEquals(1, pending().size)
    }

    @Test
    fun aRevokedPermissionStopsReminders() = runBlocking {
        wordsDue(1)
        allow()
        assertTrue(engine.run() is Decision.Post)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        calendar.at(20, 20, 1)
        assertEquals(Decision.Skip("notifications are not allowed"), engine.run())
    }

    @Test
    fun finishedStudySuppressesAndMeasuredTimeIsQuoted() = runBlocking {
        allow()
        wordsDue(12)
        assertEquals(Message.Due(12, 4), (engine.run() as Decision.Post).message) // 12 words at 20 seconds.
        calendar.at(21, 17)
        (0 until 5).forEach { answer(words[it]) }
        calendar.at(21, 18, 1)
        assertEquals(Decision.Skip("today's study is done"), engine.run())
    }

    @Test
    fun repeatedSchedulingLeavesOneEvaluationAndTurningOffLeavesNone() = runBlocking {
        repeat(3) { engine.refresh() }
        assertEquals(1, pending().size)
        settings.update { it.copy(remindersPerDay = 0) }
        engine.refresh()
        assertTrue(pending().isEmpty())
        settings.update { it.copy(remindersPerDay = 2) }
        prefs.update { it.copy(primaryDevice = false) }
        engine.refresh()
        assertTrue(pending().isEmpty())
    }

    @Test
    fun snoozeRepeatsInAnHourWithoutUsingTheDailyLimit() = runBlocking {
        allow()
        wordsDue(2)
        engine.run()
        engine.snooze()
        assertTrue(notifications.isEmpty())
        assertEquals(1, pending().size)
        calendar.at(20, 19, 3)
        val repeated = engine.run() as Decision.Post
        assertTrue(repeated.snoozed)
        assertEquals(1, prefs.current().postedAtMs.size)
        assertNull(prefs.current().snoozeUntilMs)
    }

    @Test
    fun theScreenEstimateIsDerivedOnlyWithAccessAndRemovedWhenItIsWithdrawn() = runBlocking {
        val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        for (day in 17..19) {
            listOf(19 to UsageEvents.Event.SCREEN_INTERACTIVE, 20 to UsageEvents.Event.SCREEN_NON_INTERACTIVE)
                .forEach { (hour, type) ->
                    calendar.at(day, hour)
                    usage.addEvent(
                        ShadowUsageStatsManager.EventBuilder.buildEvent().setTimeStamp(calendar.now)
                            .setPackage("another.app").setEventType(type).build(),
                    )
                }
        }
        calendar.at(20, 12)
        val ops = shadowOf(app.getSystemService(AppOpsManager::class.java))
        ops.setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_DEFAULT)
        settings.update { it.copy(screenTimeEstimate = true) }
        engine.refresh()
        assertNull("no access yet", prefs.current().activeHours)

        ops.setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        engine.refresh()
        assertEquals(1 shl 19, prefs.current().activeHours)
        assertEquals(19 * 60, engine.times().first())

        ops.setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)
        engine.refresh()
        assertNull(prefs.current().activeHours)
        assertNull(prefs.current().activeHoursDay)
    }

    @Test
    fun rebootAndClockChangesAreHandledByRegisteredReceivers() {
        // WorkManager enables its boot receiver only while work is pending.
        fun receivers(action: String) = app.packageManager
            .queryBroadcastReceivers(Intent(action).setPackage(app.packageName), PackageManager.MATCH_DISABLED_COMPONENTS)
            .map { it.activityInfo.name }
        assertNotNull(receivers(Intent.ACTION_TIMEZONE_CHANGED).single { it == ReminderReceiver::class.java.name })
        assertNotNull(receivers(Intent.ACTION_TIME_CHANGED).single { it == ReminderReceiver::class.java.name })
        // WorkManager restores pending work after a restart.
        assertTrue(receivers(Intent.ACTION_BOOT_COMPLETED).any { it.startsWith("androidx.work.") })
        val permissions = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
        assertTrue("android.permission.RECEIVE_BOOT_COMPLETED" in permissions)
        assertTrue("android.permission.INTERNET" !in permissions)
        assertTrue("android.permission.ACCESS_NETWORK_STATE" !in permissions)
    }
}
