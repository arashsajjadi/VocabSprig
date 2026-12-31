package com.arashsajjadi.vocabsprig.ui.sources

/** "1 word", "2 words". */
internal fun counted(n: Int, noun: String, plural: String = "${noun}s"): String = "$n ${if (n == 1) noun else plural}"
