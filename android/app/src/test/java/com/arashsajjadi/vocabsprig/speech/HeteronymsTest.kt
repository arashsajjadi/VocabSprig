package com.arashsajjadi.vocabsprig.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class HeteronymsTest {
    private val heteronyms = Heteronyms(listOf("permit\tnoun\tpermitqxn"))

    @Test
    fun onlyTheSenseWithItsOwnPronunciationUsesTheToken() {
        assertEquals("permitqxn", heteronyms.apply("permit", "permit", "noun"))
        assertEquals("A parking permitqxn, please.", heteronyms.apply("A parking permit, please.", "permit", "noun"))
        assertEquals("permit", heteronyms.apply("permit", "permit", "verb"))
        assertEquals("permit", heteronyms.apply("permit", null, null))
        assertEquals("permits and permit-free", heteronyms.apply("permits and permit-free", "permit", "noun"))
    }
}
