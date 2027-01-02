package dev.bastion.app.ui.finance

import dev.bastion.app.domain.withEuro
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bastion.app.ui.money
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** One line of a chart: (years from today, value) points. The dash tells lines apart. */
internal data class Series(
    val name: String,
    val points: List<Pair<Double, BigDecimal>>,
    val color: Color,
    val dash: List<Float>? = null,
)

internal fun yearly(values: List<BigDecimal>, first: Int = 0) =
    values.mapIndexed { i, v -> (i + first).toDouble() to v }

/** Money in a few characters, for axes and bars. */
private fun short(value: Double): String {
    val sign = if (value < 0) "-" else ""
    val size = abs(value)
    fun one(v: Double) = String.format(Locale.getDefault(), "%.1f", v)
    return sign + withEuro(when {
        size >= 1_000_000 -> one(size / 1_000_000) + "M"
        size >= 1_000 -> one(size / 1_000) + "k"
        else -> String.format(Locale.getDefault(), "%.0f", size)
    })
}

/** The line's value at [x], between its points; null outside it. */
private fun valueAt(points: List<Pair<Double, BigDecimal>>, x: Int): BigDecimal? {
    if (points.isEmpty() || x < points.first().first - 0.5 || x > points.last().first + 0.5) {
        return null
    }
    for ((a, b) in points.zipWithNext()) {
        if (x >= a.first && x <= b.first && b.first != a.first) {
            val share = BigDecimal.valueOf((x - a.first) / (b.first - a.first))
            return (a.second + (b.second - a.second) * share)
                .setScale(2, java.math.RoundingMode.HALF_UP)
        }
    }
    return points.minBy { abs(it.first - x) }.second
}

private fun DrawScope.label(measurer: TextMeasurer, text: String, x: Float, y: Float,
                            color: Color, align: Float) {
    val laid = measurer.measure(text, TextStyle(fontSize = 11.sp, color = color))
    drawText(laid, topLeft = Offset(
        (x - laid.size.width * align).coerceIn(0f, maxOf(size.width - laid.size.width, 0f)),
        y - laid.size.height / 2f,
    ))
}

/**
 * Lines over the years. A tap, a drag or the slider picks a year, and the figures of that
 * year are written under the chart. [sentence] says what they mean, in series order.
 */
