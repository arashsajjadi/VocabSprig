package com.arashsajjadi.vocabsprig.session

import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityTimerTest {
    private var now = 0L
    private val recorded = mutableListOf<Pair<Long, Long>>()
    private val timer = ActivityTimer({ now }) { from, to -> recorded += from to to }

    private fun touchAt(vararg times: Long) = times.forEach {
        now = it
        timer.touch()
    }

    private fun pauseAt(time: Long) {
        now = time
        timer.pause()
    }

    @Test
    fun steadyWorkIsOneStretch() {
        touchAt(0, 40_000, 80_000, 120_000)
        pauseAt(130_000)
        assertEquals(listOf(0L to 130_000L), recorded)
    }

    @Test
    fun aLongPauseIsLeftOut() {
        touchAt(0, 300_000)
        pauseAt(310_000)
        assertEquals(listOf(0L to 10_000L, 300_000L to 310_000L), recorded)
    }

    @Test
    fun walkingAwayCountsNoMoreThanTheIdleLimit() {
        touchAt(0)
        pauseAt(600_000)
        pauseAt(700_000)
        assertEquals(listOf(0L to ActivityTimer.IDLE_MS), recorded)
    }
}
