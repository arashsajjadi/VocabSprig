package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * Loads a value and reloads it each time the screen returns to the foreground, so counts are right after a
 * lesson, after midnight or after the app was away.
 */
@Composable
fun <T> loadOnResume(vararg keys: Any?, load: suspend () -> T): State<T?> {
    val owner = LocalLifecycleOwner.current
    return produceState<T?>(null, owner, *keys) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { value = load() }
    }
}
