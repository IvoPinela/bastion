@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.bastion.app.ui.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.domain.Cause
import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.Payer
import dev.bastion.app.domain.Person
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.ZERO
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseAmount
import java.time.LocalDate

internal enum class Form(@StringRes val title: Int) {
    PERSON(R.string.detail_add_person),
    REPAIR(R.string.detail_add_repair),
    ENTRY(R.string.detail_add_entry),
}

private const val DAY_MILLIS = 86_400_000L

@Composable
internal fun PersonForm(tenantId: String, busy: Boolean, error: String?, onClose: () -> Unit,
                        onSave: (Person) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var relation by rememberSaveable { mutableStateOf("") }
    var age by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    val years = age.trim().toIntOrNull()
    val ageValid = age.isBlank() || (years != null && years in 0..120)

    FormDialog(
        title = stringResource(Form.PERSON.title),
        canSave = !busy && name.isNotBlank() && ageValid,
        error = error,
        onClose = onClose,
        onSave = {
            val birthYear = years?.let { LocalDate.now().year - it } ?: 0
            onSave(Person(null, tenantId, name.trim(), birthYear, relation.trim(),
                phone.trim(), email.trim()))
        },
    ) {
        Field(name, { name = it }, R.string.detail_name,
            capitalization = KeyboardCapitalization.Words)
        Field(relation, { relation = it }, R.string.detail_relation)
        Field(age, { age = it }, R.string.detail_age, type = KeyboardType.Number,
            invalid = !ageValid)
        Field(phone, { phone = it }, R.string.detail_phone, type = KeyboardType.Phone)
        Field(email, { email = it }, R.string.detail_email, type = KeyboardType.Email,
            capitalization = KeyboardCapitalization.None)
    }
}

@Composable
internal fun RepairForm(tenantId: String, busy: Boolean, error: String?, onClose: () -> Unit,
                        onSave: (TenantEvent) -> Unit) {
    var happened by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var item by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf("") }
    var cause by rememberSaveable { mutableStateOf(Cause.NOT_SAID) }
    var amount by rememberSaveable { mutableStateOf("") }
    var paidBy by rememberSaveable { mutableStateOf(Payer.OWNER) }
    var fixed by rememberSaveable { mutableStateOf(true) }
    var detail by rememberSaveable { mutableStateOf("") }
    val value = parseAmount(amount)

    FormDialog(
        title = stringResource(Form.REPAIR.title),
        canSave = !busy && item.isNotBlank() && value != null,
        error = error,
        onClose = onClose,
        onSave = {
            if (value != null) {
                onSave(TenantEvent(null, tenantId, happened, EventKind.REPAIR, value,
                    detail.trim(), item.trim(), place.trim(), cause, paidBy, fixed))
            }
        },
    ) {
        DateField(happened) { happened = it }
        Field(item, { item = it }, R.string.detail_what)
        Field(place, { place = it }, R.string.detail_where)
        Choices(R.string.detail_why, Cause.entries, cause, { it.label }) { cause = it }
        Field(amount, { amount = it }, R.string.detail_cost, type = KeyboardType.Decimal,
            invalid = value == null)
        Choices(R.string.detail_who_paid, Payer.entries, paidBy, { it.label }) { paidBy = it }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.detail_solved), Modifier.weight(1f))
            Switch(checked = fixed, onCheckedChange = { fixed = it })
        }
        Field(detail, { detail = it }, R.string.detail_details, lines = 3)
    }
}

/** A payment, a contact or a note. */
@Composable
internal fun EntryForm(tenantId: String, busy: Boolean, error: String?, onClose: () -> Unit,
                       onSave: (TenantEvent) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(EventKind.PAYMENT) }
    var happened by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var amount by rememberSaveable { mutableStateOf("") }
    var detail by rememberSaveable { mutableStateOf("") }
    val payment = kind == EventKind.PAYMENT
    val value = parseAmount(amount)
    val complete = if (payment) value != null && value.signum() > 0 else detail.isNotBlank()

    FormDialog(
        title = stringResource(Form.ENTRY.title),
        canSave = !busy && complete,
        error = error,
        onClose = onClose,
        onSave = {
            val paid = if (payment) value else null
            onSave(TenantEvent(null, tenantId, happened, kind,
                amount = paid ?: ZERO, detail = detail.trim()))
        },
    ) {
        Choices(
            R.string.detail_kind,
            listOf(EventKind.PAYMENT, EventKind.CONTACT, EventKind.NOTE),
            kind,
            { it.label },
        ) { kind = it }
        DateField(happened) { happened = it }
        if (payment) {
            Field(amount, { amount = it }, R.string.detail_amount, type = KeyboardType.Decimal,
                invalid = value == null)
        }
        Field(detail, { detail = it }, R.string.detail_details, lines = 3)
    }
}

@Composable
private fun FormDialog(title: String, canSave: Boolean, error: String?, onClose: () -> Unit,
                       onSave: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Filled.Close, stringResource(R.string.detail_cancel))
                        }
                    },
                    actions = {
                        TextButton(onClick = onSave, enabled = canSave) {
                            Text(stringResource(R.string.detail_save))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                content()
            }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, @StringRes label: Int,
                  type: KeyboardType = KeyboardType.Text, invalid: Boolean = false,
                  lines: Int = 1,
                  capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        isError = invalid,
        singleLine = lines == 1,
        minLines = lines,
        keyboardOptions = KeyboardOptions(
            keyboardType = type,
            capitalization = if (type == KeyboardType.Text) capitalization
                else KeyboardCapitalization.None,
        ),
    )
}

@Composable
private fun <T> Choices(@StringRes title: Int, options: List<T>, selected: T,
                        label: (T) -> Int, onSelect: (T) -> Unit) {
    Column {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(stringResource(label(option))) },
                )
            }
        }
    }
}

@Composable
private fun DateField(value: LocalDate, onChange: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.DateRange, null, Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.detail_date, dateText(value)))
    }
    if (picking) {
        // The picker works in UTC milliseconds.
        val state = rememberDatePickerState(
            initialSelectedDateMillis = value.toEpochDay() * DAY_MILLIS)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onChange(LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MILLIS)))
                    }
                    picking = false
                }) { Text(stringResource(R.string.detail_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) {
                    Text(stringResource(R.string.detail_cancel))
                }
            },
        ) { DatePicker(state = state) }
    }
}
