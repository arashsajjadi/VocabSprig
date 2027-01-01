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

/** Where the probe stands: its band, run of successes and the bands last asked. */
@Serializable
data class Tier(val band: Int = TierProbe.START_BAND, val streak: Int = 0, val recent: List<Int> = emptyList())

/** What one screening question showed. Only the first three are evidence. */
enum class ProbeOutcome { CORRECT, WRONG, DONT_KNOW, GUESSED, SKIPPED, ASSISTED }

/**
 * The starting-point check (docs/assessment.md). It asks only for recognition, one definition and four words,
 * starting in the middle frequency band, moving up after two correct answers in a row and down after a miss.
 * "I don't know" is a miss. A skip, a right answer marked as a guess and an aided answer are missing data:
 * they are counted and reported, and change nothing else. The bands are uncalibrated, so the result is a
 * place to start lessons, never a score or a proficiency level.
 */
@Serializable
data class TierProbe(
    val receptive: Tier = Tier(),
    /** Questions shown and closed, however they were closed. */
    val answered: Int = 0,
    /** Band of each scored answer and whether it was correct. */
    val history: List<Pair<Int, Boolean>> = emptyList(),
    /** Of the scored answers, how many were "I don't know". */
    val unknown: Int = 0,
    /** Right answers the learner marked as guesses. */
    val guessed: Int = 0,
    val skipped: Int = 0,
    val assisted: Int = 0,
    /** Bands of the questions that counted neither way: skipped, marked as a guess or aided. */
    val unscored: List<Int> = emptyList(),
    /** Topics of the scored answers. */
    val domains: Set<String> = emptySet(),
    /** No unmet word was left to ask, so the check is shorter than usual. */
    val exhausted: Boolean = false,
    /** Which rules produced this record; 1 for checks saved before the rules were versioned. */
    val scoringVersion: Int = 1,
) {
    /** Answers that count as evidence. */
    val scored: Int get() = history.size
    val correct: Int get() = history.count { it.second }

    val finished: Boolean get() = answered >= MAX_PROMPTS || (answered >= MIN_PROMPTS && domains.size >= Rasch.MIN_DOMAINS && settled)

    /** The level is settled when its last three bands are the same or neighbours. */
    private val settled: Boolean
        get() = receptive.recent.size == RECENT && receptive.recent.max() - receptive.recent.min() <= 1

    /** Adds one closed question about a word of [band] and [domain]. */
    fun record(outcome: ProbeOutcome, band: Int, domain: String): TierProbe {
        val next = copy(answered = answered + 1)
        val uncounted = next.copy(unscored = unscored + band)
        return when (outcome) {
            ProbeOutcome.SKIPPED -> uncounted.copy(skipped = skipped + 1)
            ProbeOutcome.GUESSED -> uncounted.copy(guessed = guessed + 1)
            ProbeOutcome.ASSISTED -> uncounted.copy(assisted = assisted + 1)
            ProbeOutcome.CORRECT -> next.scored(true, band, domain)
            ProbeOutcome.WRONG -> next.scored(false, band, domain)
            ProbeOutcome.DONT_KNOW -> next.scored(false, band, domain).copy(unknown = unknown + 1)
        }
    }

    private fun scored(right: Boolean, band: Int, domain: String): TierProbe {
        val tier = receptive
        val streak = if (right) tier.streak + 1 else 0
        val moved = when {
            !right -> (tier.band - 1).coerceAtLeast(MIN_BAND)
            streak >= 2 -> (tier.band + 1).coerceAtMost(MAX_BAND)
            else -> tier.band
        }
        return copy(
            receptive = Tier(moved, if (moved != tier.band) 0 else streak, (tier.recent + tier.band).takeLast(RECENT)),
            history = history + (band to right),
            domains = domains + domain,
        )
    }

    /**
     * The band to start lessons at: the highest with at least two answers, and half of them, correct, else the
     * easiest band screened. A band is judged only when at least half of its questions counted, since answering
     * only the words one knows says nothing about the rest. Null with fewer than [MIN_SCORED] scored answers or
     * no band to judge, which is too little to change anything: all skips, an early stop or one lucky pick
     * leave the earlier setting alone.
     */
    fun suggestedBand(): Int? {
        if (history.size < MIN_SCORED) return null
        val uncounted = unscored.groupingBy { it }.eachCount()
        val judged = history.groupBy({ it.first }, { it.second })
            .filter { (band, results) -> results.size >= (uncounted[band] ?: 0) }
        if (judged.isEmpty()) return null
        val passed = judged.filterValues { results -> results.count { it }.let { it >= 2 && it * 2 >= results.size } }
        return passed.keys.maxOrNull() ?: MIN_BAND
    }

    companion object {
        const val SCORING_VERSION = 2
        /** The most frequent band has no screening questions; see the dataset builder. */
        const val MIN_BAND = 2
        const val MAX_BAND = 5
        const val START_BAND = 3
        const val MIN_PROMPTS = 12
        const val MAX_PROMPTS = 24
        const val MIN_SCORED = 6
        /** The check also stops after this much answering time. */
        const val MAX_ACTIVE_MS = 10 * 60 * 1000L
        private const val RECENT = 3
    }
}
