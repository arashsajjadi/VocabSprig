package com.arashsajjadi.vocabsprig.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** One method: the preferences file is shared by every test in the process. */
@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
    private val store = SettingsStore(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun defaultsThenUpdatesKeepOtherValuesAndCanClearOptionalOnes() = runBlocking {
        // An earlier test in this process may have changed the shared preferences.
        store.clear()
        val defaults = store.current()
        assertEquals(Settings(), defaults)

        store.update { it.copy(theme = ThemeMode.DARK, voiceName = "en-ca-x", estimatedBand = 4) }
        store.update { it.copy(speechRate = 0.8f) }
        assertEquals(
            defaults.copy(theme = ThemeMode.DARK, voiceName = "en-ca-x", estimatedBand = 4, speechRate = 0.8f),
            store.current(),
        )

        store.update { it.copy(voiceName = null, estimatedBand = null) }
        assertNull(store.current().voiceName)
        assertNull(store.current().estimatedBand)
        assertEquals(ThemeMode.DARK, store.current().theme)
    }
}
