package com.arashsajjadi.vocabsprig.ui

import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.BatteryManager
import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.DownloadProblem
import com.arashsajjadi.vocabsprig.download.FakeTransfers
import com.arashsajjadi.vocabsprig.download.TransferState
import com.arashsajjadi.vocabsprig.tutor.Compute
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.tutor.record
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import com.arashsajjadi.vocabsprig.ui.tutor.ModelScreen
import com.arashsajjadi.vocabsprig.ui.tutor.ModelState
import com.arashsajjadi.vocabsprig.ui.tutor.SentenceViewModel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayInputStream
import java.time.Duration

/** The AI sentence checker: download a tier, have it checked on this phone, try it, switch and remove. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h4000dp")
class ModelScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val graph = app.graph
    private val loader = FakeLoader()
    private val transfers = FakeTransfers()
    private var passes = true
    private var tried = 0

    @Before
    fun phone() {
        val battery = app.getSystemService(BatteryManager::class.java)
        shadowOf(battery).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 90)
        shadowOf(battery).setIsCharging(true)
        onWifi(true)
        graph.tutorFactory = { TutorModule(graph, loader, FakeModelFiles.tiers, supported = { true }) }
        graph.downloadsFactory = { Downloads(graph, transfers) }
        loader.reply = { settings, prompt, _ ->
            flow {
                ShadowSystemClock.advanceBy(Duration.ofMillis(if (settings.compute == Compute.GPU) 100 else 900))
                emit(
                    when {
                        !passes -> record()
                        "Trees helps" in prompt.message ->
                            record(grammar = "incorrect", required = true, corrected = "Trees help to mitigate the heat.")
                        "We discussed the plan" in prompt.message || "We appealed" in prompt.message -> record()
                        else -> "Hello! Write me a sentence."
                    },
                )
            }
        }
    }

    private fun onWifi(wifi: Boolean) {
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        val type = if (wifi) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
        shadowOf(connectivity).setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED),
        )
        shadowOf(connectivity).setDefaultNetworkActive(true)
    }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        // A download button also names its size.
        compose.onNode((hasText(text) or hasText("$text ·", substring = true)) and hasClickAction())
            .performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** A dialog's button, which has nothing to scroll. */
    private fun confirm(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun show() = compose.setContent {
        VocabSprigTheme(ThemeMode.LIGHT) { ModelScreen(graph, onTryIt = { tried++ }) }
    }

    /** As the background download would: the bytes arrive and are moved into place. */
    private fun arrive(id: String, index: Int) {
        val spec = graph.tutor.catalog.models.first { it.id == id }
        val file = graph.downloads.job.part(graph.tutor.download(id)!!.files.single())
        file.parentFile!!.mkdirs()
        file.writeBytes(FakeModelFiles.tierBytes[index])
        runBlocking { graph.downloads.perform(graph.tutor.download(id)!!) {} }
        transfers.current.value = transfers.current.value - "model:${spec.id}"
        graph.feedback.checkPending()
    }

    @Test
    fun anEmptyPhoneSeesThreeChoicesWithOneRecommended() {
        show()
        listOf("Light", "Balanced", "High accuracy", "Recommended", "Not offered yet", "Download Balanced ·").forEach(::await)
        assertEquals(1, compose.onAllNodes(hasText("Recommended")).fetchSemanticsNodes().size)
        compose.onNode(hasText("Download High accuracy", substring = true)).assertDoesNotExist()
    }

    @Test
    fun aDownloadedModelIsCheckedAndThenCanBeTried() {
        show()
        click("Download Balanced")
        assertEquals(listOf("model:balanced"), transfers.started)
        await("Waiting for a connection")
        transfers.current.value = mapOf("model:balanced" to TransferState.Running(5))
        await("downloaded,")
        click("Cancel")
        assertEquals(listOf("model:balanced"), transfers.cancelled)
        click("Download Balanced")

        arrive("balanced", 1)
        await("The AI sentence checker is ready")
        await("In use")
        click("Try it now")
        assertEquals(1, tried)
    }

    @Test
    fun mobileDataIsAskedAboutFirst() {
        onWifi(false)
        show()
        click("Download Light")
        await("Use mobile data?")
        confirm("Not now")
        assertTrue(transfers.started.isEmpty())
        click("Download Light")
        confirm("Download")
        assertEquals(listOf("model:light"), transfers.started)
    }

    @Test
    fun practiceSaysAModelIsOnItsWayRatherThanOfferingSetUp() {
        transfers.current.value = mapOf("model:light" to TransferState.Running(1))
        val practice = SentenceViewModel(graph, null)
        fun reaches(state: ModelState) = compose.waitUntil("practice shows $state", 30_000) {
            shadowOf(Looper.getMainLooper()).idle()
            practice.ui.value.model == state
        }
        reaches(ModelState.DOWNLOADING)
        assertEquals("Light · Downloading", practice.ui.value.checker)
        transfers.current.value = emptyMap()
        reaches(ModelState.MISSING)
    }

    @Test
    fun withNoNetworkItSaysSoAndStillAsks() {
        shadowOf(app.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        show()
        click("Download Light")
        await("You're offline")
        await("even on mobile data")
        confirm("Download when connected")
        assertEquals(listOf("model:light"), transfers.started)
    }

    @Test
    fun aStoppedDownloadSaysWhyAndCanBeTriedAgain() {
        show()
        transfers.current.value = mapOf("model:light" to TransferState.Failed(DownloadProblem.UNAVAILABLE))
        await("isn't available right now")
        click("Try again")
        assertEquals(listOf("model:light"), transfers.started)
    }

    @Test
    fun theLastCheckedChoiceStaysUntilAnotherPassesAndEachCanBeRemoved() {
        runBlocking { graph.tutor.models.install(ByteArrayInputStream(FakeModelFiles.tierBytes[0]), null) }
        show()
        click("Use Light")
        await("The AI sentence checker is ready")
        passes = false
        click("Download Balanced")
        arrive("balanced", 1)
        await("It didn't pass the test on this phone.")
        await("In use")
        assertEquals("light", graph.tutor.service.inUse()?.spec?.id)

        passes = true
        click("Test again")
        await("Use Light")
        assertEquals("balanced", graph.tutor.service.inUse()?.spec?.id)
        // Switching back to one that passed needs no new check.
        val loads = loader.loads.size
        click("Use Light")
        await("Use Balanced")
        assertEquals("light", graph.tutor.service.inUse()?.spec?.id)
        assertEquals(loads, loader.loads.size)

        click("Remove Light")
        await("Remove Light?")
        confirm("Remove")
        await("Download Light")
        assertEquals(listOf("balanced"), graph.tutor.models.installed().map { it.spec.id })
        assertEquals("balanced", graph.tutor.service.inUse()?.spec?.id)
        await("The AI sentence checker is ready")
    }
}
