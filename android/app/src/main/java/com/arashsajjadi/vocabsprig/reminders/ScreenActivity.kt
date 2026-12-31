package com.arashsajjadi.vocabsprig.reminders

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings

/**
 * The optional screen-routine estimate. Usage Access is a broad grant, so only screen on and off times are
 * read, and package names are never touched.
 */
class ScreenActivity(private val context: Context) {
    /** The events this needs exist from Android 9. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    @Suppress("DEPRECATION") // unsafeCheckOpNoThrow replaces it only from Android 10.
    fun granted(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        // The default mode defers to the permission, which ordinary apps do not hold.
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    fun screenEvents(fromMs: Long, toMs: Long): List<Routine.Screen> {
        if (!supported) return emptyList()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(fromMs, toMs)
            ?: return emptyList()
        val event = UsageEvents.Event()
        val screens = mutableListOf<Routine.Screen>()
        while (events.getNextEvent(event)) {
            when (event.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> screens += Routine.Screen(event.timeStamp, on = true)
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> screens += Routine.Screen(event.timeStamp, on = false)
            }
        }
        return screens
    }

    /** The system page where the learner grants or withdraws access; some devices only open the full list. */
    fun settingsIntent(): Intent {
        val own = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        return if (own.resolveActivity(context.packageManager) != null) own else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }
}
