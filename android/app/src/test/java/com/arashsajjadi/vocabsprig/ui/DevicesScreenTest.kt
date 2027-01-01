package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.PeerEntity
import com.arashsajjadi.vocabsprig.data.learner.QuarantineEntity
import com.arashsajjadi.vocabsprig.sync.FakeKeyStore
import com.arashsajjadi.vocabsprig.ui.sync.DevicesScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** U22: devices seen, removing and forgetting them, set-aside records, renaming and the ways out. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h3000dp")
class DevicesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
    private val opened = mutableListOf<String>()

    @Before
    fun seed() {
        FakeKeyStore.install()
        runBlocking {
            val dao = graph.learnerDatabase.dao()
            dao.savePeer(PeerEntity("tablet", "Study tablet", "ab".repeat(32), 1_000, 2_000, revoked = false))
            dao.savePeer(PeerEntity("old", "Old phone", null, 1_000, 2_000, revoked = false))
            dao.quarantine(QuarantineEntity("q1", "event-1", "conflicting content", "{}", 2_000))
        }
    }

    private fun show() {
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                DevicesScreen(
                    graph,
                    onNearby = { opened += "nearby" },
                    onImport = { opened += "import" },
                )
            }
        }
        await("Study tablet")
    }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun peers() = runBlocking { graph.learnerDatabase.dao().peers().associateBy { it.originId } }

    @Test
    fun devicesAreListedAndEveryWayOutOpens() {
        show()
        compose.onNodeWithText("Paired").assertExists()
        compose.onNodeWithText("Exchanged by file").assertExists()
        listOf("Connect a device nearby", "Import a file", "Restore from a backup").forEach { click(it) }
        assertEquals(listOf("nearby", "import", "import"), opened)
        click("Show recovery key")
        await("Your recovery key")
    }

    @Test
    fun setAsideRecordsCanBeDiscardedAndDevicesRemovedForgottenAndRenamed() {
        show()
        await("1 record didn't match what's already here")
        click("Discard set-aside records")
        compose.waitUntil(30_000) { compose.onAllNodesWithText("set aside", substring = true).fetchSemanticsNodes().isEmpty() }
        assertTrue(runBlocking { graph.learnerDatabase.dao().quarantined() }.isEmpty())

        click("Remove")
        await("Remove Study tablet?")
        // The dialog's own button is the last one reading "Remove".
        val buttons = compose.onAllNodes(hasText("Remove") and hasClickAction())
        buttons[buttons.fetchSemanticsNodes().lastIndex].performClick()
        await("Removed Study tablet.")
        await("Removed. It must be confirmed again before connecting.")
        assertTrue(peers().getValue("tablet").revoked)

        val forget = compose.onAllNodes(hasText("Forget") and hasClickAction())
        forget[0].performScrollTo().performClick()
        compose.waitUntil(30_000) { peers().size == 1 }

        click("Rename")
        compose.onNodeWithText("Device name").performTextReplacement("Kitchen phone")
        click("Save name")
        await("Kitchen phone")
        assertEquals("Kitchen phone", runBlocking { graph.sync.engine.overview().deviceName })
        assertNull(opened.firstOrNull())
    }

    @Test
    fun aNewRecoveryKeyIsShownAsSoonAsItIsMade() {
        show()
        val old = graph.sync.keys.primaryOrCreate().code()
        click("Remove")
        await("Remove Study tablet?")
        compose.onNodeWithText("Also make a new recovery key").performClick()
        val buttons = compose.onAllNodes(hasText("Remove") and hasClickAction())
        buttons[buttons.fetchSemanticsNodes().lastIndex].performClick()
        await("Your new recovery key")
        val new = graph.sync.keys.primaryOrCreate().code()
        assertNotEquals(old, new)
        compose.onNodeWithText("Copy").performClick()
        await("Copied")
    }
}
