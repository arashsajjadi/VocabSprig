package com.arashsajjadi.vocabsprig.session

/**
 * Active study time on one screen. Anything the learner does keeps the current stretch going; after a long
 * pause the stretch ends shortly after the last sign of life, so time away is not counted.
 */
class ActivityTimer(private val now: () -> Long, private val record: (Long, Long) -> Unit) {
    private var start: Long? = null
    private var last = 0L

    fun touch() {
        val time = now()
        val open = start
        if (open != null && time - last > IDLE_MS) {
            close(open, last + IDLE_GRACE_MS)
            start = null
        }
        if (start == null) start = time
        last = time
    }

    /** The learner left the screen. */
    fun pause() {
        val open = start ?: return
        close(open, minOf(now(), last + IDLE_MS))
        start = null
    }

    private fun close(from: Long, to: Long) {
        if (to - from >= MIN_MS) record(from, to)
    }

    companion object {
        const val IDLE_MS = 90_000L
        const val IDLE_GRACE_MS = 10_000L
        private const val MIN_MS = 1_000L
    }
}
