package com.arashsajjadi.vocabsprig.ui

import android.Manifest
import android.bluetooth.BluetoothManager
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.sync.NearbyScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** U22, nearby sync: what it needs first, the paired devices, and waiting that can be cancelled. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class NearbyScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val adapter get() = app.getSystemService(BluetoothManager::class.java).adapter

    private fun show() = compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { NearbyScreen(app.graph) {} } }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun itAsksForThePermissionBeforeAnythingElse() {
        show()
        await("VocabSprig needs the Nearby devices permission to connect. It never scans.")
        await("Allow nearby devices")
        click("Open Bluetooth settings")
        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, shadowOf(app).nextStartedActivity.action)
    }

    @Test
    fun withBluetoothOffItOffersToTurnItOn() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(false)
        show()
        await("Turn on Bluetooth")
    }

    @Test
    fun pairedDevicesAreListedAndWaitingCanBeCancelled() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
        val device = adapter.getRemoteDevice("00:11:22:33:44:55")
        shadowOf(device).setName("Study tablet")
        shadowOf(adapter).setBondedDevices(setOf(device))
        show()
        await("Study tablet")
        click("Wait for the other device")
        await("Waiting for the other device to choose this one…")
        click("Cancel")
        await("Study tablet")
    }
}
