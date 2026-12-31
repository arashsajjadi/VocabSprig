package com.arashsajjadi.vocabsprig.data.sources

/**
 * IDs of learner-added content. Package words are namespaced by their package, so a package can never
 * replace a catalogue record; catalogue words a package links to keep their catalogue IDs.
 */
object SourceIds {
    const val PACKAGE_PREFIX = "pk:"
    const val LOCAL_PREFIX = "local:"

    fun packagePrefix(packageId: String): String = "$PACKAGE_PREFIX$packageId:"

    fun packaged(packageId: String, id: String): String = packagePrefix(packageId) + id

    fun local(id: String): String = LOCAL_PREFIX + id
}
