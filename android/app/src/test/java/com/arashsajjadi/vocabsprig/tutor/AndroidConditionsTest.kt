package com.arashsajjadi.vocabsprig.tutor

import android.app.ActivityManager
import android.app.Application
import android.os.BatteryManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A12: when the real phone is saving power, hot, short of memory or nearly flat, work waits. */
@RunWith(RobolectricTestRunner::class)
class AndroidConditionsTest {
    private companion object {
        const val GIGABYTE = 1L shl 30
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val conditions = AndroidConditions(app)
    private val power = app.getSystemService(PowerManager::class.java)
    private val activity = app.getSystemService(ActivityManager::class.java)
    private val battery = app.getSystemService(BatteryManager::class.java)

    private fun charge(percent: Int, charging: Boolean) {
        shadowOf(battery).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, percent)
        shadowOf(battery).setIsCharging(charging)
    }

    private fun lowMemory(low: Boolean) =
        shadowOf(activity).setMemoryInfo(ActivityManager.MemoryInfo().apply { lowMemory = low })

    private fun startsWith(text: String, reason: String?) = assertTrue("$reason", reason?.startsWith(text) == true)

    @Test
    fun heatPowerSavingMemoryAndBatteryDeferWork() {
        charge(80, charging = false)
        assertNull(conditions.deferReason())
        assertNull(conditions.checkDeferReason(loadingBytes = GIGABYTE))

        // A model needs room for half its weights above the system's low-memory threshold.
        shadowOf(activity).setMemoryInfo(ActivityManager.MemoryInfo().apply { availMem = GIGABYTE; threshold = GIGABYTE / 2 })
        startsWith("Not enough memory", conditions.checkDeferReason(loadingBytes = 2 * GIGABYTE))
        assertNull(conditions.checkDeferReason(loadingBytes = GIGABYTE / 2))
        assertNull("a model already loaded keeps working", conditions.checkDeferReason(loadingBytes = null))
        lowMemory(false)

        shadowOf(power).setIsPowerSaveMode(true)
        startsWith("Battery saver", conditions.deferReason())
        shadowOf(power).setIsPowerSaveMode(false)

        lowMemory(true)
        startsWith("Not enough memory", conditions.deferReason())
        startsWith("Not enough memory", conditions.checkDeferReason(loadingBytes = 1))
        lowMemory(false)

        charge(5, charging = false)
        startsWith("The battery is low", conditions.deferReason())
        charge(5, charging = true)
        assertNull(conditions.deferReason())

        shadowOf(power).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_SEVERE)
        startsWith("The phone is warm", conditions.deferReason())
        startsWith("The phone is too warm", conditions.checkDeferReason(loadingBytes = null))
    }
}
