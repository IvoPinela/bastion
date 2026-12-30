package dev.bastion.app.ui.works

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.works.SetupStep
import dev.bastion.app.domain.works.setupSteps
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.works.Works
import dev.bastion.feature.works.R

@Composable
internal fun OverviewTab(model: WorksViewModel, works: Works) = Page {
    val summary = works.summary
    val balance = summary.house
    val spent = balance.spent

    item {
        Section {
            val (label, value) = when {
                !balance.isSet -> R.string.works_spent_so_far to spent.total
                balance.over -> R.string.works_over_budget_by to balance.variance.negate()
                else -> R.string.works_left_to_spend to balance.variance
            }
            Muted(stringResource(label))
            Text(
                money(value),
                style = MaterialTheme.typography.displaySmall,
                color = if (balance.over) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
            )
            BudgetBar(balance)
            Figure(
                stringResource(R.string.works_budget_with_vat),
                if (balance.isSet) money(balance.budget) else stringResource(R.string.works_not_set),
            )
            Figure(stringResource(R.string.works_spent_with_vat), money(spent.total))
            Figure(
                stringResource(R.string.works_variance),
                if (balance.isSet) money(balance.variance) else "-",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { model.ask(Dialog.HouseEdit(create = false)) }) {
                    Text(stringResource(R.string.works_edit_house))
                }
                if (!model.isDemo) {
                    TextButton(onClick = { model.ask(Dialog.HouseEdit(create = true)) }) {
                        Text(stringResource(R.string.works_new_house))
                    }
                }
            }
        }
    }
    item {
        Section(stringResource(R.string.works_vat)) {
            Figure(stringResource(R.string.works_spent_before_vat), money(spent.net))
            Figure(stringResource(R.string.works_vat), money(spent.vat))
            Figure(stringResource(R.string.works_total), money(spent.total))
        }
    }
    if (summary.rooms.isNotEmpty()) {
        item { Section(stringResource(R.string.works_per_room)) { RoomChart(summary.rooms) } }
    }
    if (works.expenses.isNotEmpty()) {
        item {
            Section(stringResource(R.string.works_by_kind)) {
                val slices = summary.byKind.entries.sortedByDescending { it.value.total }.map {
                    Slice(
                        kindName(it.key),
                        it.value.total,
                        stringResource(R.string.works_total_vat, money(it.value.total), money(it.value.vat)),
                    )
                }
                DonutChart(slices)
            }
        }
        item {
            Section(stringResource(R.string.works_by_material)) {
                val names = works.materials.associate { it.id to it.name }
                summary.byMaterial.entries.sortedByDescending { it.value.total }.forEach {
                    Figure(
                        names[it.key] ?: stringResource(R.string.works_no_material),
                        stringResource(R.string.works_total_vat, money(it.value.total), money(it.value.vat)),
                    )
                }
            }
        }
    }

    val unbudgeted = works.rooms.filter { it.budget.signum() == 0 }
    val missing = works.expenses.count { it.attachments.isEmpty() }
    if (works.drafts.isNotEmpty() || unbudgeted.isNotEmpty() || missing > 0) {
        item {
            Section(stringResource(R.string.works_unfinished)) {
                works.drafts.forEach { draft ->
                    Text(
                        stringResource(
                            R.string.works_draft,
                            draft.supplier.trim().ifEmpty { stringResource(R.string.works_no_supplier) },
                            dateText(draft.spentOn),
                        ),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { model.resume(draft) }) {
                            Text(stringResource(R.string.works_resume))
                        }
                        TextButton(onClick = { model.ask(Dialog.DiscardDraft(draft)) }) {
                            Text(stringResource(R.string.works_discard))
                        }
                    }
                }
                unbudgeted.forEach { room ->
                    TextButton(onClick = { model.ask(Dialog.RoomEdit(room)) }) {
                        Text(stringResource(R.string.works_set_room_budget, room.name))
                    }
                }
                if (missing > 0) Text(stringResource(R.string.works_without_invoice, missing))
            }
        }
    }

    val steps = setupSteps(works.house, works.rooms, works.expenses)
    val done = steps.count { it.second }
    if (done < steps.size) {
        item {
            Section(stringResource(R.string.works_setup, done, steps.size)) {
                val fraction = done.toFloat() / steps.size
                LinearProgressIndicator(progress = { fraction })
                steps.forEach { (step, ok) ->
                    val name = stringResource(
                        when (step) {
                            SetupStep.HOUSE_CREATED -> R.string.works_step_house
                            SetupStep.HOUSE_BUDGET -> R.string.works_step_budget
                            SetupStep.ROOMS -> R.string.works_step_rooms
                            SetupStep.ROOM_BUDGETS -> R.string.works_step_room_budgets
                            SetupStep.FIRST_EXPENSE -> R.string.works_step_expense
                        },
                    )
                    Text((if (ok) "\u2713 " else "\u25CB ") + name)
                }
            }
        }
    }

    val over = summary.rooms.filter { it.balance.over }
    if (over.isNotEmpty()) {
        item {
            Section(stringResource(R.string.works_rooms_over)) {
                over.forEach {
                    Figure(
                        it.room.name,
                        stringResource(R.string.works_over_by, money(it.balance.variance.negate())),
                    )
                }
                TextButton(onClick = { model.show(Tab.ROOMS) }) {
                    Text(stringResource(R.string.works_see_rooms))
                }
            }
        }
    }
}
