package com.arashsajjadi.vocabsprig.ui.tutor

import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.TransferState
import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.Tier
import com.arashsajjadi.vocabsprig.tutor.TutorStatus

/**
 * One short line saying where the AI sentence checker stands, for Settings and sentence practice. A [download]
 * under way says more than anything but a checker that is ready.
 */
fun checkerSummary(status: TutorStatus, download: String? = null): String = when {
    status is TutorStatus.Ready -> named(status.model.spec, "Ready")
    download != null -> download
    else -> standing(status)
}

/** "Light · Downloading" and the like while a model is on its way or has stopped, else null. */
fun modelDownload(specs: List<ModelSpec>, transfers: Map<String, TransferState>): String? =
    specs.firstNotNullOfOrNull { spec ->
        transfers[Downloads.MODEL_PREFIX + spec.id]?.let { transfer ->
            named(
                spec,
                when (transfer) {
                    is TransferState.Running -> "Downloading"
                    is TransferState.Waiting -> "Waiting to download"
                    is TransferState.Failed -> "Download stopped"
                },
            )
        }
    }

private fun standing(status: TutorStatus): String = when (status) {
    is TutorStatus.Ready -> named(status.model.spec, "Ready")
    is TutorStatus.Untested -> named(status.model, "Needs a test")
    is TutorStatus.TooLittleMemory -> "Choose a smaller option"
    TutorStatus.Stopped -> "Off until tested again"
    TutorStatus.NoModel -> "Choose a model"
    TutorStatus.Unsupported, TutorStatus.NoneFits -> "Not available on this phone"
}

private fun named(spec: ModelSpec, state: String): String = listOfNotNull(Tier.of(spec)?.label, state).joinToString(" · ")
