package com.arashsajjadi.vocabsprig.learning

import kotlinx.serialization.Serializable
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Quick-start placement (section 07). Calibrated item banks use a one-parameter Rasch estimate; the
 * current bank is uncalibrated, so placement walks ordered, source-supported frequency bands instead and
 * reports an estimate for learning, never a test score.
 */
object Rasch {
    private const val MIN = -6.0
    private const val STEP = 0.05
    private const val POINTS = 241

    data class Estimate(val mean: Double, val sd: Double)

    fun probability(theta: Double, difficulty: Double): Double = 1.0 / (1.0 + exp(-(theta - difficulty)))

    fun information(theta: Double, difficulty: Double): Double =
        probability(theta, difficulty).let { it * (1 - it) }

    /** Expected a posteriori ability on a fixed grid with a standard normal prior. */
    fun estimate(responses: List<Pair<Double, Boolean>>): Estimate {
        val logs = DoubleArray(POINTS) { index ->
            val theta = MIN + index * STEP
            var value = -0.5 * theta * theta
            for ((difficulty, correct) in responses) {
                val p = probability(theta, difficulty).coerceIn(1e-12, 1 - 1e-12)
                value += ln(if (correct) p else 1 - p)
            }
            value
        }
        val peak = logs.max()
        var total = 0.0
        var mean = 0.0
        var square = 0.0
        logs.forEachIndexed { index, log ->
            val theta = MIN + index * STEP
            val weight = exp(log - peak)
            total += weight
            mean += weight * theta
            square += weight * theta * theta
        }
        mean /= total
        return Estimate(mean, sqrt((square / total - mean * mean).coerceAtLeast(0.0)))
    }

    /**
     * A highly informative unused item, preferring domains below their quota. Picking among the best few
     * (exposure control) keeps the same items from being asked of everyone; a fixed seed replays.
     */
    fun <T> next(
        theta: Double,
        items: List<T>,
        difficulty: (T) -> Double,
        domain: (T) -> String,
        asked: Map<String, Int>,
        quota: Int,
        random: Random,
        candidates: Int = 3,
    ): T? {
        val needed = items.filter { (asked[domain(it)] ?: 0) < quota }
        val best = needed.ifEmpty { items }.sortedByDescending { information(theta, difficulty(it)) }.take(candidates)
        return if (best.isEmpty()) null else best[random.nextInt(best.size)]
    }

    fun finished(estimate: Estimate, answered: Int, domainsCovered: Int, minItems: Int, maxItems: Int): Boolean =
        answered >= maxItems || (answered >= minItems && domainsCovered >= MIN_DOMAINS && estimate.sd <= TARGET_SD)

    const val TARGET_SD = 0.45
    const val MIN_DOMAINS = 6
}

/**
 * The uncalibrated probe: start in the middle band, move up after two consecutive independent successes
 * and down after a clear failure. Assisted or skipped answers count as missing data.
 */
@Serializable
data class TierProbe(
    val band: Int = START_BAND,
    val streak: Int = 0,
    val answered: Int = 0,
    val receptiveCorrect: Int = 0,
    val receptiveTotal: Int = 0,
    val productiveCorrect: Int = 0,
    val productiveTotal: Int = 0,
    val domains: Set<String> = emptySet(),
    /** Wrong answers per topic, used to suggest where to start. */
    val missed: Map<String, Int> = emptyMap(),
    /** Band of each scored answer and whether it was correct, for the estimate. */
    val history: List<Pair<Int, Boolean>> = emptyList(),
) {
    val finished: Boolean get() = answered >= MAX_PROMPTS || (answered >= MIN_PROMPTS && domains.size >= Rasch.MIN_DOMAINS && settled)

    /** The level is settled when the last answers move between two neighbouring bands. */
    private val settled: Boolean
        get() = history.takeLast(6).let { last -> last.size == 6 && last.maxOf { it.first } - last.minOf { it.first } <= 1 }

    fun record(channel: Channel, result: AnswerResult, domain: String, assisted: Boolean = false): TierProbe {
        val counted = answered + 1
        if (assisted || !result.isScored) return copy(answered = counted)
        val correct = result == AnswerResult.CORRECT
        val nextStreak = if (correct) streak + 1 else 0
        val nextBand = when {
            !correct -> (band - 1).coerceAtLeast(MIN_BAND)
            nextStreak >= 2 -> (band + 1).coerceAtMost(MAX_BAND)
            else -> band
        }
        return copy(
            band = nextBand,
            streak = if (nextBand != band) 0 else nextStreak,
            answered = counted,
            receptiveCorrect = receptiveCorrect + if (channel == Channel.RECEPTIVE && correct) 1 else 0,
            receptiveTotal = receptiveTotal + if (channel == Channel.RECEPTIVE) 1 else 0,
            productiveCorrect = productiveCorrect + if (channel == Channel.PRODUCTIVE && correct) 1 else 0,
            productiveTotal = productiveTotal + if (channel == Channel.PRODUCTIVE) 1 else 0,
            domains = domains + domain,
            missed = if (correct || domain.isEmpty()) missed else missed + (domain to (missed[domain] ?: 0) + 1),
            history = history + (band to correct),
        )
    }

    /**
     * Highest band with at least half of its answers, and no fewer than two, correct, so one lucky choice
     * does not set the level. Failing that, the lowest band answered correctly; the start band without answers.
     */
    fun estimatedBand(): Int {
        val byBand = history.groupBy({ it.first }, { it.second })
        val passed = byBand.filter { (_, results) -> results.count { it }.let { it >= 2 && it * 2 >= results.size } }.keys
        return passed.maxOrNull()
            ?: history.filter { it.second }.minOfOrNull { it.first }
            ?: if (history.isEmpty()) START_BAND else MIN_BAND
    }

    companion object {
        const val MIN_BAND = 1
        const val MAX_BAND = 5
        const val START_BAND = 3
        const val MIN_PROMPTS = 12
        const val MAX_PROMPTS = 30
    }
}
