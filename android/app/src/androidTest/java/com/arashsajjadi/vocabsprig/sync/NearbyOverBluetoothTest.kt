package com.arashsajjadi.vocabsprig.sync

import android.Manifest
import android.os.Build
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.sync.nearby.Role
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A two-way exchange between two devices over Android's Bluetooth: two emulators (netsim) or two phones, already
 * paired in Settings. Run on each at the same time with `-e nearbyRole listener` and `-e nearbyRole initiator`;
 * without that argument the test is skipped. Each side studies a different word first and must end with both.
 * The two-number codes are logged so they can be compared between the devices.
 */
@RunWith(AndroidJUnit4::class)
class NearbyOverBluetoothTest {
    @Test
    fun exchange() = runBlocking {
        val role = InstrumentationRegistry.getArguments().getString("nearbyRole")
        assumeTrue("nearbyRole not given", role == "listener" || role == "initiator")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName, Manifest.permission.BLUETOOTH_CONNECT,
            )
        }
        val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
        val listening = role == "listener"
        val words = graph.content.collectionSenseIds("starter-flood").take(2)
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("goal-$role", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
        val own = words[if (listening) 0 else 1]
        graph.store.introduce(own, 1)
        graph.store.recordAnswer(
            AnswerInput(
                senseId = own, senseRevision = 1, questionId = "q-$role", questionRevision = 1, exercise = "E03",
                channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.LEARNING, result = AnswerResult.CORRECT,
                hintUsed = false, attemptIndex = 1, independent = true, activeMs = 3_000, stemId = "stem-$role",
                responseMode = "typed", attemptToken = "token-$role-${graph.clock.nowMs()}",
            ),
        )

        val result = withTimeout(3 * 60_000) {
            val connection = if (listening) {
                Log.i(TAG, "listening")
                graph.sync.bluetooth.listen()
            } else {
                val peer = graph.sync.bluetooth.pairedDevices().single()
                delay(START_DELAY_MS) // The other side must be listening first.
                Log.i(TAG, "connecting to ${peer.name}")
                graph.sync.bluetooth.connect(peer.address)
            }
            graph.sync.nearby.run(
                connection, if (listening) Role.LISTENER else Role.INITIATOR, includeConversations = false,
                confirm = { request ->
                    Log.i(TAG, "digits this=${request.thisDigits} peer=${request.peerDigits} combine=${request.combinesHistories}")
                    true
                },
                onStep = { Log.i(TAG, "step $it") },
            )
        }

        Log.i(TAG, "done sent=${result.sent} delivered=${result.delivered} received=${result.received}")
        assertTrue(result.delivered)
        val studied = graph.store.allSenseStates().keys
        assertTrue("$studied", studied.containsAll(words))
    }

    private companion object {
        const val TAG = "NearbyExchange"
        const val START_DELAY_MS = 8_000L
    }
}
