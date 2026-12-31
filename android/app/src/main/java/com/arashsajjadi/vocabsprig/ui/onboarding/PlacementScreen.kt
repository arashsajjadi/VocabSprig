package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton

/** U05: what the check is, before it starts. Skipping it is always possible. */
@Composable
fun PlacementScreen(onBegin: () -> Unit, onSkip: () -> Unit) {
    ScreenColumn {
        Heading("Let's find your starting point.")
        Text("Short questions on recognising and recalling words, to decide where new words should start.")
        Panel {
            Text("About 5 to 10 minutes", style = MaterialTheme.typography.titleMedium)
            Secondary("${TierProbe.MIN_PROMPTS} to ${TierProbe.MAX_PROMPTS} questions, fewer if your level is clear early.")
            Secondary("Only your own answers count. Hints and skips are not held against you.")
            Secondary("You can pause and continue later, or stop and keep what you answered.")
        }
        Secondary("No answers are shown during the check, and it is not a test score.")
        PrimaryButton("Begin assessment", onClick = onBegin)
        SecondaryButton("Start learning instead", onClick = onSkip)
    }
}
