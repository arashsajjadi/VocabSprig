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
        Heading("Check your level")
        Text("Pick the word that matches a meaning. It decides where new words start.")
        Panel {
            Text("A few minutes", style = MaterialTheme.typography.titleMedium)
            Secondary("${TierProbe.MIN_PROMPTS} to ${TierProbe.MAX_PROMPTS} questions, fewer if your level is clear early.")
            Secondary("“I don't know” is a fine answer. You can stop at any time.")
            Secondary("Words you pick correctly are checked again later; nothing counts as mastered from this.")
        }
        PrimaryButton("Begin", onClick = onBegin)
        SecondaryButton("Start learning instead", onClick = onSkip)
    }
}
