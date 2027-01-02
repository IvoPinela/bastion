package dev.bastion.app.ui.tenants

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.ui.FloatCard
import dev.bastion.feature.tenants.R
import java.io.IOException

/** The folders of all tenants as one ZIP, saved where the owner chooses (Drive included). */
@Composable
internal fun ExportCard(model: ExportViewModel, houseId: String, houseName: String) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { target: Uri? ->
        if (target != null) {
            model.save(houseId, houseName) { bytes ->
                try {
                    context.contentResolver.openOutputStream(target)
                        ?.use { it.write(bytes) } != null
                } catch (e: IOException) {
                    false
                }
            }
        }
    }
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.tenants_export_title),
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.tenants_export_hint),
                style = MaterialTheme.typography.bodySmall)
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(
                onClick = { save.launch("Bastion-arrendamento.zip") },
                Modifier.fillMaxWidth(), enabled = !state.busy,
            ) {
                Icon(Icons.Filled.FolderZip, null)
                Text(stringResource(R.string.tenants_export_button))
            }
            state.message?.let { Text(stringResource(it, state.missing)) }
        }
    }
}
