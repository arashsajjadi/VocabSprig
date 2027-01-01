package com.arashsajjadi.vocabsprig.learning.simulation

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.SenseCandidate
import com.arashsajjadi.vocabsprig.learning.Skill
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Who is simulated. Ability is on the content's frequency bands, 1 (common) to 5 (rare). */
internal data class LearnerProfile(
    val name: String,
    /** Most words up to about this band are already known. */
    val ability: Double,
    /** How far productive knowledge trails receptive knowledge, in bands. */
    val productiveGap: Double = 1.0,
    /** Added to [ability] for words of a topic. */
    val topicOffsets: Map<String, Double> = emptyMap(),
    /** Multiplies every memory's half-life; below 1 forgets faster. */
    val retention: Double = 1.0,
    /** Share of words that are unusually hard for this learner. */
    val leeches: Double = 0.05,
    val minutesPerDay: Int = 20,
    val studies: (Int) -> Boolean = { true },
    /** Goal profiles whose words are merged, as when several collections overlap. */
    val goals: List<String> = listOf("general"),
    /** Multiplies how long a newly studied word is first held. */
    val learningRate: Double = 1.0,
    /** Chance of picking the right option without knowing it. */
    val guess: Double = 0.25,
    /** Chance of missing a heard item that is otherwise known. */
    val missesByEar: Double = 0.0,
    /** Sessions are cut off after this many minutes; null when they run to the end. */
    val sessionMinutes: Int? = null,
    /** Chance of using "I already know this" on a card for a word that can be produced. */
    val claims: Double = 0.7,
)

/**
 * What a simulated learner knows and how their memory behaves. This is a model of widely reported effects
 * (forgetting, spacing, retrieval practice, more gain from a harder successful retrieval, little gain from
 * massed repetition), not of any real person, and it deliberately differs in form from the FSRS-6 scheduler
 * the app uses, so the scheduler is not judged by its own assumptions. Times are in days.
 */
