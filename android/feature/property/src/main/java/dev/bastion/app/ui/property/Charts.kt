package dev.bastion.app.ui.property

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

/** Lines differ in dash pattern too, so colour is never the only signal. */
internal enum class Dash { SOLID, DOTTED, DASHED }

internal class Series(
    val name: String,
    val points: List<kotlin.Pair<Float, Float>>,
    val color: Color,
    val dash: Dash = Dash.SOLID,
)

private fun DrawScope.effect(dash: Dash): PathEffect? = when (dash) {
    Dash.SOLID -> null
    Dash.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
    Dash.DASHED -> PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 5.dp.toPx()))
}

/** A line over x for each series, on a scale that always includes zero. */
@Composable
internal fun LineChart(series: List<Series>, description: String) {
    val axis = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        Modifier.fillMaxWidth().height(180.dp)
            .semantics { contentDescription = description }
    ) {
        val every = series.flatMap { it.points }
        if (every.isEmpty()) return@Canvas
        val first = every.minOf { it.first }
        val span = (every.maxOf { it.first } - first).takeIf { it != 0f } ?: 1f
        val top = maxOf(every.maxOf { it.second }, 0f)
        val bottom = minOf(every.minOf { it.second }, 0f)
        val range = (top - bottom).takeIf { it != 0f } ?: 1f
        val edge = 2.dp.toPx()
        fun y(value: Float) = edge + (size.height - 2 * edge) * (top - value) / range

        drawLine(axis, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.dp.toPx())
        series.filter { it.points.size > 1 }.forEach { line ->
            val path = Path()
            line.points.forEachIndexed { i, (x, value) ->
                val px = size.width * (x - first) / span
                if (i == 0) path.moveTo(px, y(value)) else path.lineTo(px, y(value))
            }
            drawPath(path, line.color, style = Stroke(3.dp.toPx(), pathEffect = effect(line.dash)))
        }
    }
    series.forEach { line ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.width(28.dp).height(8.dp)) {
                drawLine(line.color, Offset(0f, size.height / 2),
                    Offset(size.width, size.height / 2), 3.dp.toPx(),
                    pathEffect = effect(line.dash))
            }
            Text(line.name, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** One bar per value: above zero in the main colour, below it in the error colour. */
@Composable
internal fun BarChart(values: List<BigDecimal>, description: String) {
    val good = MaterialTheme.colorScheme.primary
    val bad = MaterialTheme.colorScheme.error
    val axis = MaterialTheme.colorScheme.outline
    Canvas(
        Modifier.fillMaxWidth().height(180.dp)
            .semantics { contentDescription = description }
    ) {
        if (values.isEmpty()) return@Canvas
        val numbers = values.map { it.toFloat() }
        val top = maxOf(numbers.max(), 0f)
        val bottom = minOf(numbers.min(), 0f)
        val range = (top - bottom).takeIf { it != 0f } ?: 1f
        fun y(value: Float) = size.height * (top - value) / range
        val step = size.width / numbers.size
        numbers.forEachIndexed { i, value ->
            drawRect(
                if (value >= 0) good else bad,
                Offset(i * step + step * 0.15f, minOf(y(value), y(0f))),
                Size(step * 0.7f, kotlin.math.abs(y(value) - y(0f))),
            )
        }
        drawLine(axis, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.dp.toPx())
    }
}

/** A ring, one slice per part, clockwise from the top. The list beside it has the figures. */
@Composable
internal fun Donut(parts: List<BigDecimal>, colors: List<Color>, description: String) {
    Canvas(
        Modifier.size(160.dp).semantics { contentDescription = description }
    ) {
        val total = parts.sumOf { it.toDouble() }
        if (total <= 0) return@Canvas
        val width = 24.dp.toPx()
        val ring = Size(size.width - width, size.height - width)
        var angle = -90f
        parts.forEachIndexed { i, part ->
            val sweep = (360 * part.toDouble() / total).toFloat()
            val gap = if (sweep > 5f) 1f else 0f
            drawArc(colors[i % colors.size], angle + gap / 2, sweep - gap, false,
                Offset(width / 2, width / 2), ring, style = Stroke(width))
            angle += sweep
        }
    }
}
