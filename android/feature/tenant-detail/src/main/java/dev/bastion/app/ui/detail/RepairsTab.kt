package dev.bastion.app.ui.detail

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RepairsTab(events: List<TenantEvent>, onDelete: (TenantEvent, String) -> Unit) {
    var openOnly by rememberSaveable { mutableStateOf(false) }
    val repairs = events.filter { it.kind == EventKind.REPAIR && (!openOnly || !it.fixed) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = LIST_PADDING,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !openOnly, onClick = { openOnly = false },
                    label = { Text(stringResource(R.string.detail_filter_all)) })
                FilterChip(selected = openOnly, onClick = { openOnly = true },
                    label = { Text(stringResource(R.string.detail_filter_open)) })
            }
        }
        if (repairs.isEmpty()) {
            item {
                Text(stringResource(
                    if (openOnly) R.string.detail_no_open else R.string.detail_no_repairs))
            }
        }
        items(repairs) { event ->
            val name = event.item.ifBlank { stringResource(R.string.detail_kind_repair) }
            FloatCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CardHeader(name, dateText(event.happened),
                        onDelete = { onDelete(event, name) })
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val colour = if (event.fixed) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        Icon(if (event.fixed) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                            null, tint = colour)
                        Text(stringResource(
                            if (event.fixed) R.string.detail_solved
                            else R.string.detail_not_solved), color = colour)
                    }
                    val notSaid = stringResource(R.string.detail_not_said)
                    Figure(stringResource(R.string.detail_where), event.place.ifBlank { notSaid })
                    Figure(stringResource(R.string.detail_why), stringResource(event.cause.label))
                    Figure(stringResource(R.string.detail_cost), money(event.amount))
                    Figure(stringResource(R.string.detail_who_paid),
                        stringResource(event.paidBy.label))
                    if (event.detail.isNotBlank()) Text(event.detail)
                }
            }
        }
    }
}