internal class SimulatedLearner(
    val profile: LearnerProfile,
    words: List<SenseCandidate>,
    private val seed: Long,
    /** Chance that something remembered is still marked wrong. */
    private val slip: Double = 0.08,
) {
    private class Trace(var receptive: Double, var productive: Double, var seenReceptive: Double, var seenProductive: Double)

    private val word = words.associateBy { it.senseId }
    private val traces = HashMap<String, Trace>()
    private val attempts = HashMap<String, Int>()
    val knownReceptive = HashSet<String>()
    val knownProductive = HashSet<String>()

    init {
        for ((id, candidate) in word) {
            // One draw for both channels, so producing a word implies recognising it.
            val draw = uniform(seed, "prior", id)
            val advantage = profile.ability + (profile.topicOffsets[candidate.topic] ?: 0.0) - difficulty(id)
            val receptive = draw < logistic(SLOPE * advantage)
            val productive = draw < logistic(SLOPE * (advantage - profile.productiveGap))
            if (receptive) knownReceptive += id
            if (productive) knownProductive += id
            if (receptive) traces[id] = Trace(KNOWN, if (productive) KNOWN else 0.0, 0.0, 0.0)
        }
    }

    /** A word's own difficulty: the same for every learner and run. */
    private fun difficulty(id: String): Double {
        val band = word[id]?.band ?: run {
            val draw = uniform(0, "band", id) * BAND_SHARES.sum()
            var total = 0.0
            BAND_SHARES.indexOfFirst { share -> total += share; draw < total } + 1
        }
        return band + DIFFICULTY_SPREAD * normal(0, id)
    }

    fun recall(id: String, channel: Channel, now: Double): Double {
        val trace = traces[id] ?: return 0.0
        val halfLife = if (channel == Channel.PRODUCTIVE) trace.productive else trace.receptive
        val seen = if (channel == Channel.PRODUCTIVE) trace.seenProductive else trace.seenReceptive
        if (halfLife <= 0) return 0.0
        return 2.0.pow(-max(0.0, now - seen) / (halfLife * profile.retention))
    }

    /** Answers one graded item, learning from it; returns whether it was marked correct. */
    fun answer(id: String, type: ExerciseType, now: Double): Boolean {
        val n = (attempts[id] ?: 0) + 1
        attempts[id] = n
        val channel = type.channel ?: Channel.PRODUCTIVE
        val recalled = uniform(seed, "recall", id, n) < recall(id, channel, now)
        val guessed = type.interaction == Interaction.CHOICE && uniform(seed, "guess", id, n) < profile.guess
        val slipped = uniform(seed, "slip", id, n) < slip
        val unheard = type.skill == Skill.LISTENING && uniform(seed, "ear", id, n) < profile.missesByEar
        retrieve(id, channel, recalled, now)
        return (recalled || guessed) && !slipped && !unheard
    }

    /** Whether the card of a word is answered with "I already know this". */
    fun claims(id: String): Boolean = id in knownProductive && uniform(seed, "claim", id) < profile.claims

    /** A study card: the word is now held, briefly at first. */
    fun study(id: String, now: Double) {
        val trace = traces.getOrPut(id) { Trace(0.0, 0.0, now, now) }
        val start = initial(id)
        // Recognising a word already makes producing it easier to learn.
        val head = if (id in knownReceptive) 2.0 else 1.0
        trace.receptive = max(trace.receptive, start)
        trace.productive = max(trace.productive, PRODUCTIVE_SHARE * start * head)
        trace.seenReceptive = now
        trace.seenProductive = now
    }

    /** Meeting a word again in a passage, a matching set or a task of one's own: a light rehearsal. */
    fun meet(id: String, productive: Boolean, now: Double) {
        val trace = traces[id] ?: return
        val channel = if (productive) Channel.PRODUCTIVE else Channel.RECEPTIVE
        val gain = MEETING_GAIN * (1 - recall(id, channel, now))
        if (productive) {
            trace.productive *= 1 + gain
            trace.seenProductive = now
        }
        trace.receptive *= 1 + gain
        trace.seenReceptive = now
    }

    private fun retrieve(id: String, channel: Channel, recalled: Boolean, now: Double) {
        val trace = traces[id]
        if (trace == null) {
            // Checked on a word never met: seeing the answer leaves a faint first memory.
            val start = initial(id)
            traces[id] = Trace(0.25 * start, 0.1 * start, now, now)
            return
        }
        if (recalled) {
            val gain = (MASSED_GAIN + SPACING_GAIN * (1 - recall(id, channel, now))) * if (isLeech(id)) 0.4 else 1.0
            if (channel == Channel.PRODUCTIVE) {
                trace.productive *= 1 + gain
                trace.receptive = max(trace.receptive * (1 + gain), trace.productive)
                trace.seenProductive = now
            } else {
                trace.receptive *= 1 + gain
                trace.productive *= 1 + TRANSFER * gain
            }
            trace.seenReceptive = now
        } else {
            // The answer is shown after a miss: a short study of it.
            val floor = 0.8 * initial(id)
            if (channel == Channel.PRODUCTIVE) {
                trace.productive = max(trace.productive * 0.5, PRODUCTIVE_SHARE * floor)
                trace.seenProductive = now
                trace.receptive = max(trace.receptive, floor)
            } else {
                trace.receptive = max(trace.receptive * 0.5, floor)
            }
            trace.seenReceptive = now
        }
    }

    private fun isLeech(id: String) = uniform(seed, "leech", id) < profile.leeches

    private fun initial(id: String) = INITIAL_HALF_LIFE * profile.learningRate * if (isLeech(id)) 0.5 else 1.0

    private companion object {
        const val SLOPE = 2.0
        const val DIFFICULTY_SPREAD = 0.5
        const val KNOWN = 3650.0
        const val INITIAL_HALF_LIFE = 1.0
        const val PRODUCTIVE_SHARE = 0.6
        const val MASSED_GAIN = 0.15
        const val SPACING_GAIN = 4.0
        const val TRANSFER = 0.25
        const val MEETING_GAIN = 0.5

        /** How common each band is in the content, for words without one. */
        val BAND_SHARES = listOf(23.0, 97.0, 347.0, 491.0, 166.0)

        fun logistic(x: Double) = 1 / (1 + exp(-x))

        /** A deterministic draw, so every strategy meets the same learner and the same luck. */
        fun uniform(seed: Long, vararg parts: Any): Double {
            var z = seed
            for (part in parts) z = (z + part.hashCode()) * -0x61c8864680b583ebL
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return ((z xor (z ushr 31)) ushr 11).toDouble() / (1L shl 53)
        }

        fun normal(seed: Long, id: String): Double =
            sqrt(-2 * ln(1 - uniform(seed, "n1", id))) * cos(2 * PI * uniform(seed, "n2", id))
    }
}
