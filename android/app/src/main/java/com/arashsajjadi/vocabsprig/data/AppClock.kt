package com.arashsajjadi.vocabsprig.data

import java.time.ZoneId
import java.util.UUID

/** Injected time, so scheduling and reports can be tested with a fixed calendar. */
interface AppClock {
    fun nowMs(): Long
    fun zone(): ZoneId
}

object DeviceClock : AppClock {
    override fun nowMs(): Long = System.currentTimeMillis()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}

fun interface IdSource {
    fun next(): String

    companion object {
        val RANDOM = IdSource { UUID.randomUUID().toString() }
    }
}
