package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt

/** A fold or hinge that divides the window into two areas. [bounds] are window pixels. */
data class Hinge(val bounds: Rect, val vertical: Boolean) {
    /** The area beside the hinge to use in a window: the larger one, or the start or top one when they are equal. */
    fun keptSide(width: Int, height: Int): IntRect {
        val length = if (vertical) width else height
        val before = (if (vertical) bounds.left else bounds.top).roundToInt().coerceIn(0, length)
        val after = (if (vertical) bounds.right else bounds.bottom).roundToInt().coerceIn(before, length)
        val first = before >= length - after
        return when {
            vertical -> if (first) IntRect(0, 0, before, height) else IntRect(after, 0, width, height)
            else -> if (first) IntRect(0, 0, width, before) else IntRect(0, after, width, height)
        }
    }
}

/** The hinge of the current window, provided once by the activity. */
val LocalHinge = staticCompositionLocalOf<Hinge?> { null }

/** The hinge to keep text and controls off: one that hides pixels, or a half-open fold. */
@Composable
fun separatingHinge(): Hinge? = currentWindowAdaptiveInfo().windowPosture.hingeList
    .firstOrNull { it.isSeparating || it.isOccluding }
    ?.let { Hinge(it.bounds, it.isVertical) }

/**
 * Keeps content that fills the window on one side of the hinge. Screens that can use both sides lay
 * themselves out around the hinge instead.
 */
fun Modifier.awayFromHinge(hinge: Hinge?): Modifier = if (hinge == null) this else layout { measurable, constraints ->
    val side = hinge.keptSide(constraints.maxWidth, constraints.maxHeight)
    val placeable = measurable.measure(
        if (hinge.vertical) constraints.copy(minWidth = side.width, maxWidth = side.width)
        else constraints.copy(minHeight = side.height, maxHeight = side.height),
    )
    // Beside a vertical hinge the height follows the content, so a bar or a snackbar stays its own size.
    if (hinge.vertical) {
        layout(constraints.maxWidth, placeable.height) { placeable.place(side.left, 0) }
    } else {
        layout(placeable.width, constraints.maxHeight) { placeable.place(0, side.top) }
    }
}

/** An [AlertDialog] that opens beside a hinge. A platform dialog is otherwise centred across it. */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val window = LocalWindowInfo.current.containerSize
    val side = LocalHinge.current?.keptSide(window.width, window.height)
    val shift = side?.let { it.center - IntOffset(window.width / 2, window.height / 2) } ?: IntOffset.Zero
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            ShiftDialog(shift)
            confirmButton()
        },
        modifier = if (side == null) modifier else with(LocalDensity.current) {
            modifier.sizeIn(maxWidth = side.width.toDp() - 32.dp, maxHeight = side.height.toDp() - 32.dp)
        },
        dismissButton = dismissButton,
        title = title,
        text = text,
    )
}

/** Moves the window of the dialog this is composed in away from the centre. */
@Composable
private fun ShiftDialog(shift: IntOffset) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        if (window.attributes.x != shift.x || window.attributes.y != shift.y) {
            window.attributes = window.attributes.apply {
                x = shift.x
                y = shift.y
            }
        }
    }
}
