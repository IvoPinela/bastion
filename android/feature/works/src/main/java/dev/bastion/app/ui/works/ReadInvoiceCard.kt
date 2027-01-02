package dev.bastion.app.ui.works

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import dev.bastion.feature.works.R
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val READABLE_TYPES = arrayOf(
    "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "application/pdf",
)

/** Photograph or pick an invoice, and watch the AI read it. */
@Composable
internal fun ReadInvoiceCard(model: WorksViewModel, state: WorksState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(model)
    // Survives the screen being rebuilt while the camera is open.
    var photo by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val (invoice, error) = pickedInvoice(context, uri)
                if (invoice != null) current.readInvoice(invoice.file, invoice.picture)
                else if (error != null) current.notify(error)
            }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = photo?.let(::File) ?: return@rememberLauncherForActivityResult
        photo = null
        scope.launch {
            if (taken) {
                val invoice = takenInvoice(context, Uri.fromFile(file), file.name)
                if (invoice != null) current.readInvoice(invoice.file, invoice.picture)
                else current.notify(Notice(R.string.works_file_unreadable))
            }
            // The private copy is not kept: the expense holds the bytes.
            file.delete()
        }
    }

    Section(stringResource(R.string.works_read_title)) {
        val since = state.readingSince
        if (since != null) {
            var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(since) {
                while (true) {
                    now = SystemClock.elapsedRealtime()
                    delay(1000)
                }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.works_read_progress, ((now - since) / 1000).toInt().coerceAtLeast(0)))
            Muted(stringResource(R.string.works_read_typing))
            TextButton(onClick = model::cancelReading) {
                Text(stringResource(R.string.works_read_cancel))
            }
        } else {
            Button(
                onClick = {
                    // The folder the app already shares with the camera app.
                    val folder = File(context.cacheDir, "camera").apply { mkdirs() }
                    val file = File(folder, "invoice-${System.currentTimeMillis()}.jpg")
                    photo = file.absolutePath
                    try {
                        camera.launch(
                            FileProvider.getUriForFile(context, "${context.packageName}.files", file),
                        )
                    } catch (e: ActivityNotFoundException) {
                        model.notify(Notice(R.string.works_read_no_camera))
                    }
                },
                enabled = !state.busy,
            ) {
                Icon(Icons.Filled.PhotoCamera, null)
                Text(stringResource(R.string.works_read_camera))
            }
            OutlinedButton(onClick = { picker.launch(READABLE_TYPES) }, enabled = !state.busy) {
                Icon(Icons.Filled.AttachFile, null)
                Text(stringResource(R.string.works_read_pick))
            }
            state.readNotes.forEach { Text(stringResource(it.text, it.arg ?: "")) }
            if (state.readNotes.isEmpty()) Muted(stringResource(R.string.works_read_hint))
        }
    }
}
