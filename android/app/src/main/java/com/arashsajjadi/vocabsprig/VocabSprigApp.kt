package com.arashsajjadi.vocabsprig

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.work.Configuration

class VocabSprigApp : Application(), Configuration.Provider {
    val graph: AppGraph by lazy { AppGraph(this) }

    /** WorkManager starts when something first needs it, rather than with every launch. */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The model is the largest thing in memory; give it up as soon as the system asks.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) graph.releaseModels()
    }
}
