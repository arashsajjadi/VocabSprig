package com.arashsajjadi.vocabsprig.diagnostics

import androidx.compose.runtime.Composable
import com.arashsajjadi.vocabsprig.AppGraph

/** Release builds carry no diagnostics. */
object Diagnostics {
    const val AVAILABLE = false

    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun Screen(graph: AppGraph) = Unit
}
