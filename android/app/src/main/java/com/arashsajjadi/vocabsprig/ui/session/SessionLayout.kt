package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentWithReceiverOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import com.arashsajjadi.vocabsprig.ui.common.LocalHinge
import com.arashsajjadi.vocabsprig.ui.common.READING_WIDTH
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/** True on short windows, where optional space is dropped first. */
val LocalCompactHeight = compositionLocalOf { false }

/** True while the keyboard is up on a short window, where only what typing needs stays on screen. */
@Composable
fun typingOnShortWindow(): Boolean {
    val density = LocalDensity.current
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    return WindowInsets.ime.getBottom(density) > 0 && height < 480.dp
}

/**
 * A lesson screen. The cue and the answer scroll while the main button stays at the bottom. A wide landscape
 * window puts the cue beside the answer. A separating hinge puts the cue on one side of it and the answer on the
 * other, or the cue above it and the answer below.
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
    val hinge = LocalHinge.current
    val twoPane = hinge?.vertical
        ?: (window.width > window.height && window.width >= with(LocalDensity.current) { 600.dp.roundToPx() })
    // Each part moves with its state when the arrangement changes, so a new posture keeps an answer.
    val currentCue by rememberUpdatedState(cue)
    val currentAnswer by rememberUpdatedState(answer)
    val currentPrimary by rememberUpdatedState(primary)
    val currentExtra by rememberUpdatedState(extra)
    val keptCue = remember { movableContentWithReceiverOf<ColumnScope> { currentCue() } }
    val keptAnswer = remember { movableContentWithReceiverOf<ColumnScope> { currentAnswer() } }
    val keptPrimary = remember { movableContentWithReceiverOf<ColumnScope> { currentPrimary() } }
    val extraRow: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { currentExtra() }
    }
    // Where this starts in the window, which is where the hinge's position is measured from.
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() },
        contentAlignment = Alignment.TopCenter,
    ) {
        // Measured after insets, so these two react to the keyboard.
        val short = maxHeight < 360.dp
        val pinned = maxHeight >= 220.dp
        val compact = maxHeight < 640.dp || hinge != null
        val spacing = Arrangement.spacedBy(if (compact) Spacing.xs else Spacing.sm)
        val cuePane: @Composable (Modifier) -> Unit = { pane ->
            Column(pane.verticalScroll(rememberScrollState()).padding(vertical = Spacing.xs), verticalArrangement = spacing) {
                keptCue()
            }
        }
        /** The answer over its main button, for the second pane of the two-part arrangements. */
        val answerPane: @Composable (Modifier, Boolean) -> Unit = { pane, pinnedPane ->
            Column(pane.padding(vertical = Spacing.xxs)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
                    keptAnswer()
                    if (!pinnedPane) {
                        keptPrimary()
                        extraRow()
                    }
                }
                if (pinnedPane) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) { keptPrimary() }
                        currentExtra()
                    }
                }
            }
        }
        CompositionLocalProvider(LocalCompactHeight provides compact) {
            if (hinge != null && !hinge.vertical) {
                val density = LocalDensity.current
                val above = with(density) { (hinge.bounds.top - origin.y).toDp() }.coerceIn(0.dp, maxHeight)
                val below = maxHeight - with(density) { (hinge.bounds.bottom - origin.y).toDp() }
                // With the keyboard over the lower half, both parts share the upper one.
                val split = below >= 160.dp
                Column(Modifier.widthIn(max = READING_WIDTH).fillMaxWidth().height(if (split) maxHeight else above).padding(horizontal = margin)) {
                    cuePane(Modifier.fillMaxWidth().height(if (split) above else above * 0.4f))
                    if (split) Spacer(Modifier.height(with(density) { hinge.bounds.height.toDp() }))
                    answerPane(Modifier.weight(1f).fillMaxWidth(), (if (split) below else above * 0.6f) >= 220.dp)
                }
            } else if (twoPane) {
                Row(Modifier.widthIn(max = if (hinge == null) 1200.dp else Dp.Unspecified).fillMaxSize().padding(horizontal = margin)) {
                    if (hinge == null) {
                        cuePane(Modifier.weight(1f))
                        Spacer(Modifier.width(Spacing.lg))
                        answerPane(Modifier.weight(1.2f), pinned)
                    } else {
                        // Both sides of the hinge keep the same margin from it.
                        val density = LocalDensity.current
                        val before = with(density) { (hinge.bounds.left - origin.x).toDp() }
                        cuePane(Modifier.width((before - margin * 2).coerceAtLeast(0.dp)))
                        Spacer(Modifier.width(with(density) { hinge.bounds.width.toDp() } + margin * 2))
                        answerPane(Modifier.weight(1f), pinned)
                    }
                }
            } else {
                Column(Modifier.widthIn(max = READING_WIDTH).fillMaxSize()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(horizontal = margin, vertical = Spacing.xs),
                        verticalArrangement = spacing,
                    ) {
                        keptCue()
                        keptAnswer()
                        if (!pinned) keptPrimary()
                        if (short) extraRow()
                    }
                    if (pinned) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = Spacing.xxs)) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                                keptPrimary()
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
