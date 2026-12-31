package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Test

class TutorRoutingTest {
    @Test
    fun `two or more sentences are checked as a paragraph`() {
        assertEquals(TutorTask.EVALUATE_SENTENCE, TutorRouting.checkTask("We live at 3.5 King Street."))
        assertEquals(TutorTask.EVALUATE_PARAGRAPH, TutorRouting.checkTask("We moved. It was hard! Now we are fine."))
    }
}
