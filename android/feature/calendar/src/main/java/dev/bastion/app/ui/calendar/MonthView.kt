package dev.bastion.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bastion.feature.calendar.R
import dev.bastion.app.ui.dateText
import java.time.LocalDate
import java.time.YearMonth

/** Arrows with the month and year pickers between them. */
@Composable
internal fun MonthBar(data: CalendarData, month: YearMonth, onShow: (YearMonth) -> Unit,
                      onStep: (Long) -> Unit) {
    val months = stringArrayResource(R.array.calendar_months)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        IconButton(onClick = { onStep(-1) }, enabled = month > data.firstMonth) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                stringResource(R.string.calendar_month_before))
        }
        Spacer(Modifier.weight(1f))
        Picker(
            label = months[month.monthValue - 1],
            options = (1..12).toList(),
            text = { months[it - 1] },
            enabled = { month.withMonth(it) in data.firstMonth..data.lastMonth },
            onPick = { onShow(month.withMonth(it)) },
        )
        Picker(
            label = month.year.toString(),
            options = (data.lastMonth.year downTo data.firstMonth.year).toList(),
            text = { it.toString() },
            enabled = { true },
            // The view model keeps the month inside the allowed range.
            onPick = { onShow(month.withYear(it)) },
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { onStep(1) }, enabled = month < data.lastMonth) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,
                stringResource(R.string.calendar_month_after))
        }
    }
}

@Composable
private fun Picker(label: String, options: List<Int>, text: (Int) -> String,
                   enabled: (Int) -> Boolean, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(text(option)) },
                    enabled = enabled(option),
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

@Composable
internal fun WeekdayHeader() {
    Row(Modifier.fillMaxWidth()) {
        stringArrayResource(R.array.calendar_weekdays).forEach {
            Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A swipe to the left brings the month after, to the right the month before. */
internal fun Modifier.monthSwipe(onStep: (Long) -> Unit): Modifier = composed {
    val step by rememberUpdatedState(onStep)
    pointerInput(Unit) {
        val needed = 48.dp.toPx()
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = {
                if (moved <= -needed) step(1) else if (moved >= needed) step(-1)
            },
            onHorizontalDrag = { change, amount ->
                change.consume()
                moved += amount
            },
        )
    }
}

/** Weeks from Sunday to Saturday. Always six rows, so the page does not jump. */
@Composable
internal fun MonthGrid(data: CalendarData, month: YearMonth, picked: LocalDate?,
                       onPick: (LocalDate) -> Unit) {
    val before = month.atDay(1).dayOfWeek.value % 7
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (week in 0 until 6) {
            Row(Modifier.fillMaxWidth()) {
                for (column in 0 until 7) {
                    val number = week * 7 + column - before + 1
                    if (number in 1..month.lengthOfMonth()) {
                        DayCell(data, month.atDay(number), picked, onPick, Modifier.weight(1f))
                    } else {
                        Spacer(Modifier.weight(1f).height(44.dp))
                    }
                }
            }
        }
    }
}

/** Whether two days belong to the same band. */
private fun sameBand(a: Day, b: Day): Boolean = when (a) {
    is Day.Rented -> b is Day.Rented && a.tenant.id == b.tenant.id
    else -> a == b
}

@Composable
private fun DayCell(data: CalendarData, date: LocalDate, picked: LocalDate?,
                    onPick: (LocalDate) -> Unit, modifier: Modifier) {
    val day = data.day(date)
    val scheme = MaterialTheme.colorScheme
    val (fill, ink) = when (day) {
        is Day.Rented -> tint(data, day.tenant.id) to Color.White
        Day.Empty -> scheme.error to scheme.onError
        Day.Outside -> Color.Transparent to scheme.onSurfaceVariant
    }
    // Round only where the stay or the break really starts and ends: a band that goes
    // on in the next week or month stays square there.
    val start = if (sameBand(day, data.day(date.minusDays(1)))) 0.dp else 22.dp
    val end = if (sameBand(day, data.day(date.plusDays(1)))) 0.dp else 22.dp
    val shape = RoundedCornerShape(
        topStart = start, bottomStart = start, topEnd = end, bottomEnd = end)
    val outline = when (date) {
        picked -> 3.dp
        data.today -> 2.dp
        else -> null
    }
    val spoken = dateText(date) + when (day) {
        is Day.Rented -> ", " + day.tenant.name
        Day.Empty -> ", " + stringResource(R.string.calendar_empty)
        Day.Outside -> ""
    }
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(fill)
            .then(if (outline != null) Modifier.border(outline, scheme.onSurface, shape)
                  else Modifier)
            .clickable { onPick(date) }
            .semantics {
                contentDescription = spoken
                selected = date == picked
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(date.dayOfMonth.toString(), color = ink,
            fontWeight = if (date == data.today) FontWeight.Bold else null)
    }
}

internal fun tint(data: CalendarData, tenantId: String?): Color =
    data.tints[tenantId.orEmpty()]?.let { Color(it) } ?: Color.Gray
