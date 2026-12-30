package dev.bastion.app.ui.works

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.works.RoomBalance
import dev.bastion.app.ui.money
import dev.bastion.feature.works.R
import java.math.BigDecimal

internal data class Slice(val label: String, val value: BigDecimal, val detail: String)

@Composable
private fun palette(): List<Color> = with(MaterialTheme.colorScheme) {
    listOf(primary, tertiary, secondary, error, outline)
}

@Composable
private fun Swatch(color: Color) {
    Canvas(Modifier.size(12.dp)) { drawCircle(color) }
}

/** A ring split by share, with its legend. */
@Composable
internal fun DonutChart(slices: List<Slice>) {
    val colors = palette()
    val total = slices.sumOf { it.value.toDouble() }
    if (total <= 0.0) return
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val width = 28.dp.toPx()
        val diameter = minOf(size.width, size.height) - width
        val corner = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
        var start = -90f
        slices.forEachIndexed { index, slice ->
            val sweep = (slice.value.toDouble() / total * 360).toFloat()
            drawArc(
                colors[index % colors.size], start, sweep, useCenter = false,
                topLeft = corner, size = Size(diameter, diameter), style = Stroke(width),
            )
            start += sweep
        }
    }
    slices.forEachIndexed { index, slice ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Swatch(colors[index % colors.size])
            Figure(slice.label, slice.detail)
        }
    }
}

/** Budget and spending of each room as two bars on a common scale. */
@Composable
internal fun RoomChart(rooms: List<RoomBalance>) {
    val budgetColor = MaterialTheme.colorScheme.outlineVariant
    val spentColor = MaterialTheme.colorScheme.primary
    val overColor = MaterialTheme.colorScheme.error
    val largest = rooms.maxOfOrNull {
        maxOf(it.balance.budget.toFloat(), it.balance.spent.total.toFloat())
    } ?: 0f
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Swatch(budgetColor)
        Muted(stringResource(R.string.works_budget))
        Swatch(spentColor)
        Muted(stringResource(R.string.works_spent))
        Swatch(overColor)
        Muted(stringResource(R.string.works_over_budget))
    }
    rooms.forEach { (room, balance) ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(room.name)
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                if (largest > 0f) {
                    val bar = size.height / 2 - 1.dp.toPx()
                    drawRect(budgetColor, size = Size(size.width * balance.budget.toFloat() / largest, bar))
                    drawRect(
                        if (balance.over) overColor else spentColor,
                        topLeft = Offset(0f, size.height - bar),
                        size = Size(size.width * balance.spent.total.toFloat() / largest, bar),
                    )
                }
            }
            Muted(
                stringResource(
                    R.string.works_spent_of,
                    money(balance.spent.total),
                    if (balance.isSet) money(balance.budget) else stringResource(R.string.works_not_set),
                ),
            )
        }
    }
}
