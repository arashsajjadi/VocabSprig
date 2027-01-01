package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.session.ReportDialog
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The form for a disputed question, on a real Android runtime: Robolectric cannot lay out its text field. */
@RunWith(AndroidJUnit4::class)
class ReportDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theChosenReasonAndNoteAreSubmitted() {
        var sent: Pair<String, String?>? = null
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                ReportDialog(onDismiss = {}) { category, note -> sent = category to note }
            }
        }
        compose.onNodeWithText("More than one answer fits").performClick()
        compose.onNodeWithText("Note (optional)").performTextInput("two words fit")
        compose.onNodeWithText("Report").performClick()
        compose.waitForIdle()
        assertEquals("ambiguous" to "two words fit", sent)
    }
}
