@file:OptIn(ExperimentalMaterial3Api::class)

package dev.bastion.app.ui.works

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.works.ExpenseForm
import dev.bastion.app.domain.works.Field
import dev.bastion.app.domain.works.FieldKey
import dev.bastion.app.domain.works.LineForm
import dev.bastion.app.domain.works.LineKind
import dev.bastion.app.domain.works.MAX_LINES
import dev.bastion.app.domain.works.formTotals
import dev.bastion.app.domain.works.lineValues
import dev.bastion.app.domain.works.recentSuppliers
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.works.Works
import dev.bastion.feature.works.R
import java.time.LocalDate
import kotlinx.coroutines.launch

private const val DAY_MILLIS = 86_400_000L
private const val NONE = "none"
private const val NEW = "new"

@Composable
internal fun ExpenseFormScreen(
    model: WorksViewModel,
    state: WorksState,
    works: Works,
    form: ExpenseForm,
    snackbar: SnackbarHostState,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (form.expenseId == null) R.string.works_add_expense
                            else R.string.works_edit_expense,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = model::leaveForm, enabled = !state.busy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.works_back))
                    }
                },
            )
        },
        bottomBar = { Footer(model, state, form) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Not lazy: fields keep their state while scrolled out of sight.
        Column(
            Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (form.expenseId == null) ReadInvoiceCard(model, state)
            SupplierCard(model, state, works, form)
            form.lines.forEachIndexed { index, line ->
                key(index, form.lines.size) { LineCard(model, state, works, form, index, line) }
            }
            if (form.lines.size < MAX_LINES) {
                OutlinedButton(
                    onClick = {
                        val last = form.lines.last()
                        val next = LineForm(roomId = last.roomId, rate = last.rate, kind = last.kind)
                        model.change(form.copy(lines = form.lines + next))
                    },
                ) {
                    Icon(Icons.Filled.Add, null)
                    Text(stringResource(R.string.works_add_line))
                }
            }
            InvoiceCard(model, state, form)
        }
    }
}

@Composable
private fun Footer(model: WorksViewModel, state: WorksState, form: ExpenseForm) {
    val totals = formTotals(form)
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.works_total_value, money(totals.total)),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Muted(stringResource(R.string.works_net_and_vat, money(totals.net), money(totals.vat)))
                }
                Button(onClick = model::save, enabled = !state.busy) {
                    Text(stringResource(R.string.works_save_expense))
                }
            }
        }
    }
}

@Composable
private fun Input(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    error: Int? = null,
    number: Boolean = false,
    prefix: String? = null,
    suffix: String? = null,
    lines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        isError = error != null,
        supportingText = if (error != null) {
            { Text(stringResource(error)) }
        } else null,
        prefix = if (prefix != null) {
            { Text(prefix) }
        } else null,
        suffix = if (suffix != null) {
            { Text(suffix) }
        } else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text,
        ),
        singleLine = lines == 1,
        minLines = lines,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SupplierCard(model: WorksViewModel, state: WorksState, works: Works, form: ExpenseForm) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val supplier = FieldKey(Field.SUPPLIER)
    val note = FieldKey(Field.NOTE)
    Section {
        Input(
            form.supplier, { model.change(form.copy(supplier = it), supplier) },
            R.string.works_supplier,
            error = R.string.works_error_supplier.takeIf { supplier in state.errors },
        )
        val recent = recentSuppliers(works.expenses)
        if (recent.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                recent.forEach { name ->
                    FilterChip(
                        selected = name == form.supplier,
                        onClick = { model.change(form.copy(supplier = name), supplier) },
                        label = { Text(name) },
                    )
                }
            }
        }
        OutlinedButton(onClick = { picking = true }) {
            Icon(Icons.Filled.DateRange, null)
            Text(stringResource(R.string.works_date, dateText(form.spentOn)))
        }
        Input(
            form.note, { model.change(form.copy(note = it), note) }, R.string.works_note,
            error = R.string.works_error_text_long.takeIf { note in state.errors },
            lines = 2,
        )
    }
    if (picking) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = form.spentOn.toEpochDay() * DAY_MILLIS)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let {
                            val day = LocalDate.ofEpochDay(it / DAY_MILLIS)
                            model.change(form.copy(spentOn = day, dateChosen = true))
                        }
                        picking = false
                    },
                ) { Text(stringResource(R.string.works_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.works_cancel)) }
            },
        ) { DatePicker(picker) }
    }
}

