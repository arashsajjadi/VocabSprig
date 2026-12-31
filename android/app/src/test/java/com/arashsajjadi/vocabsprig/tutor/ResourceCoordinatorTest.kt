package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class Resource(val name: String) : AutoCloseable {
    var closed = false
    override fun close() {
        closed = true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ResourceCoordinatorTest {
    private fun TestScope.coordinator() =
        ResourceCoordinator(backgroundScope, idleMillis = 30_000, closing = StandardTestDispatcher(testScheduler))

    private val loaded = mutableListOf<Resource>()
    private fun load(name: String) = suspend { Resource(name).also(loaded::add) }

    @Test
    fun theSameSetupIsReusedAndAnotherReplacesIt() = runTest {
        val coordinator = coordinator()
        coordinator.withResource("a", load("a")) { }
        coordinator.withResource("a", load("a")) { }
        coordinator.withResource("b", load("b")) { assertTrue(loaded[0].closed) }
        coordinator.withResource("b", load("b"), fresh = true) { }
        assertEquals(listOf("a", "b", "b"), loaded.map { it.name })
        assertTrue(loaded[1].closed)
        assertFalse(loaded[2].closed)
    }

    @Test
    fun anIdleModelIsFreedAfterThirtySeconds() = runTest {
        val coordinator = coordinator()
        coordinator.withResource("a", load("a")) { }
        advanceTimeBy(29_000)
        runCurrent()
        assertTrue(coordinator.isLoaded)
        advanceTimeBy(2_000)
        runCurrent()
        assertFalse(coordinator.isLoaded)
        assertTrue(loaded.single().closed)
    }

    @Test
    fun releaseStopsTheRunningWorkAndTheWaitingOne() = runTest {
        val coordinator = coordinator()
        val started = CompletableDeferred<Unit>()
        val running = async { runCatching { coordinator.withResource("a", load("a")) { started.complete(Unit); awaitCancellation() } } }
        val waiting = async { runCatching { coordinator.withResource<Resource, Unit>("a", load("a")) { error("never runs") } } }
        started.await()
        runCurrent()
        coordinator.release()
        runCurrent() // The coordinator closes models on its own background scope.
        assertTrue(running.await().exceptionOrNull() is TutorStopped)
        assertTrue(waiting.await().exceptionOrNull() is TutorStopped)
        assertFalse(coordinator.isLoaded)
        assertTrue(loaded.single().closed)
    }

    @Test
    fun aThirdRequestIsRefusedWhileOneRunsAndOneWaits() = runTest {
        val coordinator = coordinator()
        val gate = CompletableDeferred<Unit>()
        val first = async { coordinator.withResource("a", load("a")) { gate.await() } }
        val second = async { coordinator.withResource("a", load("a")) { } }
        runCurrent()
        val third = runCatching { coordinator.withResource("a", load("a")) { } }
        assertTrue(third.exceptionOrNull() is TutorBusy)
        gate.complete(Unit)
        first.await()
        second.await()
    }

    @Test
    fun aModelThatFinishesLoadingAfterCancellationIsStillOwnedAndClosed() = runTest {
        val coordinator = coordinator()
        val loading = CompletableDeferred<Unit>()
        val job = launch {
            coordinator.withResource("a", load = { loading.await(); load("a")() }) { error("cancelled before use") }
        }
        runCurrent()
        job.cancel()
        loading.complete(Unit)
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        coordinator.closeWhenFree()
        runCurrent()
        assertTrue(loaded.single().closed)
    }
}
