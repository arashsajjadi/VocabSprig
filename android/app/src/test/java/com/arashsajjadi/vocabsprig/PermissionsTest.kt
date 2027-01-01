package com.arashsajjadi.vocabsprig

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * On current Android the installed app asks for exactly these permissions, so adding one is a decision, not a
 * side effect. (The older Bluetooth permission is declared only up to Android 11.)
 */
@RunWith(RobolectricTestRunner::class)
class PermissionsTest {
    @Test
    fun theAppAsksForNothingElse() {
        val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
        val requested = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty()
            // Added by AndroidX for its own unexported receivers.
            .filterNot { it.endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }
            .toSortedSet()
        assertEquals(
            listOf(
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.BLUETOOTH_CONNECT",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
                "android.permission.INTERNET",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.RECORD_AUDIO",
                "android.permission.WAKE_LOCK",
            ),
            requested.toList(),
        )
    }
}
