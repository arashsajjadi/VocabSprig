package com.arashsajjadi.vocabsprig.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arashsajjadi.vocabsprig.data.ThemeMode

/*
 * Design tokens, the one place colours and type sizes are set. Dynamic colour is deliberately off so contrast
 * and identity stay the same on every phone.
 */

@Immutable
data class StatusColors(val success: Color, val error: Color, val attention: Color, val boundary: Color)

internal val LightStatus = StatusColors(Color(0xFF216C50), Color(0xFF8C1D18), Color(0xFF773F09), Color(0xFF5A7667))
internal val DarkStatus = StatusColors(Color(0xFFA4DEC1), Color(0xFFFFB4AB), Color(0xFFFFD486), Color(0xFF94AE9D))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

internal val LightColors = lightColorScheme(
    primary = Color(0xFF216C50),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3EBDE),
    onPrimaryContainer = Color(0xFF0C2B1E),
    secondary = Color(0xFF4B6356),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAEBE1),
    onSecondaryContainer = Color(0xFF17251F),
    tertiary = Color(0xFF2F7269),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAF9),
    onBackground = Color(0xFF17251F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF17251F),
    surfaceVariant = Color(0xFFEDF4F0),
    onSurfaceVariant = Color(0xFF53635B),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F7F5),
    surfaceContainer = Color(0xFFEEF4F1),
    surfaceContainerHigh = Color(0xFFE9F1ED),
    surfaceContainerHighest = Color(0xFFE3EDE7),
    outline = Color(0xFF5A7667),
    outlineVariant = Color(0xFFC8D8CE),
    error = Color(0xFFA63B35),
    onError = Color(0xFFFFFFFF),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFA4DEC1),
    onPrimary = Color(0xFF123C29),
    primaryContainer = Color(0xFF1F4A37),
    onPrimaryContainer = Color(0xFFD5EADF),
    secondary = Color(0xFFC3D3C9),
    onSecondary = Color(0xFF123C29),
    secondaryContainer = Color(0xFF2F4A3D),
    onSecondaryContainer = Color(0xFFF2F7F4),
    tertiary = Color(0xFF8ACFC4),
    onTertiary = Color(0xFF05201C),
    background = Color(0xFF121916),
    onBackground = Color(0xFFF2F7F4),
    surface = Color(0xFF121916),
    onSurface = Color(0xFFF2F7F4),
    surfaceVariant = Color(0xFF27352E),
    onSurfaceVariant = Color(0xFFC3D3C9),
    surfaceContainerLowest = Color(0xFF0D1310),
    surfaceContainerLow = Color(0xFF19231E),
    surfaceContainer = Color(0xFF202C26),
    surfaceContainerHigh = Color(0xFF27352E),
    surfaceContainerHighest = Color(0xFF2E3F36),
    outline = Color(0xFF94AE9D),
    outlineVariant = Color(0xFF3B5246),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF410002),
)

private const val TABULAR = "tnum"

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, fontFeatureSettings = TABULAR),
        bodyMedium = base.bodyMedium.copy(fontSize = 16.sp, lineHeight = 23.sp, fontFeatureSettings = TABULAR),
        bodySmall = base.bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
        titleSmall = base.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
        labelLarge = base.labelLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
        labelSmall = base.labelSmall.copy(fontSize = 14.sp, lineHeight = 18.sp),
        displaySmall = base.displaySmall.copy(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
    )
}

/** The headword on study cards and sense pages, scaled by the system font setting. */
val WordStyle = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold)

object Spacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun VocabSprigTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = isDark(mode)
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
