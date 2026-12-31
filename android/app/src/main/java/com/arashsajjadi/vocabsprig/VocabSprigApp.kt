package com.arashsajjadi.vocabsprig

import android.app.Application

class VocabSprigApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }
}
