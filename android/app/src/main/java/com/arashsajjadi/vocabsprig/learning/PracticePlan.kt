package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType

/**
 * Extra practice the learner asks for. It is practice only: it never moves a review date or counts as
 * evidence, so it cannot inflate progress.
 */
sealed interface Practice {
    /** Words the learner keeps missing. */
    data object Difficult : Practice

    /** One skill, on words already learned, weakest first. */
    data class OneSkill(val skill: Skill) : Practice

    /** Putting the words of a sentence in order, on words already learned. */
    data object BuildSentences : Practice

    /** Words the learner picked, studied or not; a word just read about can be practised straight away. */
    data class Words(val senses: Set<String>) : Practice

    /** The practice written for one task of an exam profile. */
    data class ExamTask(val profileId: String, val task: String) : Practice

    /** Exam practice of one kind, from every profile, for a custom goal. */
    data class Tagged(val tag: TaskTag) : Practice
}

object PracticePlan {
    /** Recognise, then recall: two steps for each difficult or chosen word. */
    private val RECALL_TYPES = listOf(ExerciseType.MEANING_IN_CONTEXT, ExerciseType.CLOZE)

    val SKILL_TYPES: Map<Skill, List<ExerciseType>> = mapOf(
        Skill.LISTENING to listOf(ExerciseType.LISTEN_AND_CHOOSE, ExerciseType.LISTEN_AND_COMPLETE),
        Skill.SPELLING to listOf(ExerciseType.DICTATION, ExerciseType.WORD_RECOGNITION),
        Skill.USAGE to listOf(ExerciseType.SENTENCE_BUILDING, ExerciseType.ERROR_CORRECTION, ExerciseType.PARAPHRASE),
        Skill.PRONUNCIATION to listOf(
            ExerciseType.READ_ALOUD, ExerciseType.REPEAT_AFTER_MODEL, ExerciseType.SHADOWING, ExerciseType.SPOKEN_SENTENCE,
        ),
        Skill.COLLOCATION to listOf(ExerciseType.COLLOCATION),
        Skill.WORD_FORMATION to listOf(ExerciseType.WORD_FORMATION),
    )

    private const val RECALL_WORDS = 6
    private const val SKILL_WORDS = 10

    /** Untried words rank between weak and strong ones. */
    private const val UNTRIED = 0.5

    fun wordLimit(practice: Practice): Int =
        if (practice is Practice.OneSkill || practice == Practice.BuildSentences) SKILL_WORDS else RECALL_WORDS

    /** The words the practice may use, the most useful first: chosen words, or else only words already learned. */
    fun words(states: Collection<SenseState>, practice: Practice): List<SenseState> {
        val learned = states.filter { it.instructedAtMs != null }
        return when (practice) {
            Practice.Difficult -> learned.filter { it.isDifficult }.sortedWith(
                compareByDescending<SenseState> { it.lapseCount }
                    .thenByDescending { state -> state.recentResults.count { !it } }
                    .thenBy { it.senseId },
            )
            is Practice.OneSkill -> weakestFirst(learned, practice.skill)
            Practice.BuildSentences -> weakestFirst(learned, Skill.USAGE)
            is Practice.Words -> {
                val known = states.associateBy { it.senseId }
                practice.senses.sorted().map { known[it] ?: SenseState(it) }
            }
            // Exam practice uses its own items, not words.
            is Practice.ExamTask, is Practice.Tagged -> emptyList()
        }
    }

    /**
     * The exercise types to ask for one word, given the types it has; empty when it has none that fit.
     * [index] counts the words already taken, so a skill with two formats alternates between them.
     */
    fun types(practice: Practice, available: Set<ExerciseType>, index: Int): List<ExerciseType> = when (practice) {
        is Practice.OneSkill -> SKILL_TYPES[practice.skill].orEmpty().filter { it in available }
            .let { usable -> if (usable.isEmpty()) emptyList() else listOf(usable[index % usable.size]) }
        Practice.BuildSentences -> listOf(ExerciseType.SENTENCE_BUILDING).filter { it in available }
        else -> RECALL_TYPES.filter { it in available }
    }

    private fun weakestFirst(states: List<SenseState>, skill: Skill): List<SenseState> = states.sortedWith(
        compareBy<SenseState> { state ->
            state.skills[skill]?.takeIf { it.attempts > 0 }?.let { it.successes.toDouble() / it.attempts } ?: UNTRIED
        }.thenBy { it.skills[skill]?.lastAtMs ?: 0 }.thenBy { it.senseId },
    )

    /** All the recognition steps first, then the recall steps, so words do not come back at once. */
    fun order(steps: List<PlannedStep>): List<PlannedStep> = steps.sortedBy { RECALL_TYPES.indexOf(it.type) }
}
