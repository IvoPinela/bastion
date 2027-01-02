package dev.bastion.app.ui.finance

import dev.bastion.app.domain.localDecimals
import dev.bastion.app.ui.FloatCard
import dev.bastion.app.ui.HoldButton
import dev.bastion.app.ui.Skeleton
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.domain.finance.isWebAddress
import dev.bastion.feature.finance.R
import java.math.BigDecimal

/** A figure as it is typed: blank for zero, no trailing zeros. */
internal fun typed(value: BigDecimal?): String =
    if (value == null || value.signum() == 0) "" else value.stripTrailingZeros().toPlainString()

internal fun percent(value: BigDecimal): String = localDecimals(typed(value).ifEmpty { "0" }) + "%"

/**
 * The page of one tab: loading, the error with a retry, or the data in a scrolling column
 * with the result of the last action on top.
 */
@Composable
internal fun <T> LoadPage(model: LoadViewModel<T>, content: @Composable ColumnScope.(T) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.reload() }
    when (val now = state) {
        Load.Loading -> Skeleton()
        is Load.Failed -> Column(Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(now.message.text(), color = MaterialTheme.colorScheme.error)
            Button(onClick = model::reload) { Text(stringResource(R.string.finance_retry)) }
        }
        is Load.Ready -> Column(Modifier.fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            notice?.let {
                Row(Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(it.text(), Modifier.weight(1f))
                    TextButton(onClick = model::dismissNotice) {
                        Text(stringResource(R.string.finance_ok))
                    }
                }
            }
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { content(now.data) }
        }
    }
}

@Composable
internal fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            content()
        }
    }
}

/** A card whose details are shown only when asked. */
@Composable
internal fun Fold(title: String, opened: Boolean = false,
                  content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(opened) }
    TextButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(if (open) R.string.finance_hide else R.string.finance_show))
    }
    if (open) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
internal fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

/** A row of a small table: the first cell names it. */
@Composable
internal fun Cells(vararg values: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEach {
            Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Figure(text: String, negative: Boolean = false) {
    Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
        color = if (negative) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun Action(label: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(label))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Chips(options: List<Pair<String, String>>, selected: String,
                   icons: Map<String, ImageVector> = emptyMap(), onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            FilterChip(selected = key == selected, onClick = { onSelect(key) },
                label = { Text(label) },
                leadingIcon = icons[key]?.let { icon ->
                    { Icon(icon, null, Modifier.size(18.dp)) }
                })
        }
    }
}

/** Opens a web page in another app; nothing else is ever opened. */
@Composable
internal fun LinkButton(label: String, url: String) {
    val handler = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    if (!isWebAddress(url)) return
    TextButton(onClick = {
        failed = try {
            handler.openUri(url)
            false
        } catch (e: IllegalArgumentException) {
            true
        } catch (e: android.content.ActivityNotFoundException) {
            true
        }
    }) { Text(label) }
    if (failed) Note(stringResource(R.string.finance_no_browser))
}

internal data class Field(
    val key: String,
    val label: Int,
    val initial: String = "",
    val keyboard: KeyboardType = KeyboardType.Decimal,
    val help: Int? = null,
    /** Value to label: the field is then a set of chips. */
    val choices: List<Pair<String, Int>>? = null,
)

@Composable
internal fun FieldInput(field: Field, value: String, error: Int?, onChange: (String) -> Unit) {
    val choices = field.choices
    if (choices != null) {
        Column {
            Text(stringResource(field.label))
            Chips(choices.map { it.first to stringResource(it.second) }, value, onSelect = onChange)
        }
        return
    }
    val below = error ?: field.help
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(field.label)) },
        isError = error != null,
        supportingText = below?.let { { Text(stringResource(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = field.keyboard),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** [onSave] returns the errors by field; when there are none the dialog closes. */
@Composable
internal fun FormDialog(
    title: Int,
    fields: List<Field>,
    onDismiss: () -> Unit,
    note: Int? = null,
    onSave: (Map<String, String>) -> Map<String, Int>,
) {
    var values by rememberSaveable {
        mutableStateOf(HashMap(fields.associate { it.key to it.initial }))
    }
    var errors by remember { mutableStateOf(emptyMap<String, Int>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                note?.let { Note(stringResource(it)) }
                fields.forEach { field ->
                    FieldInput(field, values[field.key].orEmpty(), errors[field.key]) {
                        values = HashMap(values).apply { put(field.key, it) }
                    }
                }
                if (errors.isNotEmpty()) {
                    Text(stringResource(R.string.finance_error_check),
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                errors = onSave(values)
                if (errors.isEmpty()) onDismiss()
            }) { Text(stringResource(R.string.finance_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.finance_cancel)) }
        },
    )
}

@Composable
internal fun ConfirmDelete(name: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.finance_delete_title)) },
        text = { Text(name) },
        confirmButton = {
            HoldButton(stringResource(R.string.finance_delete_hold), { onDelete(); onDismiss() })
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.finance_cancel)) }
        },
    )
}
