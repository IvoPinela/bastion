package dev.bastion.app.ui.home

import dev.bastion.app.ui.FloatCard
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.domain.DueAlert
import dev.bastion.app.domain.House
import dev.bastion.feature.home.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

internal fun title(kind: String) = when (kind) {
    "rent" -> R.string.agenda_rent
    "contract_end" -> R.string.agenda_contract_end
    "anniversary" -> R.string.agenda_anniversary
    "certificate" -> R.string.agenda_certificate
    else -> R.string.agenda_imi
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaScreen(sessionKey: Int, house: House, onBack: () -> Unit) {
    val model = hiltViewModel<AgendaViewModel>(key = "agenda-$sessionKey-${house.id}")
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(house.id) { model.load(house.id) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.agenda_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.agenda_back))
                }
            },
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.loading) item { CircularProgressIndicator() }
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            item {
                OutlinedButton(onClick = { adding = true }) {
                    Text(stringResource(R.string.agenda_add))
                }
            }
            if (!state.loading && state.alerts.isEmpty()) {
                item { Text(stringResource(R.string.agenda_nothing)) }
            }
            items(state.alerts) { alert ->
                AlertCard(
                    alert,
                    onDone = { model.done(house.id, it) },
                    onDelete = { model.delete(house.id, it) },
                )
            }
            state.tax?.let { tax ->
                item {
                    FloatCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.agenda_tax), style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val now = LocalDate.now().year
                                for (year in listOf(now, now - 1, now - 2)) {
                                    FilterChip(
                                        selected = year == state.year,
                                        onClick = { model.year(house.id, year) },
                                        label = { Text(year.toString()) },
                                    )
                                }
                            }
                            Text(stringResource(R.string.agenda_income, tax.total("income").toPlainString()))
                            Text(stringResource(R.string.agenda_expenses, tax.total("expense").toPlainString()))
                            Text(stringResource(R.string.agenda_check, tax.total("check").toPlainString()))
                            Text(stringResource(R.string.agenda_rents_note), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, "IRS ${tax.year} - ${house.name}")
                                    .putExtra(Intent.EXTRA_TEXT, tax.csv())
                                context.startActivity(Intent.createChooser(send, null))
                            }) { Text(stringResource(R.string.agenda_share)) }
                            Text(stringResource(R.string.agenda_note), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                FloatCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.agenda_backup), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.agenda_backup_hint))
                        OutlinedButton(onClick = model::copy) {
                            Text(stringResource(R.string.agenda_backup_now))
                        }
                        state.copied?.let { Text(stringResource(R.string.agenda_copied, it)) }
                    }
                }
            }
        }
    }

    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }
        var date by rememberSaveable { mutableStateOf("") }
        var every by remember { mutableStateOf(12) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.agenda_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.agenda_what)) })
                    OutlinedTextField(date, { date = it }, label = { Text(stringResource(R.string.agenda_date)) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((months, label) in listOf(
                            0 to R.string.agenda_once, 1 to R.string.agenda_monthly,
                            12 to R.string.agenda_yearly,
                        )) {
                            FilterChip(every == months, { every = months }, { Text(stringResource(label)) })
                        }
                    }
                    if (state.invalid) {
                        Text(stringResource(R.string.agenda_invalid), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { model.add(house.id, name, date, every) { adding = false } }) {
                    Text(stringResource(R.string.agenda_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { adding = false }) { Text(stringResource(R.string.agenda_cancel)) }
            },
        )
    }
}

@Composable
private fun AlertCard(alert: DueAlert, onDone: (String) -> Unit, onDelete: (String) -> Unit) {
    val days = ChronoUnit.DAYS.between(LocalDate.now(), alert.due).toInt()
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
            Text(
                if (alert.kind == "reminder") alert.subject else stringResource(title(alert.kind)),
                style = MaterialTheme.typography.titleMedium,
            )
            val whenText = when {
                days < 0 -> stringResource(R.string.agenda_late, -days)
                days == 0 -> stringResource(R.string.agenda_today)
                else -> stringResource(R.string.agenda_in_days, days)
            }
            Text(
                "${alert.due.format(DAY)} · $whenText",
                color = if (days <= 7) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (alert.kind != "reminder" && alert.subject.isNotEmpty()) Text(alert.subject)
            if (alert.amount.signum() != 0) Text("€${alert.amount.toPlainString()}")
            alert.reminderId?.let { id ->
                Row {
                    TextButton(onClick = { onDone(id) }) { Text(stringResource(R.string.agenda_done)) }
                    TextButton(onClick = { onDelete(id) }) { Text(stringResource(R.string.agenda_delete)) }
                }
            }
        }
    }
}