@Composable
private fun LineCard(
    model: WorksViewModel,
    state: WorksState,
    works: Works,
    form: ExpenseForm,
    index: Int,
    line: LineForm,
) {
    fun key(field: Field) = FieldKey(field, index)
    fun set(changed: LineForm, vararg fixed: Field) = model.change(
        form.copy(lines = form.lines.mapIndexed { i, old -> if (i == index) changed else old }),
        *fixed.map { key(it) }.toTypedArray(),
    )

    var expanded by remember { mutableStateOf(false) }
    // A section holding an error is shown, so that the error can be seen.
    val open = expanded || line.vat.isNotBlank() && state.readNotes.isNotEmpty() || listOf(Field.RATE, Field.VAT, Field.MATERIAL).any { key(it) in state.errors }

    Section {
        if (form.lines.size > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.works_line, index + 1),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = { model.removeLine(index) }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.works_remove_line, index + 1))
                }
            }
        }
        Input(
            line.amount, { set(line.copy(amount = it), Field.AMOUNT) }, R.string.works_amount,
            error = R.string.works_error_amount.takeIf { key(Field.AMOUNT) in state.errors },
            number = true, prefix = "\u20AC ",
        )
        val noRoom = stringResource(R.string.works_no_room)
        Picker<String?>(
            label = stringResource(R.string.works_room),
            options = works.rooms.map<_, kotlin.Pair<String?, String>> { it.id to it.name } +
                (null to noRoom),
            selected = line.roomId,
            onSelect = { set(line.copy(roomId = it)) },
        )
        val values = lineValues(line)
        if (values != null) {
            Muted(stringResource(R.string.works_line_total, money(values.total), money(values.vat)))
        }
        TextButton(onClick = { expanded = !open }) {
            Text(stringResource(if (open) R.string.works_fewer else R.string.works_more))
        }
        if (open) {
            Input(
                line.rate, { set(line.copy(rate = it, rateChosen = true), Field.RATE) }, R.string.works_vat_rate,
                error = R.string.works_error_rate.takeIf { key(Field.RATE) in state.errors },
                number = true, suffix = "%",
            )
            Input(
                line.vat, { set(line.copy(vat = it), Field.VAT) }, R.string.works_vat_override,
                error = R.string.works_error_vat.takeIf { key(Field.VAT) in state.errors },
                number = true, prefix = "\u20AC ",
            )
            val kinds = mutableListOf<kotlin.Pair<LineKind, String>>()
            LineKind.entries.forEach { kinds.add(it to kindName(it)) }
            Picker(
                label = stringResource(R.string.works_kind),
                options = kinds,
                selected = line.kind,
                onSelect = { set(line.copy(kind = it)) },
            )
            val materials = buildList {
                add(NONE to stringResource(R.string.works_no_material))
                works.materials.forEach { add(it.id to it.name) }
                add(NEW to stringResource(R.string.works_new_material))
            }
            Picker(
                label = stringResource(R.string.works_material),
                options = materials,
                selected = if (line.newMaterial != null) NEW else line.materialId ?: NONE,
                onSelect = { choice ->
                    set(
                        line.copy(
                            newMaterial = if (choice == NEW) "" else null,
                            materialId = choice.takeIf { it != NEW && it != NONE },
                        ),
                        Field.MATERIAL,
                    )
                },
            )
            line.newMaterial?.let { typed ->
                Input(
                    typed, { set(line.copy(newMaterial = it), Field.MATERIAL) },
                    R.string.works_material_name,
                    error = R.string.works_error_name.takeIf { key(Field.MATERIAL) in state.errors },
                )
            }
            Input(
                line.description, { set(line.copy(description = it)) }, R.string.works_description,
            )
        }
    }
}

@Composable
private fun InvoiceCard(model: WorksViewModel, state: WorksState, form: ExpenseForm) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(model)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val (files, error) = readPicked(context, uris)
                current.addFiles(files, error)
            }
        }
    }
    Section(stringResource(R.string.works_invoice)) {
        form.stored.forEach { file ->
            FileRow(file.name) { model.change(form.copy(stored = form.stored - file)) }
        }
        form.files.forEach { file ->
            FileRow(file.name) { model.change(form.copy(files = form.files - file)) }
        }
        state.fileError?.let {
            Text(stringResource(it.text, it.arg ?: ""), color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(onClick = { picker.launch(PICKABLE_TYPES) }, enabled = !state.busy) {
            Icon(Icons.Filled.AttachFile, null)
            Text(stringResource(R.string.works_attach))
        }
        Muted(stringResource(R.string.works_attach_hint))
    }
}

@Composable
private fun FileRow(name: String, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, stringResource(R.string.works_remove_named, name))
        }
    }
}