@Composable
internal fun LineChart(
    series: List<Series>,
    description: String,
    initial: Int? = null,
    sentence: (@Composable (Int, List<BigDecimal?>) -> String)? = null,
) {
    val xs = series.flatMap { s -> s.points.map { it.first } }
    if (xs.isEmpty()) return
    val first = floor(xs.min() + 0.5).toInt()
    val last = maxOf(floor(xs.max() + 0.5).toInt(), first + 1)
    var picked by rememberSaveable { mutableIntStateOf(initial ?: last) }
    val year = picked.coerceIn(first, last)
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val range by rememberUpdatedState(first to last)

    fun pick(x: Float, width: Float, gutter: Float) {
        if (width <= gutter) return
        val share = (x - gutter) / (width - gutter)
        val (from, to) = range
        picked = (from + share * (to - from)).roundToInt().coerceIn(from, to)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        sentence?.let {
            Text(it(year, series.map { s -> valueAt(s.points, year) }),
                style = MaterialTheme.typography.titleSmall)
        }
        Canvas(
            Modifier.fillMaxWidth().height(220.dp)
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    detectTapGestures { pick(it.x, size.width.toFloat(), 52.dp.toPx()) }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        pick(change.position.x, size.width.toFloat(), 52.dp.toPx())
                    }
                },
        ) {
            val values = series.flatMap { s -> s.points.map { it.second.toDouble() } }
            val top = maxOf(values.max(), 0.0)
            val bottom = minOf(values.min(), 0.0)
            val span = (top - bottom).takeIf { it != 0.0 } ?: 1.0
            val gutter = 52.dp.toPx()
            val plot = size.height - 20.dp.toPx()
            val head = 8.dp.toPx()
            fun y(v: Double) = (head + (plot - head) * (top - v) / span).toFloat()
            fun x(at: Double) =
                (gutter + (size.width - gutter - 6.dp.toPx()) * (at - first) / (last - first)).toFloat()

            val levels = if (bottom < 0 && top > 0) listOf(top, 0.0, bottom)
            else listOf(top, (top + bottom) / 2, bottom)
            levels.forEach {
                drawLine(grid, Offset(gutter, y(it)), Offset(size.width, y(it)))
                label(measurer, short(it), 0f, y(it), ink, 0f)
            }
            series.forEach { line ->
                if (line.points.size < 2) return@forEach
                val path = Path()
                line.points.forEachIndexed { i, (at, v) ->
                    if (i == 0) path.moveTo(x(at), y(v.toDouble()))
                    else path.lineTo(x(at), y(v.toDouble()))
                }
                drawPath(path, line.color, style = Stroke(
                    width = 3.dp.toPx(),
                    pathEffect = line.dash?.let {
                        PathEffect.dashPathEffect(it.map { d -> d.dp.toPx() }.toFloatArray())
                    },
                ))
            }
            val now = LocalDate.now().year
            (0..4).map { (first + (last - first) * it / 4.0).roundToInt() }.distinct()
                .forEach {
                    val align = if (it == first) 0f else if (it == last) 1f else 0.5f
                    label(measurer, "${now + it}", x(it.toDouble()), size.height - 7.dp.toPx(),
                        ink, align)
                }
            drawLine(ink, Offset(x(year.toDouble()), 0f), Offset(x(year.toDouble()), plot))
            series.forEach { line ->
                valueAt(line.points, year)?.let {
                    drawCircle(line.color, 4.dp.toPx(), Offset(x(year.toDouble()), y(it.toDouble())))
                }
            }
        }
        Note(stringResource(R.string.finance_chart_hint))
        Slider(
            value = year.toFloat(),
            onValueChange = { picked = it.roundToInt() },
            valueRange = first.toFloat()..last.toFloat(),
            steps = maxOf(last - first - 1, 0),
        )
        Note((LocalDate.now().year + year).toString())
        series.forEach { line ->
            valueAt(line.points, year)?.let {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val mark = when {
                        line.dash == null -> "━━"
                        line.dash.first() < 5f -> "┈┈"
                        else -> "╍╍"
                    }
                    Text(mark, color = line.color)
                    Text(line.name, Modifier.weight(1f))
                    Text(money(it))
                }
            }
        }
    }
}

/** One bar a year ahead, its figure at the end and its year underneath. */
@Composable
internal fun YearBars(values: List<BigDecimal>, description: String) {
    if (values.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val gain = MaterialTheme.colorScheme.primary
    val loss = MaterialTheme.colorScheme.error
    Canvas(
        Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = description },
    ) {
        val top = maxOf(values.maxOf { it.toDouble() }, 0.0)
        val bottom = minOf(values.minOf { it.toDouble() }, 0.0)
        val span = (top - bottom).takeIf { it != 0.0 } ?: 1.0
        val head = 16.dp.toPx()
        val plot = size.height - 36.dp.toPx()
        fun y(v: Double) = (head + (plot - head) * (top - v) / span).toFloat()
        val step = size.width / values.size
        val every = maxOf(1, ceil(42.dp.toPx() / step).toInt())
        values.forEachIndexed { i, value ->
            val v = value.toDouble()
            val middle = i * step + step / 2
            drawRect(
                if (v >= 0) gain else loss,
                topLeft = Offset(i * step + step * 0.15f, minOf(y(v), y(0.0))),
                size = Size(step * 0.7f, abs(y(v) - y(0.0))),
            )
            if (i % every == 0) {
                label(measurer, short(v), middle,
                    if (v >= 0) y(v) - 8.dp.toPx() else y(v) + 8.dp.toPx(), ink, 0.5f)
                label(measurer, "${LocalDate.now().year + i + 1}", middle,
                    size.height - 7.dp.toPx(), ink, 0.5f)
            }
        }
        drawLine(ink, Offset(0f, y(0.0)), Offset(size.width, y(0.0)))
    }
}
