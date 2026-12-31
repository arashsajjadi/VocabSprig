package com.arashsajjadi.vocabsprig.speech

private val PLACES = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh")
private val COUNTS = listOf("two", "three", "four", "five", "six", "seven", "eight")

/**
 * Where the main stress falls, from a dictionary pronunciation in ARPAbet such as "M IH1 T AH0 G EY2 T".
 * Null for one-syllable words and for phrases with more than one main stress.
 */
fun stressCue(arpabet: String?): String? {
    val vowels = arpabet?.split(' ')?.filter { it.lastOrNull()?.isDigit() == true } ?: return null
    if (vowels.size < 2 || vowels.count { it.endsWith('1') } != 1) return null
    val place = PLACES.getOrNull(vowels.indexOfFirst { it.endsWith('1') }) ?: return null
    val count = COUNTS.getOrNull(vowels.size - 2) ?: return null
    return "Main stress: the $place of $count syllables."
}
