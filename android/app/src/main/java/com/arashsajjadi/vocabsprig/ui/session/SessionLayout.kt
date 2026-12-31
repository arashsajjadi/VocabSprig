package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.ui.common.READING_WIDTH
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/** True on short windows, where optional space is dropped first. */
val LocalCompactHeight = compositionLocalOf { false }

/**
 * A lesson screen. The cue and the answer scroll while the main button stays at the bottom. A wide landscape
 * window puts the cue beside the answer.
 */
@Composable
fun SessionLayout(
    modifier: Modifier,
    cue: @Composable ColumnScope.() -> Unit,
    answer: @Composable ColumnScope.() -> Unit,
    primary: @Composable ColumnScope.() -> Unit,
    extra: @Composable RowScope.() -> Unit = {},
) {
    val margin = screenMargin()
    // Judged on the whole window, which the keyboard doesn't change: moving the answer field to another
    // pane while someone is typing would take its focus away.
    val window = LocalWindowInfo.current.containerSize
    val twoPane = window.width > window.height && window.width >= with(LocalDensity.current) { 600.dp.roundToPx() }
    val extraRow: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { extra() }
    }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Measured after insets, so these two react to the keyboard.
        val short = maxHeight < 360.dp
        val pinned = maxHeight >= 220.dp
        val compact = maxHeight < 640.dp
        val spacing = Arrangement.spacedBy(if (compact) Spacing.xs else Spacing.sm)
        CompositionLocalProvider(LocalCompactHeight provides compact) {
            if (twoPane) {
                Row(
                    Modifier.widthIn(max = 1200.dp).fillMaxSize().padding(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.xs),
                        verticalArrangement = spacing,
                        content = cue,
                    )
                    Column(Modifier.weight(1.2f).padding(vertical = Spacing.xxs)) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
                            answer()
                            if (!pinned) {
                                primary()
                                extraRow()
                            }
                        }
                        if (pinned) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs), content = primary)
                                extra()
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.widthIn(max = READING_WIDTH).fillMaxSize()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(horizontal = margin, vertical = Spacing.xs),
                        verticalArrangement = spacing,
                    ) {
                        cue()
                        answer()
                        if (!pinned) primary()
                        if (short) extraRow()
                    }
                    if (pinned) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = Spacing.xxs)) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                                primary()
                                if (!short) extraRow()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Scrolls new content into view, so a button pinned below it can't leave a result unseen. */
@Composable
fun Revealed(content: @Composable ColumnScope.() -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { } // Wait until the content has a size.
        requester.bringIntoView()
    }
    Column(Modifier.bringIntoViewRequester(requester), verticalArrangement = Arrangement.spacedBy(Spacing.xs), content = content)
}
