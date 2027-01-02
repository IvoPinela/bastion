package dev.bastion.app.ui.detail

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import java.math.BigDecimal
import java.time.LocalDate

private data class Line(val day: LocalDate, val label: Int, val amount: BigDecimal?,
                        val event: TenantEvent? = null)

/** Newest first, like history() in client/logic/tenants.py. */
private fun history(tenant: Tenant, events: List<TenantEvent>): List<Line> {
    val lines = mutableListOf(
        Line(tenant.start, R.string.detail_came_in, tenant.rent.takeIf { it.signum() != 0 }))
    if (tenant.deposit.signum() != 0) {
        lines += Line(tenant.start, R.string.detail_deposit_paid, tenant.deposit)
    }
    tenant.end?.let { end ->
        lines += Line(end, R.string.detail_left, null)
        if (tenant.depositReturned.signum() != 0) {
            lines += Line(end, R.string.detail_deposit_returned, tenant.depositReturned)
        }
    }
    lines += events.map {
        Line(it.happened, it.kind.label, it.amount.takeIf { a -> a.signum() != 0 }, it)
    }
    return lines.sortedByDescending { it.day }
}

@Composable
internal fun HistoryTab(state: DetailState.Content, onDelete: (TenantEvent, String) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = LIST_PADDING,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(history(state.tenant, state.events)) { line ->
            val label = stringResource(line.label)
            val event = line.event
            FloatCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CardHeader(
                        label,
                        dateText(line.day),
                        onDelete = event?.let {
                            { onDelete(it, "$label, ${dateText(line.day)}") }
                        },
                    )
                    line.amount?.let { Text(money(it)) }
                    if (event != null) {
                        val text = listOf(event.item, event.place, event.detail)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (text.isNotEmpty()) Text(text)
                        if (!event.fixed) Text(stringResource(R.string.detail_not_solved))
                    }
                }
            }
        }
    }
}
