package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LogoTile
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

@Composable
fun WelcomeScreen(onStart: () -> Unit, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(Spacing.xl), contentAlignment = Alignment.Center) {
        // Centred when it fits, scrolling when it does not, as on a phone held sideways or with large text.
        Column(
            Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            LogoTile(96.dp)
            Spacer(Modifier.height(Spacing.sm))
            Text("VocabSprig", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Spacing.xl))
            Text(
                "Make English truly yours.",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall,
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
            Spacer(Modifier.height(Spacing.xxl))
            PrimaryButton("Get started", onStart)
            Spacer(Modifier.height(Spacing.xs))
            LinkButton("Restore or join a device", onRestore)
        }
    }
}
