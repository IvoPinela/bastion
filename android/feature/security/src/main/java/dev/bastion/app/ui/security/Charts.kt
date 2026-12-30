package dev.bastion.app.ui.security

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.feature.security.R

/** One segment per check; the first [passed] are filled. */
@Composable
internal fun Gauge(passed: Int, total: Int, color: Color) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val words = stringResource(R.string.security_gauge_words, passed, total)
    Box(Modifier.size(200.dp, 160.dp).semantics { contentDescription = words },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(200.dp, 160.dp)) {
            val part = 240f / total
            val corner = Offset(10.dp.toPx(), 10.dp.toPx())
            val box = Size(180.dp.toPx(), 180.dp.toPx())
            repeat(total) { index ->
                val filled = index < passed
                drawArc(
                    color = if (filled) color else track,
                    startAngle = 150f + part * index + 2.5f,
                    sweepAngle = part - 5f,
                    useCenter = false,
                    topLeft = corner,
                    size = box,
                    style = Stroke(if (filled) 16.dp.toPx() else 4.dp.toPx()),
                )
            }
        }
        Text("$passed/$total", style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold)
    }
}

/** Known devices as a solid ring, the rest as a dashed one. */
@Composable
internal fun Donut(known: Int, unknown: Int) {
    val solid = MaterialTheme.colorScheme.primary
    val dashed = MaterialTheme.colorScheme.tertiary
    Text(
        if (unknown > 0) stringResource(R.string.security_donut_unknown, unknown, known + unknown)
        else stringResource(R.string.security_donut_all),
        fontWeight = FontWeight.SemiBold,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(100.dp)) {
                val total = known + unknown
                if (total == 0) return@Canvas
                val first = 360f * known / total
                val width = 18.dp.toPx()
                drawArc(solid, -90f, first, useCenter = false, style = Stroke(width))
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 3.dp.toPx()))
                drawArc(dashed, -90f + first, 360f - first, useCenter = false,
                    style = Stroke(width, pathEffect = dash))
            }
            Text("${known + unknown}", style = MaterialTheme.typography.headlineMedium)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("━━  " + stringResource(R.string.security_marked_known, known), color = solid)
            Text("╍╍  " + stringResource(R.string.security_not_yet_known, unknown), color = dashed)
        }
    }
}

internal data class Bar(val icon: ImageVector, val label: String, val value: Int, val color: Color)

/** All on one scale that starts at zero; the figure is written beside each. */
@Composable
internal fun Bars(items: List<Bar>) {
    val most = items.maxByOrNull { it.value }
    val top = most?.value ?: 0
    Text(
        if (most != null && top > 0) {
            stringResource(R.string.security_most_common, most.label, top)
        } else {
            stringResource(R.string.security_nothing_report)
        },
        fontWeight = FontWeight.SemiBold,
    )
    items.forEach { item ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(item.icon, null, Modifier.size(18.dp), item.color)
                Text(item.label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("${item.value}", fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(
                progress = { if (top == 0) 0f else item.value.toFloat() / top },
                modifier = Modifier.fillMaxWidth(),
                color = item.color,
            )
        }
    }
}
