package dev.bastion.app.ui.property

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.bastion.feature.property.R

@Composable
internal fun PropertyDialogs(state: PropertyState, model: PropertyViewModel) {
    val dialog = state.dialog ?: return
    if (dialog is Dialog.Confirm) {
        AlertDialog(
            onDismissRequest = model::dismiss,
            title = { Text(stringResource(dialog.title)) },
            text = { Text(dialog.text) },
            confirmButton = {
                TextButton(onClick = dialog.action, enabled = !state.busy) {
                    Text(stringResource(dialog.button))
                }
            },
            dismissButton = {
                TextButton(onClick = model::dismiss) {
                    Text(stringResource(R.string.property_cancel))
                }
            },
        )
        return
    }
    val overview = state.overview ?: return
    when (dialog) {
        Dialog.EditProfile -> ProfileForm(overview, state, model)
        Dialog.EditFigures -> FiguresForm(overview, state, model)
        Dialog.AddCost -> CostForm(state, model)
        Dialog.AddPayment -> PaymentForm(state, model)
        Dialog.AddComparable -> ComparableForm(state, model)
        Dialog.EditLoan -> LoanForm(overview.loan, state, model)
        Dialog.NewConditions -> overview.loan?.let { ConditionsForm(it, state, model) }
        Dialog.EditRental -> RentalForm(overview, state, model)
        is Dialog.Confirm -> Unit
    }
}
