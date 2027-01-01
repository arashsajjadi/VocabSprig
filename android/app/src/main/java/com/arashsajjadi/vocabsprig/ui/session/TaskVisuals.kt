package com.arashsajjadi.vocabsprig.ui.session

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.exercises.ChartKind
import com.arashsajjadi.vocabsprig.exercises.ChartSpec
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlin.math.roundToInt

/** Drawn by tools/art/scenes.py. Content names them, so this map keeps them from being stripped as unused. */
@DrawableRes
fun sceneResource(name: String): Int? = when (name) {
    "scene_market" -> R.drawable.scene_market
    "scene_airport_gate" -> R.drawable.scene_airport_gate
    "scene_crate" -> R.drawable.scene_crate
    "scene_heron" -> R.drawable.scene_heron
    "scene_busker" -> R.drawable.scene_busker
    "scene_graduation" -> R.drawable.scene_graduation
    "scene_snow_station" -> R.drawable.scene_snow_station
    "scene_exam_wait" -> R.drawable.scene_exam_wait
    "scene_exam_done" -> R.drawable.scene_exam_done
    "scene_volcano_class" -> R.drawable.scene_volcano_class
    "scene_field_rock" -> R.drawable.scene_field_rock
    "scene_lab" -> R.drawable.scene_lab
    "scene_river" -> R.drawable.scene_river
    "scene_kitchen" -> R.drawable.scene_kitchen
    "scene_office" -> R.drawable.scene_office
    else -> null
}

/** The pictures of a description task, with the same scene in words for anyone who wants or needs it. */
@Composable
fun ScenePictures(names: List<String>, description: String?) {
    var inWords by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs), horizontalAlignment = Alignment.CenterHorizontally) {
        names.forEachIndexed { index, name ->
            val resource = sceneResource(name) ?: return@forEachIndexed
            val label = if (names.size > 1) "Picture ${'A' + index}" else "Picture"
            Image(
                painterResource(resource), contentDescription = label,
                modifier = Modifier.widthIn(max = MAX_PICTURE).fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(12.dp)),
            )
            if (names.size > 1) Secondary(label)
        }
        if (description != null) {
            LinkButton(if (inWords) "Hide the description" else "Describe the picture in words", { inWords = !inWords })
            if (inWords) Secondary(description)
        }
    }
}

/** A chart whose every figure is also written as text, so it reads the same with a screen reader. */
@Composable
fun TaskChart(chart: ChartSpec) {
    Panel {
        Text(chart.title, style = MaterialTheme.typography.titleMedium)
        when (chart.kind) {
            ChartKind.PIE -> Pie(chart)
            ChartKind.BAR -> Bars(chart)
            ChartKind.LINE -> LineGraph(chart)
            ChartKind.PROCESS -> Process(chart.labels)
        }
    }
}

private fun figure(value: Double, unit: String): String {
    val number = if (value == value.roundToInt().toDouble()) value.roundToInt().toString() else value.toString()
    return when (unit) {
        "$" -> "$$number"
        "%" -> "$number%"
        else -> number
    }
}

@Composable
private fun Pie(chart: ChartSpec) {
    val total = chart.values.sum()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(180.dp)) {
            var start = -90f
            chart.values.forEachIndexed { index, value ->
                val sweep = (value / total * 360).toFloat()
                drawArc(SERIES[index % SERIES.size], start, sweep, useCenter = true)
                start += sweep
            }
        }
    }
    // Slices run clockwise from the top in the order of the legend.
    chart.labels.zip(chart.values).forEachIndexed { index, (label, value) ->
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).background(SERIES[index % SERIES.size]))
            Text("$label: ${figure(value, chart.unit)}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Bars(chart: ChartSpec) {
    val largest = chart.values.max().coerceAtLeast(1.0)
    chart.labels.zip(chart.values).forEach { (label, value) ->
        Column {
            Text("$label: ${figure(value, chart.unit)}", style = MaterialTheme.typography.bodyMedium)
            Box(
                Modifier.fillMaxWidth((value / largest).toFloat()).height(14.dp)
                    .clip(RoundedCornerShape(4.dp)).background(SERIES[0]),
            )
        }
    }
}

@Composable
private fun LineGraph(chart: ChartSpec) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    val axis = MaterialTheme.colorScheme.outline
    val spoken = chart.labels.zip(chart.values).joinToString("; ") { (label, value) -> "$label: ${figure(value, chart.unit)}" }
    Canvas(Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = spoken }) {
        val bottom = size.height - style.fontSize.toPx() * 1.8f
        val top = style.fontSize.toPx() * 1.8f
        val step = size.width / chart.values.size
        val largest = chart.values.max().coerceAtLeast(1.0)
        val points = chart.values.mapIndexed { index, value ->
            Offset(step * (index + 0.5f), bottom - ((value / largest) * (bottom - top)).toFloat())
        }
        drawLine(axis, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        points.zipWithNext().forEach { (a, b) -> drawLine(SERIES[0], a, b, 2.5.dp.toPx()) }
        points.forEachIndexed { index, point ->
            drawCircle(SERIES[0], 4.dp.toPx(), point)
            drawCircle(Color.White, 2.dp.toPx(), point, style = Stroke(1.dp.toPx()))
            val value = measurer.measure(figure(chart.values[index], chart.unit), style)
            drawText(value, topLeft = Offset(point.x - value.size.width / 2, point.y - value.size.height - 6.dp.toPx()))
            val name = measurer.measure(chart.labels[index], style)
            drawText(name, topLeft = Offset(point.x - name.size.width / 2, bottom + 4.dp.toPx()))
        }
    }
}

@Composable
private fun Process(steps: List<String>) {
    steps.forEachIndexed { index, step ->
        Text("${index + 1}. $step", style = MaterialTheme.typography.bodyLarge)
        if (index < steps.lastIndex) {
            Canvas(Modifier.size(width = 24.dp, height = 18.dp)) {
                val middle = size.width / 2
                drawLine(SERIES[0], Offset(middle, 0f), Offset(middle, size.height), 2.dp.toPx())
                drawLine(SERIES[0], Offset(middle - 5.dp.toPx(), size.height - 6.dp.toPx()), Offset(middle, size.height), 2.dp.toPx())
                drawLine(SERIES[0], Offset(middle + 5.dp.toPx(), size.height - 6.dp.toPx()), Offset(middle, size.height), 2.dp.toPx())
            }
        }
    }
}

private val MAX_PICTURE = 480.dp

/** Distinct on light and dark surfaces; every series is also named in text. */
private val SERIES = listOf(
    Color(0xFF3B7DD8), Color(0xFFE07B39), Color(0xFF3FA35B), Color(0xFFC8484F), Color(0xFF8A6FC1),
)
