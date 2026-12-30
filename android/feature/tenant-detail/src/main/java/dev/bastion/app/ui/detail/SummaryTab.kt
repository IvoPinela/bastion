package dev.bastion.app.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.Payer
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.ZERO
import dev.bastion.app.domain.result
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import java.math.BigDecimal
import java.time.LocalDate

private fun total(events: List<TenantEvent>): BigDecimal =
    events.fold(ZERO) { sum, e -> sum + e.amount }

@Composable
internal fun SummaryTab(state: DetailState.Content, today: LocalDate, contact: ContactActions,
                        onFiles: () -> Unit) {
    val tenant = state.tenant
    val figures = result(tenant, today, state.events)
    val repairs = state.events.filter { it.kind == EventKind.REPAIR }
    val open = repairs.filter { !it.fixed }
    val payments = state.events.filter { it.kind == EventKind.PAYMENT }
    val contacts = state.events.filter { it.kind == EventKind.CONTACT }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section(stringResource(R.string.detail_result)) {
            Figure(stringResource(R.string.detail_profit), money(figures.profit), strong = true)
            HorizontalDivider()
            Figure(stringResource(R.string.detail_collected), money(figures.collected))
            Figure(stringResource(R.string.detail_kept), money(figures.kept))
            Figure(stringResource(R.string.detail_costs), money(figures.costs))
            Figure(stringResource(R.string.detail_months), figures.months.toString())
        }

        Section(stringResource(R.string.detail_contract)) {
            Figure(stringResource(R.string.detail_came_in), dateText(tenant.start))
            Figure(stringResource(R.string.detail_left),
                tenant.end?.let(::dateText) ?: stringResource(R.string.detail_still_here))
            Figure(stringResource(R.string.detail_rent), money(tenant.rent))
            Figure(stringResource(R.string.detail_deposit), money(tenant.deposit))
            Figure(stringResource(R.string.detail_deposit_returned),
                money(tenant.depositReturned))
            Figure(stringResource(R.string.detail_monthly_costs), money(tenant.monthlyCosts))
            Figure(stringResource(R.string.detail_unpaid_months), tenant.unpaidMonths.toString())
            Figure(stringResource(R.string.detail_other_repairs), money(tenant.repairs))
            if (tenant.note.isNotBlank()) Text(tenant.note)
            ContactButtons(tenant.phone, tenant.email, contact)
        }

        Section(stringResource(R.string.detail_records)) {
            Figure(stringResource(R.string.detail_people_count), state.people.size.toString())
            Figure(stringResource(R.string.detail_repair_count), repairs.size.toString())
            Figure(stringResource(R.string.detail_open_count), open.size.toString())
            Figure(stringResource(R.string.detail_payment_count), payments.size.toString())
            Figure(stringResource(R.string.detail_payment_total), money(total(payments)))
            Figure(stringResource(R.string.detail_contact_count), contacts.size.toString())
            contacts.firstOrNull()?.let {
                Figure(stringResource(R.string.detail_last_contact), dateText(it.happened))
            }
        }

        Section(stringResource(R.string.detail_open_problems)) {
            if (open.isEmpty()) Text(stringResource(R.string.detail_no_open))
            open.forEach { event ->
                Figure(
                    listOf(event.item.ifBlank { stringResource(R.string.detail_kind_repair) },
                        event.place).filter { it.isNotBlank() }.joinToString(" · "),
                    dateText(event.happened),
                )
            }
        }

        val noRoom = stringResource(R.string.detail_room_not_said)
        Breakdown(
            stringResource(R.string.detail_by_cause),
            repairs.groupBy { stringResource(it.cause.label) },
        )
        Breakdown(
            stringResource(R.string.detail_by_room),
            repairs.groupBy { it.place.trim().ifBlank { noRoom } },
        )

        Section(stringResource(R.string.detail_paid_by)) {
            val all = total(repairs)
            Payer.entries.forEach { payer ->
                val paid = total(repairs.filter { it.paidBy == payer })
                Bar(stringResource(payer.label), money(paid),
                    if (all.signum() == 0) 0f else paid.toFloat() / all.toFloat())
            }
        }

        Button(onClick = onFiles, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Folder, null, Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.detail_files))
        }
    }
}

/** Bars by cost, or by number of repairs while no cost is written. */
@Composable
private fun Breakdown(title: String, groups: Map<String, List<TenantEvent>>) {
    Section(title) {
        if (groups.isEmpty()) Text(stringResource(R.string.detail_no_repairs))
        val byCost = groups.values.any { total(it).signum() > 0 }
        fun weight(events: List<TenantEvent>): Float =
            if (byCost) total(events).toFloat() else events.size.toFloat()
        val largest = groups.values.maxOfOrNull { weight(it) } ?: 0f
        groups.entries.sortedByDescending { weight(it.value) }.forEach { (label, events) ->
            Bar(
                label,
                stringResource(R.string.detail_count_cost, events.size, money(total(events))),
                if (largest == 0f) 0f else weight(events) / largest,
            )
        }
    }
}
