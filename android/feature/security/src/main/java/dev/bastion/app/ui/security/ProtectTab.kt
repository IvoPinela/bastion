package dev.bastion.app.ui.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Hardening
import dev.bastion.app.domain.security.MAX_LABEL
import dev.bastion.app.domain.security.NewScanner
import dev.bastion.app.domain.security.Scanner
import dev.bastion.feature.security.R

private const val RUN_SCANNER = "..\\.venv\\Scripts\\python -m bastion_scanner"
private const val TRY_SCANNER = "cd agent\n$RUN_SCANNER --dry-run\n$RUN_SCANNER"

private val GUIDE = listOf(
    R.string.security_guide_1, R.string.security_guide_2, R.string.security_guide_3,
    R.string.security_guide_4, R.string.security_guide_5,
)

private val TERMS = listOf(
    R.string.security_word_device to R.string.security_word_device_is,
    R.string.security_word_port to R.string.security_word_port_is,
    R.string.security_word_open to R.string.security_word_open_is,
    R.string.security_word_telnet to R.string.security_word_telnet_is,
    R.string.security_word_web to R.string.security_word_web_is,
    R.string.security_word_alert to R.string.security_word_alert_is,
)

/** The checklist and the help work without the network data; [scanners] is null until then. */
@Composable
internal fun ProtectTab(
    done: Set<Hardening>,
    scanners: List<Scanner>?,
    busy: Boolean,
    onTick: (Hardening, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onRevoke: (Scanner) -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var revoking by rememberSaveable { mutableStateOf<String?>(null) }
    TabList {
        item { Checklist(done, onTick) }
        if (scanners != null) {
            item {
                Scanners(scanners, busy, onAdd = { adding = true }, onRevoke = { revoking = it.id })
            }
        }
        item {
            Section(stringResource(R.string.security_guide_title)) {
                GUIDE.forEach { Text(stringResource(it)) }
            }
        }
        item {
            Section(stringResource(R.string.security_help_scan_title)) {
                Text(stringResource(R.string.security_help_1))
                Text(stringResource(R.string.security_help_2))
                Text(stringResource(R.string.security_help_3))
                Text(stringResource(R.string.security_help_4))
                Code(TRY_SCANNER)
                Text(stringResource(R.string.security_help_5))
                Muted(stringResource(R.string.security_help_only))
            }
        }
        item {
            Section(stringResource(R.string.security_words_title)) {
                TERMS.forEach { (term, meaning) ->
                    Column {
                        Text(stringResource(term), fontWeight = FontWeight.SemiBold)
                        Muted(stringResource(meaning))
                    }
                }
            }
        }
    }

    if (adding) {
        AddScanner(onClose = { adding = false }) {
            adding = false
            onCreate(it)
        }
    }

    scanners?.firstOrNull { it.id == revoking }?.let { scanner ->
        AlertDialog(
            onDismissRequest = { revoking = null },
            title = { Text(stringResource(R.string.security_revoke_title, scanner.name)) },
            text = { Text(stringResource(R.string.security_revoke_text)) },
            confirmButton = {
                TextButton(onClick = {
                    revoking = null
                    onRevoke(scanner)
                }) {
                    Text(stringResource(R.string.security_revoke),
                        color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { revoking = null }) {
                    Text(stringResource(R.string.security_cancel))
                }
            },
        )
    }
}

@Composable
private fun Code(text: String) {
    SelectionContainer {
        Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Checklist(done: Set<Hardening>, onTick: (Hardening, Boolean) -> Unit) {
    val total = Hardening.entries.size
    Section(stringResource(R.string.security_harden_title)) {
        Muted(stringResource(R.string.security_harden_hint))
        Text(stringResource(R.string.security_harden_done, done.size, total),
            fontWeight = FontWeight.Medium)
        LinearProgressIndicator(
            progress = { done.size.toFloat() / total },
            modifier = Modifier.fillMaxWidth(),
        )
        Hardening.entries.forEach { item ->
            Row {
                Checkbox(checked = item in done, onCheckedChange = { onTick(item, it) })
                Column(Modifier.weight(1f)) {
                    Text(stringResource(item.what))
                    Muted(stringResource(item.how))
                }
            }
        }
    }
}

@Composable
private fun Scanners(
    scanners: List<Scanner>, busy: Boolean, onAdd: () -> Unit, onRevoke: (Scanner) -> Unit,
) {
    Section(stringResource(R.string.security_scanners)) {
        Muted(stringResource(R.string.security_scanners_hint))
        scanners.forEach { scanner ->
            val revoked = scanner.revokedAt
            val sent = scanner.lastSeenAt
            val state = when {
                revoked != null ->
                    stringResource(R.string.security_revoked_at, momentText(revoked))
                sent != null -> stringResource(R.string.security_sent_at, momentText(sent))
                else -> stringResource(R.string.security_no_scan_yet)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(scanner.name)
                    Muted(state)
                }
                if (revoked == null) {
                    IconButton(onClick = { onRevoke(scanner) }, enabled = !busy) {
                        Icon(Icons.Filled.Block,
                            stringResource(R.string.security_revoke_named, scanner.name))
                    }
                }
            }
        }
        OutlinedButton(onClick = onAdd, enabled = !busy) {
            Icon(Icons.Filled.Add, null)
            Text(" " + stringResource(R.string.security_add_scanner))
        }
    }
}

@Composable
private fun AddScanner(onClose: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.security_add_scanner)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_LABEL) },
                label = { Text(stringResource(R.string.security_scanner_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.security_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.security_cancel)) }
        },
    )
}

/** Keeps the token out of the clipboard preview. */
private fun copySecret(context: Context, text: String) {
    val clip = ClipData.newPlainText("Bastion scanner", text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

/** The only moment the token can be seen. */
@Composable
internal fun TokenDialog(created: NewScanner, demo: Boolean, onSaved: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    val settings = "BASTION_API_URL=${created.apiAddress}\n" +
        "BASTION_SCANNER_TOKEN=${created.token}\n" +
        "BASTION_RANGES=192.168.1.0/24"
    AlertDialog(
        // Only the button closes it, so that the token is not lost by accident.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.security_setup_title, created.scanner.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (demo) {
                    StatusLine(Icons.Filled.Science, stringResource(R.string.security_token_demo))
                }
                StatusLine(Icons.Filled.Key, stringResource(R.string.security_token_once))
                Muted(stringResource(R.string.security_token_secret))
                Text(stringResource(R.string.security_setup_1))
                Text(stringResource(R.string.security_setup_2))
                Text(stringResource(R.string.security_setup_3))
                Text(stringResource(R.string.security_setup_4, RUN_SCANNER))
                Text(stringResource(R.string.security_setup_5))
                Code(settings)
                OutlinedButton(onClick = {
                    copySecret(context, settings)
                    copied = true
                }) {
                    Icon(Icons.Filled.ContentCopy, null)
                    Text(" " + stringResource(
                        if (copied) R.string.security_copied else R.string.security_copy))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSaved) { Text(stringResource(R.string.security_token_saved)) }
        },
    )
}
