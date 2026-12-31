package com.arashsajjadi.vocabsprig.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Test

/** WCAG 2.2 contrast of every colour pair the screens put text or a meaningful edge in. */
class ContrastTest {
    private fun ratio(a: Color, b: Color): Double {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun failures(scheme: ColorScheme, status: StatusColors): List<String> {
        val surfaces = with(scheme) {
            listOf(
                "background" to background, "surface" to surface, "surfaceVariant" to surfaceVariant,
                "containerLow" to surfaceContainerLow, "container" to surfaceContainer,
                "containerHigh" to surfaceContainerHigh, "containerHighest" to surfaceContainerHighest,
            )
        }
        val text = with(scheme) {
            listOf(
                Triple("onPrimary", onPrimary, primary), Triple("onPrimaryContainer", onPrimaryContainer, primaryContainer),
                Triple("onSecondary", onSecondary, secondary),
                Triple("onSecondaryContainer", onSecondaryContainer, secondaryContainer),
                Triple("onTertiary", onTertiary, tertiary), Triple("onError", onError, error),
            ) + surfaces.flatMap { (name, surfaceColour) ->
                listOf(
                    Triple("onSurface on $name", onSurface, surfaceColour),
                    Triple("onSurfaceVariant on $name", onSurfaceVariant, surfaceColour),
                    Triple("primary on $name", primary, surfaceColour),
                    Triple("success on $name", status.success, surfaceColour),
                    Triple("error on $name", status.error, surfaceColour),
                    Triple("attention on $name", status.attention, surfaceColour),
                )
            }
        }
        val edges = surfaces.flatMap { (name, surfaceColour) ->
            listOf(Triple("outline on $name", scheme.outline, surfaceColour), Triple("boundary on $name", status.boundary, surfaceColour))
        }
        return text.filter { ratio(it.second, it.third) < 4.5 }.map { "${it.first} %.2f".format(ratio(it.second, it.third)) } +
            edges.filter { ratio(it.second, it.third) < 3.0 }.map { "${it.first} %.2f".format(ratio(it.second, it.third)) }
    }

    @Test
    fun lightColoursMeetContrast() = assertEquals(emptyList<String>(), failures(LightColors, LightStatus))

    @Test
    fun darkColoursMeetContrast() = assertEquals(emptyList<String>(), failures(DarkColors, DarkStatus))
}
