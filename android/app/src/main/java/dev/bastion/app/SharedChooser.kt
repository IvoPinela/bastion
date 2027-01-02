package dev.bastion.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.House
import dev.bastion.app.domain.SharedFile
import dev.bastion.app.domain.sharedType
import dev.bastion.app.domain.works.MAX_FILE_BYTES
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** Asks what the shared file is, and of which house. Closing it forgets the file. */
@Composable
internal fun SharedChooser(
    session: AppSession,
    current: House?,
    file: SharedFile,
    onInvoice: (House) -> Unit,
    onStatement: (House) -> Unit,
    onCancel: () -> Unit,
) {
    var houses by remember { mutableStateOf<List<House>?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf(current) }
    LaunchedEffect(session, attempt) {
        failed = null
        try {
            houses = session.tenants.houses()
        } catch (e: RepositoryException) {
            failed = e.message.orEmpty()
        }
    }
    val house = houses?.let { all -> all.firstOrNull { it.id == picked?.id } ?: all.firstOrNull() }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.share_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(file.name)
                failed?.let {
                    Text(it)
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.share_retry)) }
                }
                if (houses?.isEmpty() == true) Text(stringResource(R.string.share_no_house))
                houses?.takeIf { it.size > 1 }?.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().selectable(item.id == house?.id) { picked = item },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(item.id == house?.id, null)
                        Text(item.name)
                    }
                }
                Button(
                    onClick = { house?.let(onInvoice) },
                    enabled = house != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.share_invoice)) }
                // A statement is read from a picture only.
                if (!file.isPdf) {
                    OutlinedButton(
                        onClick = { house?.let(onStatement) },
                        enabled = house != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.share_statement)) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.share_cancel)) }
        },
    )
}

/** The statement reader takes JPEG and PNG; other pictures are converted. */
internal fun statementPicture(data: ByteArray): ByteArray? {
    if (data.size <= MAX_FILE_BYTES && sharedType(data) in listOf("jpg", "png")) return data
    // A long screenshot is kept tall enough to stay readable.
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, size)
    var sample = 1
    while (max(size.outWidth, size.outHeight) / sample > 4096) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
    return out.toByteArray().takeIf { it.size <= MAX_FILE_BYTES }
}
