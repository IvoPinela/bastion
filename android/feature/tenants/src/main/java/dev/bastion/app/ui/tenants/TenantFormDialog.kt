@file:OptIn(ExperimentalMaterial3Api::class)

package dev.bastion.app.ui.tenants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.bastion.feature.tenants.R
import dev.bastion.app.domain.Tenant
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.ui.parseDate
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val EMAIL = Regex("""[^@\s]+@[^@\s]+\.[^@\s]+""")
private val PHONE = Regex("""\+?[\d\s()-]{3,25}""")
private val YEARS = 1950..2200

private fun typed(amount: BigDecimal?): String =
    if (amount == null || amount.signum() == 0) "" else amount.toPlainString()

@Composable
private fun field(initial: String): MutableState<String> =
    rememberSaveable { mutableStateOf(initial) }

private fun date(text: String): LocalDate? = parseDate(text)?.takeIf { it.year in YEARS }

@Composable
internal fun TenantFormDialog(form: TenantForm, onSave: (Tenant) -> Unit, onClose: () -> Unit) {
    val old = form.tenant
    var name by field(old?.name.orEmpty())
    var phone by field(old?.phone.orEmpty())
    var email by field(old?.email.orEmpty())
    var start by field(old?.start?.let { dateText(it) }.orEmpty())
    var end by field(old?.end?.let { dateText(it) }.orEmpty())
    var rent by field(typed(old?.rent))
    var deposit by field(typed(old?.deposit))
    var returned by field(typed(old?.depositReturned))
    var costs by field(typed(old?.monthlyCosts))
    var unpaid by field(old?.unpaidMonths?.toString() ?: "0")
    var repairs by field(typed(old?.repairs))
    var note by field(old?.note.orEmpty())
    // Errors are only shown after the first try to save.
    var tried by rememberSaveable { mutableStateOf(false) }

    val came = date(start)
    val left = if (end.isBlank()) null else date(end)
    val amounts = listOf(rent, deposit, returned, costs, repairs).map { parseAmount(it) }
    val months = unpaid.trim().let { if (it.isEmpty()) 0 else it.toIntOrNull() }
        ?.takeIf { it in 0..1200 }

    val nameError = if (name.isBlank()) R.string.tenants_error_name else null
    val phoneError = if (phone.isNotBlank() && !PHONE.matches(phone.trim()))
        R.string.tenants_error_phone else null
    val emailError = if (email.isNotBlank() && !EMAIL.matches(email.trim()))
        R.string.tenants_error_email else null
    val startError = if (came == null) R.string.tenants_error_date else null
    val endError = when {
        end.isBlank() -> null
        left == null -> R.string.tenants_error_date
        came != null && left < came -> R.string.tenants_error_end
        else -> null
    }
    val returnedError = amounts[1]?.let { paid ->
        amounts[2]?.takeIf { it > paid }?.let { R.string.tenants_error_returned }
    }
    val unpaidError = if (months == null) R.string.tenants_error_number else null

    fun save() {
        tried = true
        val errors = listOf(nameError, phoneError, emailError, startError, endError,
            returnedError, unpaidError)
        if (errors.any { it != null } || amounts.any { it == null }) return
        onSave(
            Tenant(
                id = old?.id,
                name = name.trim(),
                start = came ?: return,
                end = left,
                rent = amounts[0] ?: return,
                deposit = amounts[1] ?: return,
                depositReturned = amounts[2] ?: return,
                monthlyCosts = amounts[3] ?: return,
                unpaidMonths = months ?: return,
                repairs = amounts[4] ?: return,
                note = note.trim(),
                phone = phone.trim(),
                email = email.trim(),
            )
        )
    }

    fun shown(error: Int?): Int? = error.takeIf { tried }
    fun amountError(index: Int): Int? =
        if (amounts[index] == null) R.string.tenants_error_number else null

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(stringResource(if (old == null) R.string.tenants_add
                            else R.string.tenants_edit_title))
                    },
                    navigationIcon = {
                        IconButton(onClick = onClose, enabled = !form.saving) {
                            Icon(Icons.Filled.Close, stringResource(R.string.tenants_cancel))
                        }
                    },
                    actions = {
                        TextButton(onClick = ::save, enabled = !form.saving) {
                            Text(stringResource(if (form.saving) R.string.tenants_saving
                                else R.string.tenants_save))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (form.failed) {
                    Text(form.error ?: stringResource(R.string.tenants_failure),
                        color = MaterialTheme.colorScheme.error)
                }
                Input(R.string.tenants_name, name, { name = it }, shown(nameError),
                    capitalisation = KeyboardCapitalization.Words)
                Input(R.string.tenants_phone, phone, { phone = it }, shown(phoneError),
                    KeyboardType.Phone)
                Input(R.string.tenants_email, email, { email = it }, shown(emailError),
                    KeyboardType.Email)
                DateInput(R.string.tenants_start, start, { start = it }, shown(startError))
                DateInput(R.string.tenants_end, end, { end = it }, shown(endError))
                Input(R.string.tenants_rent, rent, { rent = it }, shown(amountError(0)),
                    KeyboardType.Decimal)
                Input(R.string.tenants_deposit_paid, deposit, { deposit = it },
                    shown(amountError(1)), KeyboardType.Decimal)
                Input(R.string.tenants_returned, returned, { returned = it },
                    shown(amountError(2) ?: returnedError), KeyboardType.Decimal)
                Input(R.string.tenants_monthly_costs, costs, { costs = it },
                    shown(amountError(3)), KeyboardType.Decimal)
                Input(R.string.tenants_unpaid, unpaid, { unpaid = it }, shown(unpaidError),
                    KeyboardType.Number)
                Input(R.string.tenants_other_repairs, repairs, { repairs = it },
                    shown(amountError(4)), KeyboardType.Decimal)
                Input(R.string.tenants_note, note, { note = it }, null, singleLine = false,
                    capitalisation = KeyboardCapitalization.Sentences)
            }
        }
    }
}

@Composable
private fun Input(
    label: Int,
    value: String,
    onChange: (String) -> Unit,
    error: Int?,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    capitalisation: KeyboardCapitalization = KeyboardCapitalization.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        isError = error != null,
        supportingText = error?.let { { Text(stringResource(it)) } },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard,
            capitalization = capitalisation),
        trailingIcon = trailing,
    )
}

/** A date that can be typed or picked. */
@Composable
private fun DateInput(label: Int, value: String, onChange: (String) -> Unit, error: Int?) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Input(label, value, onChange, error, trailing = {
        IconButton(onClick = { picking = true }) {
            Icon(Icons.Filled.CalendarMonth, stringResource(R.string.tenants_pick_date))
        }
    })
    if (picking) {
        // The picker works in UTC midnights.
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date(value)
                ?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        onChange(dateText(
                            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()))
                    }
                    picking = false
                }) { Text(stringResource(R.string.tenants_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) {
                    Text(stringResource(R.string.tenants_cancel))
                }
            },
        ) {
            DatePicker(state = picker)
        }
    }
}
