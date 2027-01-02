package dev.bastion.app.ui.tenants

import dev.bastion.app.ui.FloatCard
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bastion.feature.tenants.R
import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.ZERO
import dev.bastion.app.domain.result
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val MONTH = DateTimeFormatter.ofPattern("MM/uuuu")

@Composable
private fun profitText(profit: BigDecimal): String =
    if (profit.signum() >= 0) stringResource(R.string.tenants_profit, money(profit))
    else stringResource(R.string.tenants_loss, money(profit.negate()))

@Composable
private fun profitColour(profit: BigDecimal): Color =
    if (profit.signum() >= 0) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.error

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SummaryCard(content: TenantsState.Content, today: LocalDate) {
    val results = content.tenants.map { result(it, today, content.events) }
    val total = results.fold(ZERO) { sum, r -> sum + r.profit }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.tenants_all_together),
                style = MaterialTheme.typography.labelLarge)
            Text(profitText(total), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = profitColour(total))
            Line(stringResource(R.string.tenants_title), content.tenants.size.toString())
            Line(stringResource(R.string.tenants_months_rented),
                results.sumOf { it.months }.toString())
        }
    }
}

/** One bar per tenant on the same time axis, from the first arrival until today. */
@Composable
internal fun TimelineCard(tenants: List<Tenant>, tint: Map<String, Long>, today: LocalDate,
                          onPick: (String) -> Unit) {
    val first = tenants.minOfOrNull { it.start } ?: return
    val span = ChronoUnit.DAYS.between(first, today).coerceAtLeast(1).toFloat()
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(durationMillis = 900)) }
    val track = MaterialTheme.colorScheme.surfaceVariant

    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.tenants_timeline),
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.tenants_timeline_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            tenants.sortedBy { it.start }.forEach { tenant ->
                val id = tenant.id.orEmpty()
                val from = (ChronoUnit.DAYS.between(first, tenant.start) / span).coerceIn(0f, 1f)
                val until = minOf(tenant.end ?: today, today)
                val to = (ChronoUnit.DAYS.between(first, until) / span).coerceIn(from, 1f)
                val colour = tint[id]?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
                Column(Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = 8.dp)) {
                    Text(tenant.name, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                        val round = CornerRadius(6.dp.toPx())
                        drawRoundRect(track, cornerRadius = round)
                        val least = 4.dp.toPx()
                        val left = (size.width * from).coerceAtMost(size.width - least)
                        val width = (size.width * (to - from)).coerceAtLeast(least) * grow.value
                        drawRoundRect(colour, Offset(left, 0f), Size(width, size.height), round)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(first.format(MONTH), style = MaterialTheme.typography.labelSmall)
                Text(today.format(MONTH), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun TenantCard(
    tenant: Tenant,
    colour: Long?,
    people: Int,
    events: List<TenantEvent>,
    today: LocalDate,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val figures = result(tenant, today, events)
    val repairs = events.filter { it.kind == EventKind.REPAIR }
    val repairsCost = repairs.fold(ZERO) { sum, e -> sum + e.amount }
    val waiting = repairs.count { !it.fixed }
    val contacts = events.count { it.kind == EventKind.CONTACT }
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "expand")
    val dot = colour?.let { Color(it) } ?: MaterialTheme.colorScheme.primary

    FloatCard(onClick = onToggle, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(dot, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(tenant.name, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                Icon(
                    Icons.Filled.ExpandMore,
                    stringResource(if (expanded) R.string.tenants_show_less
                        else R.string.tenants_show_more),
                    Modifier.rotate(turn),
                )
            }
            val until = tenant.end?.let { dateText(it) } ?: stringResource(R.string.tenants_today)
            Text(
                stringResource(R.string.tenants_period, dateText(tenant.start), until) + " · " +
                    pluralStringResource(R.plurals.tenants_months, figures.months, figures.months),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(profitText(figures.profit), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, color = profitColour(figures.profit))
            if (waiting > 0) {
                Text(pluralStringResource(R.plurals.tenants_waiting, waiting, waiting),
                    color = MaterialTheme.colorScheme.error)
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Line(stringResource(R.string.tenants_people), people.toString())
                    Line(stringResource(R.string.tenants_contacts), contacts.toString())
                    Line(stringResource(R.string.tenants_repairs),
                        "${repairs.size} · ${money(repairsCost)}")
                    Line(stringResource(R.string.tenants_waiting_label), waiting.toString())
                    Line(stringResource(R.string.tenants_rent_received), money(figures.collected))
                    Line(stringResource(R.string.tenants_costs), money(figures.costs))
                    Line(stringResource(R.string.tenants_deposit_paid), money(tenant.deposit))
                    if (tenant.end != null) {
                        Line(stringResource(R.string.tenants_deposit_kept), money(figures.kept))
                    } else {
                        Line(stringResource(R.string.tenants_deposit_holding),
                            money((tenant.deposit - tenant.depositReturned).max(ZERO)))
                    }
                    if (tenant.unpaidMonths > 0) {
                        Line(stringResource(R.string.tenants_unpaid), tenant.unpaidMonths.toString())
                    }
                    if (tenant.phone.isNotBlank()) {
                        Line(stringResource(R.string.tenants_phone), tenant.phone)
                    }
                    if (tenant.email.isNotBlank()) {
                        Line(stringResource(R.string.tenants_email), tenant.email)
                    }
                    if (tenant.note.isNotBlank()) {
                        Text(tenant.note, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = onOpen) { Text(stringResource(R.string.tenants_open)) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onEdit) {
                            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.tenants_edit))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete,
                                stringResource(R.string.tenants_delete_name, tenant.name),
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
