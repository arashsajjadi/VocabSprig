package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/** Phones get 20 dp side margins, very narrow screens 16 dp, larger windows 24–32 dp. */
@Composable
fun screenMargin(): Dp {
    val width = windowWidth()
    return when {
        width < 360.dp -> 16.dp
        width < 600.dp -> 20.dp
        width < 840.dp -> 24.dp
        else -> 32.dp
    }
}

/** The width one screen has: the window's (split-screen included), or the larger side of a separating hinge. */
@Composable
fun windowWidth(): Dp {
    val window = LocalWindowInfo.current.containerSize.width
    val hinge = LocalHinge.current
    val side = if (hinge != null && hinge.vertical) maxOf(hinge.bounds.left, window - hinge.bounds.right) else window.toFloat()
    return with(LocalDensity.current) { side.toDp() }
}

/** Wide enough to read comfortably, on tablets too. */
val READING_WIDTH = 640.dp

/** A scrollable screen body with adaptive margins and a readable line length. */
@Composable
fun ScreenColumn(modifier: Modifier = Modifier, spacing: Dp = Spacing.sm, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = READING_WIDTH)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = screenMargin(), vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

/** The logo on its green ground, as the launcher shows it. Decorative: the name is always written beside it. */
@Composable
fun LogoTile(size: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(colorResource(R.color.vs_launcher_background)),
        contentAlignment = Alignment.Center,
    ) {
        // The launcher crops its 108 dp foreground to the middle 72 dp.
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, Modifier.requiredSize(size * 1.5f))
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = Spacing.xs).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(
        text, modifier, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = textAlign,
    )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(text, textAlign = TextAlign.Center)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(text, textAlign = TextAlign.Center)
    }
}

@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp)) { Text(text) }
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    // Set explicitly: the container matches surfaceVariant, which would otherwise dim all panel text.
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs), content = content)
    }
    if (onClick == null) {
        Card(modifier.fillMaxWidth(), colors = colors) { body() }
    } else {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors) { body() }
    }
}

/** A single-choice row; the whole row is the touch target. */
@Composable
fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit, detail: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .heightIn(min = 48.dp)
            .padding(vertical = Spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Secondary(detail)
        }
    }
}

@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    detail: String? = null,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch, enabled = enabled)
            .heightIn(min = 48.dp)
            .padding(vertical = Spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        icon?.let { RowIcon(it) }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Secondary(detail)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A row that opens something, for settings and menus; [expanded] is set when it opens in place instead. */
@Composable
fun NavRow(
    label: String,
    onClick: () -> Unit,
    detail: String? = null,
    @DrawableRes icon: Int? = null,
    expanded: Boolean? = null,
) {
    val state = expanded?.let { if (it) "Open" else "Closed" }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick, role = Role.Button).heightIn(min = 48.dp)
            .padding(vertical = Spacing.xs).semantics { state?.let { stateDescription = it } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        icon?.let { RowIcon(it) }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Secondary(detail)
        }
        Icon(
            when (expanded) {
                null -> Icons.AutoMirrored.Filled.KeyboardArrowRight
                true -> Icons.Filled.KeyboardArrowUp
                false -> Icons.Filled.KeyboardArrowDown
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Decorative: the label beside it says what the row is. */
@Composable
private fun RowIcon(@DrawableRes icon: Int) {
    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
}

/** Label and value on one line; a value too long for the rest of the line moves to its own. */
@Composable
fun ValueRow(label: String, value: String) {
    FlowRow(Modifier.fillMaxWidth().padding(vertical = Spacing.xxs), horizontalArrangement = Arrangement.SpaceBetween) {
        Secondary(label, Modifier.padding(end = Spacing.xs))
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun LoadingState(label: String = "Loading") {
    Column(
        Modifier.fillMaxSize().padding(Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(Spacing.md))
        Secondary(label)
    }
}

/** Every empty or failed state names the problem and offers one way forward. */
@Composable
fun NoticeState(title: String, message: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.xs))
        Secondary(message, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.lg))
        PrimaryButton(action, onAction, Modifier.widthIn(max = 320.dp))
    }
}

/** A file size as a learner reads it: "3.5 GB", "111 MB". */
fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    else -> "${(bytes + 999) / 1_000} KB"
}
