package com.arashsajjadi.vocabsprig.learning

import java.util.Locale

/** Scheduler parameter sets are versioned so replay uses exactly what graded the answer. */
object SchedulerConfig {
    const val BASE = "rules.fsrs6.1"
    const val DEFAULT_RETENTION = 0.9
    val RETENTION_RANGE = 0.80..0.97

    fun idFor(retention: Double): String {
        val clamped = retention.coerceIn(RETENTION_RANGE.start, RETENTION_RANGE.endInclusive)
        val text = String.format(Locale.ROOT, "%.2f", clamped)
        return if (text == "0.90") BASE else "$BASE/r$text"
    }

    fun retentionOf(id: String): Double? = when {
        id == BASE -> DEFAULT_RETENTION
        id.startsWith("$BASE/r") -> id.substringAfter("/r").toDoubleOrNull()?.takeIf { it in RETENTION_RANGE }
        else -> null
    }
}
