package com.arashsajjadi.vocabsprig

import android.app.Application
import android.content.ComponentCallbacks2

class VocabSprigApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The model is the largest thing in memory; give it up as soon as the system asks.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) graph.releaseModels()
    }
}
