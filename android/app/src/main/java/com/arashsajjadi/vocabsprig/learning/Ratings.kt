package com.arashsajjadi.vocabsprig.learning

/**
 * The scheduler grade for an answer, or null when the answer is practice only. A correct unaided answer is
 * Good unless the learner says it was Hard or Easy; a miss or "I don't know" is Again.
 */
fun ratingFor(
    result: AnswerResult,
    countsAsEvidence: Boolean,
    learnerChoice: Rating? = null,
    hintedFailure: Boolean = false,
): Rating? = when {
    hintedFailure -> Rating.Again
    !countsAsEvidence || !result.isScored -> null
    result == AnswerResult.CORRECT -> learnerChoice?.takeIf { it != Rating.Again } ?: Rating.Good
    else -> Rating.Again
}
