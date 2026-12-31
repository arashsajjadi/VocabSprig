package com.arashsajjadi.vocabsprig.sync.nearby

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class BluetoothLinkTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val link = BluetoothLink(application)

    @Test
    fun nearbyPermissionIsAskedForOnAndroid12AndUp() = runBlocking {
        assertEquals(Manifest.permission.BLUETOOTH_CONNECT, link.missingPermission())
        assertTrue(runCatching { link.pairedDevices() }.exceptionOrNull() is SecurityException)
        assertTrue(runCatching { link.listen() }.exceptionOrNull() is SecurityException)

        shadowOf(application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertNull(link.missingPermission())
        // The test adapter starts switched off.
        assertTrue(runCatching { link.pairedDevices() }.exceptionOrNull() is IOException)
    }

    @Test
    @Config(sdk = [30])
    fun olderAndroidNeedsNoRuntimePermission() {
        assertNull(link.missingPermission())
    }

    @Test
    fun theManifestAsksForNothingBeyondConnecting() {
        val requested = application.packageManager
            .getPackageInfo(application.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
        for (forbidden in listOf(
            Manifest.permission.INTERNET, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_ADMIN, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )) {
            assertTrue(forbidden, forbidden !in requested)
        }
    }
}
