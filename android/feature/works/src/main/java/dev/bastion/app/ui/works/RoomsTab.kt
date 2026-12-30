package dev.bastion.app.ui.works

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.works.Works
import dev.bastion.feature.works.R

@Composable
internal fun RoomsTab(model: WorksViewModel, works: Works) = Page {
    val summary = works.summary
    if (summary.rooms.isEmpty()) {
        item { Text(stringResource(R.string.works_no_rooms)) }
    }
    items(summary.rooms, key = { it.room.id }) { (room, balance) ->
        Section {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { model.ask(Dialog.RoomEdit(room)) }) {
                    Icon(Icons.Filled.Edit, stringResource(R.string.works_edit_named, room.name))
                }
                IconButton(onClick = { model.ask(Dialog.DeleteRoom(room)) }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.works_delete_named, room.name))
                }
            }
            Figure(
                stringResource(R.string.works_budget),
                if (balance.isSet) money(balance.budget) else stringResource(R.string.works_not_set),
            )
            Figure(stringResource(R.string.works_spent), money(balance.spent.total))
            BudgetBar(balance)
            Muted(
                stringResource(
                    R.string.works_net_and_vat, money(balance.spent.net), money(balance.spent.vat),
                ),
            )
            TextButton(onClick = { model.showRoom(room.id) }) {
                Text(stringResource(R.string.works_see_expenses))
            }
        }
    }
    if (summary.unassigned.total.signum() > 0) {
        item {
            Section(stringResource(R.string.works_no_room)) {
                Muted(stringResource(R.string.works_no_room_hint))
                Figure(stringResource(R.string.works_spent), money(summary.unassigned.total))
                Figure(stringResource(R.string.works_of_which_vat), money(summary.unassigned.vat))
            }
        }
    }
}
