package com.arashsajjadi.vocabsprig.ui.theme

import android.provider.Settings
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arashsajjadi.vocabsprig.data.ThemeMode

/*
 * Design tokens from section 10. Dynamic colour is deliberately off so contrast and identity stay the same
 * on every phone.
 */

@Immutable
data class StatusColors(val success: Color, val error: Color, val attention: Color, val boundary: Color)

internal val LightStatus = StatusColors(Color(0xFF286B55), Color(0xFF7F201E), Color(0xFF773F09), Color(0xFF587866))
internal val DarkStatus = StatusColors(Color(0xFF9CDBBD), Color(0xFFFFB4AB), Color(0xFFFFD486), Color(0xFF94AE9D))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

/** True when the learner asked the system for less animation. */
val LocalReducedMotion = staticCompositionLocalOf { false }

internal val LightColors = lightColorScheme(
    primary = Color(0xFF286B55),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5EADF),
    onPrimaryContainer = Color(0xFF0B2A1F),
    secondary = Color(0xFF465D52),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCEBE2),
    onSecondaryContainer = Color(0xFF14251E),
    tertiary = Color(0xFF367D74),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF14251E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14251E),
    surfaceVariant = Color(0xFFEDF5F0),
    onSurfaceVariant = Color(0xFF465D52),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6FAF7),
    surfaceContainer = Color(0xFFEDF5F0),
    surfaceContainerHigh = Color(0xFFE5F0EA),
    surfaceContainerHighest = Color(0xFFDDEBE3),
    outline = Color(0xFF587866),
    outlineVariant = Color(0xFFC6D7CE),
    error = Color(0xFFB64E48),
    onError = Color(0xFFFFFFFF),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF9CDBBD),
    onPrimary = Color(0xFF102C20),
    primaryContainer = Color(0xFF1F4A37),
    onPrimaryContainer = Color(0xFFD5EADF),
    secondary = Color(0xFFBDD2C6),
    onSecondary = Color(0xFF102C20),
    secondaryContainer = Color(0xFF2C4639),
    onSecondaryContainer = Color(0xFFF0F7F2),
    tertiary = Color(0xFF86CDC2),
    onTertiary = Color(0xFF05201C),
    background = Color(0xFF121815),
    onBackground = Color(0xFFF0F7F2),
    surface = Color(0xFF121815),
    onSurface = Color(0xFFF0F7F2),
    surfaceVariant = Color(0xFF23372D),
    onSurfaceVariant = Color(0xFFBDD2C6),
    surfaceContainerLowest = Color(0xFF0D120F),
    surfaceContainerLow = Color(0xFF18211C),
    surfaceContainer = Color(0xFF1C2A23),
    surfaceContainerHigh = Color(0xFF23372D),
    surfaceContainerHighest = Color(0xFF2B4136),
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
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = TABULAR),
        labelLarge = base.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        displaySmall = base.displaySmall.copy(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
    )
}

/** The headword on study cards and sense pages (32–40 sp, scaled by the system font setting). */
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
fun VocabSprigTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val reducedMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(
        LocalStatusColors provides if (dark) DarkStatus else LightStatus,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
