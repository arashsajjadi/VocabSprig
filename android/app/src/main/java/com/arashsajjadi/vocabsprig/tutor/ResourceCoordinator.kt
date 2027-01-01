package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Why tutor work could not run or finish, other than a failure of the model. */
sealed class TutorInterrupted(message: String) : IllegalStateException(message)

class TutorBusy : TutorInterrupted("Another check is still running. Wait for it or stop it.")

/** The phone is too hot or short of memory to start a check now. */
class TutorDeferred(reason: String) : TutorInterrupted(reason)

/** The app stopped the work, for example because it left the screen. */
class TutorStopped : TutorInterrupted("Checking stopped.")

/**
 * Owns the one heavy model in memory. One job runs at a time, at most one more may wait, and an idle
 * model is released after a few minutes, when the learner leaves sentence practice or the app, or when memory
 * runs short. The wait keeps a model loaded between consecutive checks while the learner reads and types.
 */
class ResourceCoordinator(
    private val scope: CoroutineScope,
    private val idleMillis: Long = IDLE_MILLIS,
    /** Where a model is closed; native teardown can take a moment. */
    private val closing: CoroutineDispatcher = Dispatchers.IO,
) {
    private class Held(val key: Any, val resource: AutoCloseable)

    private val mutex = Mutex()
    @Volatile private var held: Held? = null
    private var idle: Job? = null
    private val jobs = ConcurrentHashMap.newKeySet<Job>()
    private val queued = AtomicInteger()

    /** Whether a model is in memory now. */
    val isLoaded: Boolean get() = held != null

    /** Which model that is, for the debug diagnostics. */
    val loadedKey: Any? get() = held?.key

    /**
     * Runs [work] with the resource for [key], loading it first if a different one (or none) is held, or
     * always when [fresh] is set.
     */
    suspend fun <R : AutoCloseable, T> withResource(
        key: Any,
        load: suspend () -> R,
        fresh: Boolean = false,
        work: suspend (R) -> T,
    ): T {
        if (queued.incrementAndGet() > MAX_QUEUED) {
            queued.decrementAndGet()
            throw TutorBusy()
        }
        try {
            return coroutineScope {
                val job = coroutineContext.job
                jobs.add(job)
                try {
                    mutex.withLock {
                        idle?.cancel()
                        try {
                            val resource = obtain(key, fresh, load)
                            ensureActive()
                            work(resource)
                        } finally {
                            scheduleRelease()
                        }
                    }
                } finally {
                    jobs.remove(job)
                }
            }
        } catch (stopped: CancellationException) {
            // Either the caller was cancelled, which passes through, or release() stopped this work.
            currentCoroutineContext().ensureActive()
            throw TutorStopped()
        } finally {
            queued.decrementAndGet()
        }
    }

    /** Stops running and waiting work and frees the model. */
    fun release() {
        jobs.forEach { it.cancel() }
        closeWhenFree()
    }

    /** Frees the model once the current work, if any, has finished. */
    fun closeWhenFree() {
        scope.launch { close() }
    }

    /** Like [closeWhenFree], and returns once the model is gone. */
    suspend fun close() = mutex.withLock { closeHeld() }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <R : AutoCloseable> obtain(key: Any, fresh: Boolean, load: suspend () -> R): R {
        held?.takeIf { !fresh && it.key == key }?.let { return it.resource as R }
        closeHeld()
        // Native loading cannot be interrupted, so it completes and is owned before any cancellation applies.
        return withContext(NonCancellable) { load().also { held = Held(key, it) } }
    }

    private fun scheduleRelease() {
        idle?.cancel()
        idle = scope.launch {
            delay(idleMillis)
            mutex.withLock { closeHeld() }
        }
    }

    private suspend fun closeHeld() {
        val current = held ?: return
        held = null
        withContext(NonCancellable + closing) { runCatching { current.resource.close() } }
    }

    private companion object {
        const val IDLE_MILLIS = 180_000L
        const val MAX_QUEUED = 2
    }
}
