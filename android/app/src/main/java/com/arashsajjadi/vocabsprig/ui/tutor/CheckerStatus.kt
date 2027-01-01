package com.arashsajjadi.vocabsprig.ui.tutor

import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.Tier
import com.arashsajjadi.vocabsprig.tutor.TutorStatus

/** One short line saying where the AI sentence checker stands, for Settings and sentence practice. */
fun checkerSummary(status: TutorStatus): String = when (status) {
    is TutorStatus.Ready -> named(status.model.spec, "Ready")
    is TutorStatus.Untested -> named(status.model, "Needs a test")
    is TutorStatus.TooLittleMemory -> "Choose a smaller option"
    TutorStatus.Stopped -> "Off until tested again"
    TutorStatus.NoModel -> "Choose a model"
    TutorStatus.Unsupported, TutorStatus.NoneFits -> "Not available on this phone"
}

private fun named(spec: ModelSpec, state: String): String = listOfNotNull(Tier.of(spec)?.label, state).joinToString(" · ")
