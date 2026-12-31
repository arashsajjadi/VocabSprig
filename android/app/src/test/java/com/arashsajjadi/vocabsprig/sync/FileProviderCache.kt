package com.arashsajjadi.vocabsprig.sync

import androidx.core.content.FileProvider

/**
 * FileProvider remembers its folders for the life of the process, but every Robolectric test gets new ones in the
 * same process. Call this before a test builds a shareable address.
 */
fun forgetFileProviderPaths() {
    val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
    (cache.get(null) as MutableMap<*, *>).clear()
}
