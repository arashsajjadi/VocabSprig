package com.arashsajjadi.vocabsprig.session

import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.learning.QuestionKey
import com.arashsajjadi.vocabsprig.learning.SenseReducer

/** Exercises that can stand in for a reserved week-later recall when they use an unseen sentence. */
internal val DELAYED_SUBSTITUTES = setOf(ExerciseType.CLOZE, ExerciseType.DEFINITION_RECALL)

/**
 * Words owed a week-later check for which every unseen typed question is used up. A used question is never
 * counted again as fresh, so their evidence stays pending, and the learner is told so.
 */
suspend fun pendingDelayedChecks(store: LearnerStore, content: ContentRepository, nowMs: Long): Set<String> {
    val disputed = store.invalidations()
    return store.allSenseStates().values.filter { state ->
        val instructed = state.instructedAtMs ?: return@filter false
        !state.delayedFreshSuccess && nowMs - instructed >= SenseReducer.DELAY_MS &&
            content.exercisesFor(state.senseId).none {
                it.family !in state.seenStems && QuestionKey(it.id, it.revision) !in disputed &&
                    (it.type == ExerciseType.DELAYED_RECALL ||
                        it.type in DELAYED_SUBSTITUTES && it.partition != "assessment")
            }
    }.mapTo(mutableSetOf()) { it.senseId }
}
