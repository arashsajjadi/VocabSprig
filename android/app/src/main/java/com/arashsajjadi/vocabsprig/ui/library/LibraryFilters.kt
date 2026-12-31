package com.arashsajjadi.vocabsprig.ui.library

import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.sources.SourceIds

/** Where a word comes from, for the source filter: the built-in catalogue, your own entries, or a package id. */
internal object WordSource {
    const val BUILT_IN = "built-in"
    const val OWN = "own"

    fun of(sense: Sense): String = when {
        !sense.overlay -> BUILT_IN
        sense.id.startsWith(SourceIds.PACKAGE_PREFIX) -> sense.id.removePrefix(SourceIds.PACKAGE_PREFIX).substringBefore(':')
        else -> OWN
    }
}
