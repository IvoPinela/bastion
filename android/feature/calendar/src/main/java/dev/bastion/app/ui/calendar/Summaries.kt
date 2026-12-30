package dev.bastion.app.ui.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.feature.calendar.R
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Legend(data: CalendarData) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        data.byStart.forEach { LegendItem(tint(data, it.id), it.name) }
        LegendItem(MaterialTheme.colorScheme.error, stringResource(R.string.calendar_empty))
    }
}

@Composable
private fun LegendItem(colour: Color, name: String) {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Swatch(colour)
        Text(name, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Swatch(colour: Color) {
    Box(Modifier.size(12.dp).background(colour, CircleShape))
}

/** Who was there on the day that was tapped. */
@Composable
internal fun PickedDay(data: CalendarData, date: LocalDate, onOpen: (String) -> Unit) {
    Section {
        Heading(dateText(date))
        val there = data.allOn(date)
        if (there.isEmpty()) {
            Text(stringResource(
                if (data.day(date) == Day.Empty) R.string.calendar_day_empty
                else R.string.calendar_day_outside))
        }
        there.forEach { tenant ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Swatch(tint(data, tenant.id))
                Column(Modifier.weight(1f)) {
                    Text(tenant.name, fontWeight = FontWeight.SemiBold)
                    val end = tenant.end
                    Text(
                        if (end == null) {
                            stringResource(R.string.calendar_since, dateText(tenant.start))
                        } else {
                            stringResource(R.string.calendar_range, dateText(tenant.start),
                                dateText(end))
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                tenant.id?.let { id ->
                    FilledTonalButton(onClick = { onOpen(id) }) {
                        Text(stringResource(R.string.calendar_open))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MonthFigures(data: CalendarData, month: YearMonth) {
    val (rented, empty) = data.count(month)
    Section {
        Heading(stringResource(R.string.calendar_this_month,
            stringArrayResource(R.array.calendar_months)[month.monthValue - 1], month.year))
        Figure(stringResource(R.string.calendar_rented_days), rented.toString())
        Figure(stringResource(R.string.calendar_empty_days), empty.toString())
    }
}

/** Twelve small bars, one day after another. A tap opens that month. */
@Composable
internal fun YearView(data: CalendarData, shown: YearMonth, onShow: (YearMonth) -> Unit) {
    val names = stringArrayResource(R.array.calendar_months_short)
    val scheme = MaterialTheme.colorScheme
    Section {
        Heading(stringResource(R.string.calendar_year_view, shown.year))
        for (number in 1..12) {
            val month = YearMonth.of(shown.year, number)
            val allowed = month >= data.firstMonth && month <= data.lastMonth
            val colours = (1..month.lengthOfMonth()).map {
                when (val day = data.day(month.atDay(it))) {
                    is Day.Rented -> tint(data, day.tenant.id)
                    Day.Empty -> scheme.error
                    Day.Outside -> scheme.outlineVariant
                }
            }
            val (rented, empty) = data.count(month)
            val spoken = stringResource(R.string.calendar_month_summary,
                stringArrayResource(R.array.calendar_months)[number - 1], rented, empty)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .clickable(enabled = allowed) { onShow(month) }
                    .semantics(mergeDescendants = true) { contentDescription = spoken },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    names[number - 1],
                    Modifier.width(44.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (month == shown) FontWeight.Bold else null,
                    color = if (allowed) scheme.onSurface else scheme.outline,
                )
                Canvas(
                    Modifier
                        .weight(1f)
                        .height(if (month == shown) 18.dp else 12.dp)
                        .clip(RoundedCornerShape(6.dp)),
                ) {
                    val width = size.width / colours.size
                    colours.forEachIndexed { i, colour ->
                        // One pixel over, so no seam shows between days.
                        drawRect(colour, Offset(i * width, 0f), Size(width + 1f, size.height))
                    }
                }
            }
        }
    }
}

@Composable
internal fun Breaks(data: CalendarData, year: Int) {
    Section {
        Heading(stringResource(R.string.calendar_breaks))
        Figure(stringResource(R.string.calendar_empty_in_year, year),
            data.emptyDaysIn(year).toString())
        Figure(stringResource(R.string.calendar_empty_in_total), data.emptyDaysInTotal.toString())
        data.rentNotReceived()?.let {
            Text(stringResource(R.string.calendar_not_received, money(it)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider()
        if (data.breaks.isEmpty()) {
            Text(stringResource(R.string.calendar_no_breaks))
        }
        data.breaks.asReversed().forEach {
            Figure(
                stringResource(R.string.calendar_range, dateText(it.first), dateText(it.last)),
                pluralStringResource(R.plurals.calendar_days, it.days, it.days),
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

/** A label with its figure at the end of the line. */
@Composable
private fun Figure(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}
