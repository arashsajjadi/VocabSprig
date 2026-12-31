package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.session.ItemState
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff

/** What the tutor is told about an answered question: what was shown, what was expected and what was said. */
internal fun tutorContext(
    senseId: String,
    exercise: Exercise,
    state: ItemState,
    expected: String?,
    question: String?,
): TutorHandoff {
    val payload = exercise.payload
    val shown = listOfNotNull(payload.prompt, payload.text, payload.term, payload.definition)
        .filter { it.isNotBlank() }
        .distinct()
    val options = payload.options.takeIf { it.isNotEmpty() }?.let { "Options: ${it.joinToString("; ")}." }
    val answer = expected ?: payload.correct?.let(payload.options::getOrNull) ?: payload.accepted.firstOrNull()
    val given = state.choice?.let(payload.options::getOrNull)
        ?: state.typed?.takeIf { it.isNotBlank() }
        ?: state.arranged.takeIf { it.isNotEmpty() }?.mapNotNull(payload.parts::getOrNull)?.joinToString(" ")
    return TutorHandoff(
        senseId = senseId,
        exercise = (shown + listOfNotNull(options, answer?.let { "Expected answer: $it" })).joinToString(" "),
        attempt = given,
        question = question,
    )
}
