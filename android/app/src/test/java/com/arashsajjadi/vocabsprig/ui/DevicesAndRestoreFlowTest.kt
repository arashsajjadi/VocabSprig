package com.arashsajjadi.vocabsprig.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.sync.FakeKeyStore
import com.arashsajjadi.vocabsprig.sync.TestDevice
import com.arashsajjadi.vocabsprig.sync.forgetFileProviderPaths
import com.arashsajjadi.vocabsprig.sync.format.TransferHeader
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** U22 and the paths into it through the real screens: restore, join by file, share and the erase guard. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class DevicesAndRestoreFlowTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()

    @Before
    fun setUp() {
        FakeKeyStore.install()
        forgetFileProviderPaths()
        // Settings plans reminders, which needs WorkManager whichever test ran first.
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        // The settings store lives as long as the test process, so each test starts it empty.
        runBlocking { app.graph.settings.clear() }
    }

    private fun await(text: String) {
        try {
            rule.waitUntil("“$text” is shown", TIMEOUT_MS) {
                rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            rule.onRoot(useUnmergedTree = true).printToLog("DEBUG")
            org.robolectric.shadows.ShadowLog.getLogsForTag("DEBUG").forEach { println(it.msg) }
            throw e
        }
    }

    private fun click(text: String) {
        await(text)
        val node = rule.onNodeWithText(text)
        // Fixed screens such as Welcome have nothing to scroll.
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun openSettings() {
        rule.waitUntil("Today is shown", TIMEOUT_MS) {
            rule.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithContentDescription("Settings").performClick()
    }

    /** A device used recently, with a goal and two words, and its backup or progress file. */
    private fun fileFromAnotherDevice(kind: TransferKind): Uri = runBlocking {
        TestDevice("other").use { other ->
            other.clock.now = System.currentTimeMillis() - 3_600_000
            other.goal(100)
            other.answer("sense.a")
            other.answer("sense.b")
            val bytes = if (kind == TransferKind.BACKUP) other.backup() else other.file()
            File(app.cacheDir, "incoming.${kind.extension}").apply { writeBytes(bytes) }.let(Uri::fromFile)
        }
    }

    private fun keyCode() = TestDevice.KEY.code()

    @Test
    fun aBackupIsRestoredFromTheWelcomeScreen() {
        val file = fileFromAnotherDevice(TransferKind.BACKUP)
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Restore or join a device")
            click("Restore a backup")
            await("Choose a file")
            app.graph.sync.incoming.offer(file)

            await("This file needs the recovery key")
            rule.onNodeWithText("Recovery key").performTextInput("not the key")
            click("Open the file")
            await("That recovery key doesn't open this file")

            rule.onNodeWithText("Recovery key").performTextClearance()
            rule.onNodeWithText("Recovery key").performTextInput(keyCode())
            click("Open the file")
            await("Backup from Phone other")
            assertEquals(0, runBlocking { app.graph.learnerDatabase.dao().eventCount() })

            click("Restore")
            await("Restore this backup?")
            rule.onAllNodesWithText("Restore")[1].performClick()
            await("Restored 2 words")
            click("Continue")
            await("Today")
        }
        assertEquals(2, runBlocking { app.graph.store.allSenseStates().size })
        assertEquals(true, runBlocking { app.graph.settings.current().onboarded })
    }

    @Test
    fun progressFromAnotherDeviceIsImportedAndListed() {
        val file = fileFromAnotherDevice(TransferKind.SYNC)
        runBlocking { app.graph.settings.update { it.copy(theme = ThemeMode.DARK, speechRate = 0.8f) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Restore or join a device")
            click("Import progress from another device")
            app.graph.sync.incoming.offer(file)
            await("This file needs the recovery key")
            rule.onNodeWithText("Recovery key").performTextInput(keyCode())
            click("Open the file")

            await("Progress from Phone other")
            // The title says "Import" too; only the button is clickable.
            rule.onNode(hasText("Import") and hasClickAction()).performScrollTo().performClick()
            await("Imported")
            await("That was one way")
            click("Done")
            await("Today")

            openSettings()
            click("Sync & backup")
            await("Exchanged by file")
            await("Phone other")
        }
        // Progress travels between devices; each one keeps its own preferences.
        val settings = runBlocking { app.graph.settings.current() }
        assertEquals(ThemeMode.DARK to 0.8f, settings.theme to settings.speechRate)
    }

    @Test
    fun sharingProgressSendsAFileWithoutClaimingItArrived() {
        runBlocking {
            app.graph.settings.update { it.copy(onboarded = true) }
            app.graph.store.setGoal(
                com.arashsajjadi.vocabsprig.learning.GoalSpec(
                    "goal", 0, "celpip-general", com.arashsajjadi.vocabsprig.learning.GoalMetric.RETAINED, 100, 30,
                    127, 20_000,
                ),
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openSettings()
            click("Sync & backup")
            click("Send progress as a file")
            click("Share")
            await("Sending is one-way")
            assertEquals(0, rule.onAllNodesWithText("Synced", substring = true).fetchSemanticsNodes().size)
        }
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        @Suppress("DEPRECATION")
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        val header = app.contentResolver.openInputStream(uri)!!.use { TransferHeader.read(it).first }
        assertEquals(TransferKind.SYNC, header.kind)
        assertNotNull(app.graph.sync.keys.find(header.keyId))
    }

    @Test
    fun erasingNeedsTheExtraTick() {
        runBlocking { app.graph.settings.update { it.copy(onboarded = true) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            openSettings()
            click("About")
            click("Delete data")
            click("Erase all data")
            await("Erase all data?")
            rule.onNode(hasText("Erase") and hasClickAction()).assertIsNotEnabled()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}
