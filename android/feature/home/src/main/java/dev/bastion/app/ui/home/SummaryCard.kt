package dev.bastion.app.ui.home

import dev.bastion.app.ui.FloatCard
import dev.bastion.app.ui.magnetic
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.Summary
import dev.bastion.feature.home.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CATEGORY_NAMES = listOf(
    "" to R.string.home_cat_auto, "food" to R.string.home_cat_food,
    "house" to R.string.home_cat_house, "bills" to R.string.home_cat_bills,
    "transport" to R.string.home_cat_transport, "health" to R.string.home_cat_health,
    "leisure" to R.string.home_cat_leisure, "shopping" to R.string.home_cat_shopping,
    "other" to R.string.home_cat_other,
)

private fun euros(value: BigDecimal) =
    "€" + String.format(Locale.US, "%,.2f", value.setScale(2, RoundingMode.HALF_UP))

@Composable
private fun Figure(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SummaryCard(summary: Summary, onAdd: (BigDecimal, String, String) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.home_summary),
                style = MaterialTheme.typography.titleMedium)
            summary.left?.let { Figure(stringResource(R.string.home_left), euros(it)) }
            summary.spent?.let { Figure(stringResource(R.string.home_spent), euros(it)) }
            summary.due.forEach { alert ->
                val name = if (alert.kind == "reminder") alert.subject
                else stringResource(title(alert.kind))
                Figure(name, alert.due.format(DateTimeFormatter.ofPattern("dd/MM")))
            }
            summary.alerts?.let { Figure(stringResource(R.string.home_network), it.toString()) }
            Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().magnetic()) {
                Icon(Icons.Filled.Add, null)
                Text(" " + stringResource(R.string.home_add_expense))
            }
        }
    }
    if (adding) ExpenseDialog(onClose = { adding = false }) { amount, what, category ->
        adding = false
        onAdd(amount, what, category)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpenseDialog(onClose: () -> Unit, onSave: (BigDecimal, String, String) -> Unit) {
    var amount by rememberSaveable { mutableStateOf("") }
    var what by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.home_add_expense)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amount, { amount = it; wrong = false },
                    label = { Text(stringResource(R.string.home_amount)) },
                    isError = wrong, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(what, { what = it.take(60) },
                    label = { Text(stringResource(R.string.home_what)) }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CATEGORY_NAMES.forEach { (key, name) ->
                        FilterChip(category == key, { category = key },
                            { Text(stringResource(name)) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = parseAmount(amount)
                if (value == null || value.signum() <= 0) wrong = true
                else onSave(value, what, category)
            }) { Text(stringResource(R.string.home_save)) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.home_cancel)) }
        },
    )
}
