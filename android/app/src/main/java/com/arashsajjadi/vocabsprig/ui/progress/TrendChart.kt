package com.arashsajjadi.vocabsprig.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.reports.TrendPoint
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Retained words over the observed days. Days are placed by date, lines join only neighbouring days, and
 * days without study stay empty rather than being interpolated. Tap a point to read it.
 */
@Composable
fun TrendChart(points: List<TrendPoint>, modifier: Modifier = Modifier) {
    var table by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (points.size < 2) {
            Secondary(ReportText.trendSummary(points))
            return@Column
        }
        if (table) {
            points.forEach { ValueRow(ReportText.date(it.day), "${ReportText.number(it.retained)} retained") }
        } else {
            Plot(points)
        }
        Secondary(ReportText.trendSummary(points))
        LinkButton(if (table) "Show as chart" else "Show as table", { table = !table })
    }
}

@Composable
private fun Plot(points: List<TrendPoint>) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.background
    var picked by remember(points) { mutableStateOf<TrendPoint?>(null) }
    val (low, high) = bounds(points)
    val firstDay = points.first().day
    val days = (points.last().day - firstDay).coerceAtLeast(1)
    val summary = ReportText.trendSummary(points)

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Column(Modifier.height(HEIGHT).width(40.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Secondary(ReportText.number(high), Modifier.fillMaxWidth(), TextAlign.End)
            Secondary(ReportText.number(low), Modifier.fillMaxWidth(), TextAlign.End)
        }
        Canvas(
            Modifier.weight(1f).height(HEIGHT).padding(vertical = 2.dp)
                .semantics { contentDescription = "Retained words. $summary" }
                .pointerInput(points) {
                    detectTapGestures { tap ->
                        val inset = INSET.toPx()
                        val width = size.width - 2 * inset
                        picked = points.minBy { abs(inset + width * (it.day - firstDay) / days - tap.x) }
                    }
                },
        ) {
            val inset = INSET.toPx()
            val width = size.width - 2 * inset
            val height = size.height - 2 * inset
            fun x(point: TrendPoint) = inset + width * (point.day - firstDay) / days
            fun y(value: Int) = inset + height * (1f - (value - low).toFloat() / (high - low))
            for (value in listOf(low, high)) {
                drawLine(grid, Offset(0f, y(value)), Offset(size.width, y(value)), strokeWidth = 1.dp.toPx())
            }
            val joined = points.zipWithNext().filter { (a, b) -> b.day - a.day == 1L }
            joined.forEach { (a, b) ->
                drawLine(line, Offset(x(a), y(a.retained)), Offset(x(b), y(b.retained)), strokeWidth = 2.dp.toPx())
            }
            // Dots only where the line alone would not show the value: lone days, the ends and the tapped day.
            val inLine = joined.flatMapTo(mutableSetOf()) { listOf(it.first, it.second) }
            val marked = points.filter { it !in inLine || it == points.first() || it == points.last() || it == picked }
            for (point in marked) {
                val center = Offset(x(point), y(point.retained))
                drawCircle(surface, radius = 6.dp.toPx(), center = center)
                drawCircle(line, radius = 4.dp.toPx(), center = center)
                if (point == picked) drawCircle(line, radius = 8.dp.toPx(), center = center, style = Stroke(2.dp.toPx()))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Secondary(ReportText.date(firstDay), Modifier.weight(1f))
        Secondary(ReportText.date(points.last().day), textAlign = TextAlign.End)
    }
    picked?.let {
        Text("${ReportText.date(it.day)}: ${ReportText.number(it.retained)} retained", style = MaterialTheme.typography.bodyMedium)
    }
}

private val HEIGHT = 160.dp
private val INSET = 8.dp

/** Round axis limits around the data, so the two labelled lines are readable numbers. */
private fun bounds(points: List<TrendPoint>): Pair<Int, Int> {
    val min = points.minOf { it.retained }
    val max = points.maxOf { it.retained }
    val span = (max - min).coerceAtLeast(5)
    val step = 10.0.pow(floor(log10(span.toDouble()))).toInt().coerceAtLeast(1)
    val low = (floor(min.toDouble() / step) * step).toInt()
    val high = (ceil(max.toDouble() / step) * step).toInt()
    return low to if (high > low) high else low + step
}
