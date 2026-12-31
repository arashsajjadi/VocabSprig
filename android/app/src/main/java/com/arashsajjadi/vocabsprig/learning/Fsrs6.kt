package com.arashsajjadi.vocabsprig.learning

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/*
 * FSRS-6 memory model.
 *
 * Minimal Kotlin port of the formulas in py-fsrs 6.3.5 (https://github.com/open-spaced-repetition/py-fsrs),
 * Copyright (c) 2025 Open Spaced Repetition, MIT License. See THIRD_PARTY_NOTICES.md.
 * Parity with py-fsrs and fsrs-rs is checked by Fsrs6Test against generated reference vectors.
 *
 * VocabSprig settings: default weights, no learning or relearning steps (same-session retries are practice
 * and never reach the scheduler), and no interval fuzz so two devices compute identical dates.
 */

enum class Rating(val value: Int) {
    Again(1),
    Hard(2),
    Good(3),
    Easy(4),
}

/** Memory state of one recall channel of one sense. */
data class MemoryState(val stability: Double, val difficulty: Double)

class Fsrs6(val weights: DoubleArray = DEFAULT_WEIGHTS.copyOf()) {
    init {
        require(weights.size == DEFAULT_WEIGHTS.size) { "FSRS-6 needs ${DEFAULT_WEIGHTS.size} weights" }
        require(weights.all { it.isFinite() && it >= 0.0 }) { "Weights must be finite and non-negative" }
    }

    private val decay = -weights[20]
    private val factor = 0.9.pow(1.0 / decay) - 1.0

    /** Probability of recall [elapsedDays] whole days after the last review. */
    fun retrievability(stability: Double, elapsedDays: Int): Double =
        (1.0 + factor * max(0, elapsedDays) / stability).pow(decay)

    /**
     * State after a graded review. [previous] is null for the first review. [elapsedDays] is the number of
     * whole days since the previous review; negative values are treated as zero.
     */
    fun next(previous: MemoryState?, rating: Rating, elapsedDays: Int): MemoryState {
        if (previous == null) {
            return MemoryState(
                stability = max(weights[rating.value - 1], STABILITY_MIN),
                difficulty = clampDifficulty(initialDifficulty(rating)),
            )
        }
        val (stability, difficulty) = previous
        val newStability = when {
            elapsedDays < 1 -> shortTermStability(stability, rating)
            rating == Rating.Again ->
                forgetStability(difficulty, stability, retrievability(stability, elapsedDays))
            else -> recallStability(difficulty, stability, retrievability(stability, elapsedDays), rating)
        }
        return MemoryState(max(newStability, STABILITY_MIN), nextDifficulty(difficulty, rating))
    }

    /** Whole days until retrievability falls to [desiredRetention], at least one. */
    fun intervalDays(stability: Double, desiredRetention: Double, maximumDays: Int = MAXIMUM_INTERVAL): Int {
        require(desiredRetention > 0.0 && desiredRetention < 1.0) { "Retention must be between 0 and 1" }
        val raw = stability / factor * (desiredRetention.pow(1.0 / decay) - 1.0)
        // round() is ties-to-even, matching Python in the reference implementation.
        return min(max(round(raw), 1.0), maximumDays.toDouble()).toInt()
    }

    private fun initialDifficulty(rating: Rating): Double =
        weights[4] - Math.E.pow(weights[5] * (rating.value - 1)) + 1.0

    private fun clampDifficulty(difficulty: Double): Double = difficulty.coerceIn(1.0, 10.0)

    private fun shortTermStability(stability: Double, rating: Rating): Double {
        var increase = Math.E.pow(weights[17] * (rating.value - 3 + weights[18])) * stability.pow(-weights[19])
        if (rating != Rating.Again) increase = max(increase, 1.0)
        return stability * increase
    }

    private fun nextDifficulty(difficulty: Double, rating: Rating): Double {
        val delta = -(weights[6] * (rating.value - 3))
        val damped = difficulty + (10.0 - difficulty) * delta / 9.0
        val reverted = weights[7] * initialDifficulty(Rating.Easy) + (1.0 - weights[7]) * damped
        return clampDifficulty(reverted)
    }

    private fun forgetStability(difficulty: Double, stability: Double, retrievability: Double): Double {
        val longTerm = weights[11] *
            difficulty.pow(-weights[12]) *
            ((stability + 1.0).pow(weights[13]) - 1.0) *
            Math.E.pow((1.0 - retrievability) * weights[14])
        val shortTerm = stability / Math.E.pow(weights[17] * weights[18])
        return min(longTerm, shortTerm)
    }

    private fun recallStability(
        difficulty: Double,
        stability: Double,
        retrievability: Double,
        rating: Rating,
    ): Double {
        val hardPenalty = if (rating == Rating.Hard) weights[15] else 1.0
        val easyBonus = if (rating == Rating.Easy) weights[16] else 1.0
        return stability * (
            1.0 + Math.E.pow(weights[8]) *
                (11.0 - difficulty) *
                stability.pow(-weights[9]) *
                (Math.E.pow((1.0 - retrievability) * weights[10]) - 1.0) *
                hardPenalty *
                easyBonus
            )
    }

    companion object {
        const val STABILITY_MIN = 0.001
        const val MAXIMUM_INTERVAL = 36_500

        val DEFAULT_WEIGHTS = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
    }
}
