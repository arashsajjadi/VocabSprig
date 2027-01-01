package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LogoTile
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

private val WIDTH = 420.dp

/** About what the introduction needs at normal text size. */
private val FULL_HEIGHT = 360.dp

@Composable
fun WelcomeScreen(onStart: () -> Unit, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    val margins = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.md)
    Column(modifier.fillMaxSize().then(margins), horizontalAlignment = Alignment.CenterHorizontally) {
        // Centred when it fits and scrolling when it does not; the actions below stay in view either way.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // A short screen, or large text, gets a smaller logo and headline so that less has to scroll.
            val compact = maxHeight < FULL_HEIGHT * LocalDensity.current.fontScale
            Column(
                Modifier.widthIn(max = WIDTH).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LogoTile(if (compact) 56.dp else 96.dp)
                Spacer(Modifier.height(Spacing.sm))
                val type = MaterialTheme.typography
                Text("VocabSprig", style = if (compact) type.titleMedium else type.titleLarge)
                Spacer(Modifier.height(if (compact) Spacing.sm else Spacing.xl))
                Text(
                    "Make English truly yours.",
                    Modifier.semantics { heading() },
                    style = if (compact) type.headlineSmall else type.displaySmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    "Lessons adapt to what you already know, and you practise English you will really use.",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(Spacing.sm))
                Secondary("Offline. Private. No ads.", textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.widthIn(max = WIDTH), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(Spacing.md))
            PrimaryButton("Get started", onStart)
            Spacer(Modifier.height(Spacing.xs))
            LinkButton("Restore or join a device", onRestore)
        }
    }
}
