package dev.bastion.app.ui.works

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.works.MAX_NAME
import dev.bastion.app.domain.works.parseBudget
import dev.bastion.app.ui.money
import dev.bastion.feature.works.R
import java.math.BigDecimal

@Composable
internal fun WorksDialogs(model: WorksViewModel, state: WorksState) {
    val error = state.dialogError?.let { stringResource(it.text, it.arg ?: "") }
    when (val dialog = state.dialog) {
        null -> Unit
        is Dialog.HouseEdit -> {
            val house = state.works?.house ?: return
            BudgetDialog(
                title = stringResource(
                    if (dialog.create) R.string.works_new_house else R.string.works_edit_house,
                ),
                name = if (dialog.create) "" else house.name,
                budget = if (dialog.create) null else house.budget,
                busy = state.busy,
                error = error,
                onSave = { name, budget -> model.saveHouse(dialog.create, name, budget) },
                onDismiss = model::dismiss,
            )
        }
        is Dialog.RoomEdit -> BudgetDialog(
            title = stringResource(
                if (dialog.room == null) R.string.works_new_room else R.string.works_edit_room,
            ),
            name = dialog.room?.name.orEmpty(),
            budget = dialog.room?.budget,
            busy = state.busy,
            error = error,
            onSave = { name, budget -> model.saveRoom(dialog.room, name, budget) },
            onDismiss = model::dismiss,
        )
        is Dialog.DeleteRoom -> Confirm(
            title = stringResource(R.string.works_delete_room_title, dialog.room.name),
            text = error ?: stringResource(R.string.works_cannot_undo),
            action = stringResource(R.string.works_delete),
            enabled = !state.busy,
            onConfirm = { model.removeRoom(dialog.room) },
            onDismiss = model::dismiss,
        )
        is Dialog.DeleteExpense -> Confirm(
            title = stringResource(R.string.works_delete_expense_title),
            text = error ?: stringResource(
                R.string.works_delete_expense_text,
                dialog.expense.supplier, money(dialog.expense.total),
            ),
            action = stringResource(R.string.works_delete),
            enabled = !state.busy,
            onConfirm = { model.removeExpense(dialog.expense) },
            onDismiss = model::dismiss,
        )
        is Dialog.DiscardDraft -> Confirm(
            title = stringResource(R.string.works_discard_draft_title),
            text = stringResource(R.string.works_cannot_undo),
            action = stringResource(R.string.works_discard),
            enabled = true,
            onConfirm = { model.discard(dialog.form) },
            onDismiss = model::dismiss,
        )
        Dialog.LeaveEdit -> Confirm(
            title = stringResource(R.string.works_leave_title),
            text = stringResource(R.string.works_leave_text),
            action = stringResource(R.string.works_discard),
            enabled = true,
            onConfirm = model::closeForm,
            onDismiss = model::dismiss,
        )
    }
}

@Composable
private fun Confirm(
    title: String, text: String, action: String, enabled: Boolean,
    onConfirm: () -> Unit, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm, enabled = enabled) { Text(action) } },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.works_cancel)) }
        },
    )
}

/** Name and budget, of a house or of a room. A blank budget means "not set". */
@Composable
private fun BudgetDialog(
    title: String, name: String, budget: BigDecimal?, busy: Boolean, error: String?,
    onSave: (String, BigDecimal) -> Unit, onDismiss: () -> Unit,
) {
    var typedName by rememberSaveable { mutableStateOf(name) }
    var typedBudget by rememberSaveable {
        mutableStateOf(budget?.takeIf { it.signum() > 0 }?.toPlainString().orEmpty())
    }
    var tried by rememberSaveable { mutableStateOf(false) }
    val clean = typedName.trim()
    val amount = parseBudget(typedBudget)
    val nameBad = clean.isEmpty() || clean.length > MAX_NAME
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = typedName,
                    onValueChange = { typedName = it },
                    label = { Text(stringResource(R.string.works_name)) },
                    isError = tried && nameBad,
                    supportingText = if (tried && nameBad) {
                        { Text(stringResource(R.string.works_error_name)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = typedBudget,
                    onValueChange = { typedBudget = it },
                    label = { Text(stringResource(R.string.works_budget_with_vat)) },
                    prefix = { Text("\u20AC ") },
                    isError = amount == null,
                    supportingText = {
                        Text(
                            stringResource(
                                if (amount == null) R.string.works_error_budget
                                else R.string.works_budget_hint,
                            ),
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    tried = true
                    if (!nameBad && amount != null) onSave(clean, amount)
                },
            ) { Text(stringResource(R.string.works_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.works_cancel)) }
        },
    )
}
