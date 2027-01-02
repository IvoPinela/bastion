package dev.bastion.app.ui.works

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.works.Expense
import dev.bastion.app.domain.works.LineKind
import dev.bastion.app.domain.works.plainRate
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.works.Works
import dev.bastion.feature.works.R

@Composable
internal fun ExpensesTab(model: WorksViewModel, state: WorksState, works: Works) = Page {
    if (works.expenses.isEmpty()) {
        item { Text(stringResource(R.string.works_no_expenses)) }
        return@Page
    }
    val shown = model.shown(state)
    item {
        OutlinedTextField(
            value = state.query,
            onValueChange = model::search,
            label = { Text(stringResource(R.string.works_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { model.search("") }) {
                        Icon(Icons.Filled.Clear, stringResource(R.string.works_clear))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    item {
        val all = stringResource(R.string.works_all_rooms)
        Picker<String?>(
            label = stringResource(R.string.works_room),
            options = listOf<kotlin.Pair<String?, String>>(null to all) +
                works.rooms.map { it.id to it.name },
            selected = state.roomFilter,
            onSelect = model::filterRoom,
        )
    }
    item {
        val options = mutableListOf<kotlin.Pair<LineKind?, String>>(
            null to stringResource(R.string.works_all_kinds),
        )
        LineKind.entries.forEach { options.add(it to kindName(it)) }
        Picker(
            label = stringResource(R.string.works_kind),
            options = options,
            selected = state.kindFilter,
            onSelect = model::filterKind,
        )
    }
    if (shown.isEmpty()) {
        item { Text(stringResource(R.string.works_no_match)) }
    } else {
        item {
            Muted(
                stringResource(R.string.works_shown, shown.size, money(shown.sumOf { it.total })),
            )
            if (state.roomFilter != null || state.kindFilter != null) {
                Muted(stringResource(R.string.works_whole_invoice))
            }
        }
    }
    items(shown, key = { it.id }) { ExpenseCard(model, works, it) }
}

@Composable
private fun ExpenseCard(model: WorksViewModel, works: Works, expense: Expense) {
    val names = works.rooms.associate { it.id to it.name }
    val noRoom = stringResource(R.string.works_no_room)
    val where = expense.lines.map { names[it.roomId] ?: noRoom }.distinct().joinToString(", ")
    val invoice = stringResource(
        if (expense.attachments.isEmpty()) R.string.works_no_invoice
        else R.string.works_invoice_attached,
    )
    FloatCard(onClick = { model.open(expense.id) }, modifier = Modifier.fillMaxWidth()) {
        ListItem(
            overlineContent = { Text(dateText(expense.spentOn)) },
            headlineContent = { Text(expense.supplier) },
            supportingContent = {
                Text(
                    stringResource(R.string.works_where_vat, where, money(expense.vat)) + "\n" + invoice,
                )
            },
            trailingContent = {
                Text(money(expense.total), style = MaterialTheme.typography.titleMedium)
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
internal fun ExpenseDetail(model: WorksViewModel, state: WorksState, works: Works, expense: Expense) = Page {
    val rooms = works.rooms.associate { it.id to it.name }
    val materials = works.materials.associate { it.id to it.name }
    item {
        Section {
            Muted(dateText(expense.spentOn))
            expense.lines.forEach { line ->
                val what = listOfNotNull(
                    rooms[line.roomId] ?: stringResource(R.string.works_no_room),
                    kindName(line.kind),
                    materials[line.materialId],
                ).joinToString(" \u00B7 ")
                Text(what, style = MaterialTheme.typography.titleSmall)
                if (line.description.isNotBlank()) Text(line.description)
                Figure(stringResource(R.string.works_before_vat), money(line.net))
                Figure(
                    stringResource(R.string.works_vat_at, plainRate(line.vatRate) + "%"),
                    money(line.vat),
                )
                HorizontalDivider()
            }
            Figure(stringResource(R.string.works_total), money(expense.total))
            expense.note?.let { Muted(it) }
        }
    }
    item {
        Section(stringResource(R.string.works_invoice)) {
            if (expense.attachments.isEmpty()) Muted(stringResource(R.string.works_no_invoice))
            expense.attachments.forEach { file ->
                OutlinedButton(onClick = { model.openFile(expense.id, file.id) }) {
                    Text(stringResource(R.string.works_open_named, file.name))
                }
            }
        }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.edit(expense) }, enabled = !state.busy) {
                Icon(Icons.Filled.Edit, null)
                Text(stringResource(R.string.works_edit))
            }
            OutlinedButton(onClick = { model.ask(Dialog.DeleteExpense(expense)) }, enabled = !state.busy) {
                Icon(Icons.Filled.Delete, null)
                Text(stringResource(R.string.works_delete))
            }
        }
    }
}
