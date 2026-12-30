package dev.bastion.app.ui.files

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bastion.feature.files.R
import dev.bastion.app.data.Repository
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.TenantFile
import dev.bastion.app.usecase.tenants.AddTenantFileUseCase
import dev.bastion.app.usecase.tenants.DeleteTenantFileUseCase
import dev.bastion.app.usecase.tenants.GetTenantFileUrlUseCase
import dev.bastion.app.usecase.tenants.GetTenantFilesUseCase
import java.io.File
import java.io.IOException

private const val MAX_PICKED = 10

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(repository: Repository, houseId: String, tenantId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val model: FilesViewModel = viewModel(
        key = "files-$houseId-$tenantId",
        factory = viewModelFactory {
            initializer {
                FilesViewModel(
                    context.applicationContext, GetTenantFilesUseCase(repository),
                    AddTenantFileUseCase(repository), GetTenantFileUrlUseCase(repository),
                    DeleteTenantFileUseCase(repository), houseId, tenantId,
                )
            }
        },
    )
    val state by model.state.collectAsStateWithLifecycle()
    val busy = state.progress != null

    // Saved, because Android may recreate the activity while the camera or a picker is open.
    var target by rememberSaveable { mutableStateOf(Phase.BEFORE) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        cameraPath?.let {
            val file = File(it)
            if (taken) model.addCameraPhoto(target, file) else file.delete()
        }
        cameraPath = null
    }
    val gallery = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED),
    ) { uris -> model.addPhotos(target, uris) }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.addPdf(target, uri)
    }

    fun takePhoto(phase: Phase) {
        target = phase
        var file: File? = null
        try {
            file = newCameraFile(context)
            cameraPath = file.absolutePath
            camera.launch(
                FileProvider.getUriForFile(context, "${context.packageName}.files", file))
        } catch (e: ActivityNotFoundException) {
            file?.delete()
            model.notify(R.string.files_no_camera)
        } catch (e: IOException) {
            model.notify(R.string.files_failed)
        }
    }

    fun pickPhotos(phase: Phase) {
        target = phase
        try {
            gallery.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            model.notify(R.string.files_no_app)
        }
    }

    fun pickPdf(phase: Phase) {
        target = phase
        try {
            document.launch(arrayOf("application/pdf"))
        } catch (e: ActivityNotFoundException) {
            model.notify(R.string.files_no_app)
        }
    }

    val snackbar = remember { SnackbarHostState() }
    val notice = state.notice
    val message = notice?.let {
        it.text ?: stringResource(if (it.res != 0) it.res else R.string.files_failed)
    }
    LaunchedEffect(notice) {
        if (message != null) {
            snackbar.showSnackbar(message)
            model.noticeShown()
        }
    }

    LaunchedEffect(state.openUrl) {
        val url = state.openUrl ?: return@LaunchedEffect
        model.urlOpened()
        val uri = Uri.parse(url)
        if (uri.scheme != "https") {
            model.notify(R.string.files_failed)
            return@LaunchedEffect
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            model.notify(R.string.files_no_app)
        }
    }

    // Leaving would cancel the upload half way.
    BackHandler(enabled = busy) {}

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.files_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !busy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.files_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.loading) {
                item { CircularProgressIndicator(Modifier.padding(16.dp)) }
            } else if (state.loadFailed) {
                item {
                    TextButton(onClick = model::load) {
                        Text(stringResource(R.string.files_retry))
                    }
                }
            } else {
                item { BeforeAfterHint(state.files) }
                Phase.entries.forEach { phase ->
                    val files = state.files.filter { it.phase == phase }
                    item(key = "header-${phase.wire}") {
                        SectionHeader(
                            phase = phase,
                            count = files.size,
                            progress = state.progress?.takeIf { it.phase == phase },
                            enabled = !busy,
                            onCamera = { takePhoto(phase) },
                            onGallery = { pickPhotos(phase) },
                            onPdf = { pickPdf(phase) },
                        )
                    }
                    items(files, key = { it.id }) { file ->
                        FileRow(file, onOpen = { model.open(file) }, onDelete = { deleting = file.id })
                    }
                }
            }
        }
    }

    state.files.firstOrNull { it.id == deleting }?.let { file ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.files_delete_title)) },
            text = { Text(stringResource(R.string.files_delete_text, file.name)) },
            confirmButton = {
                TextButton(onClick = {
                    model.delete(file.id)
                    deleting = null
                }) { Text(stringResource(R.string.files_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.files_cancel))
                }
            },
        )
    }
}

private fun isPdf(file: TenantFile) = file.name.endsWith(".pdf", ignoreCase = true)

/** How many "after" photos there are for the "before" ones, to compare at the end. */
@Composable
private fun BeforeAfterHint(files: List<TenantFile>) {
    val before = files.count { it.phase == Phase.BEFORE && !isPdf(it) }
    val after = files.count { it.phase == Phase.AFTER && !isPdf(it) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (before == 0) {
                Text(stringResource(R.string.files_hint_no_before))
            } else {
                Text(stringResource(R.string.files_hint_counts, before, after))
                LinearProgressIndicator(
                    progress = { minOf(after.toFloat() / before, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (after < before) {
                    Text(
                        pluralStringResource(
                            R.plurals.files_hint_missing, before - after, before - after),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    phase: Phase,
    count: Int,
    progress: Progress?,
    enabled: Boolean,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onPdf: () -> Unit,
) {
    val title = when (phase) {
        Phase.BEFORE -> R.string.files_before
        Phase.AFTER -> R.string.files_after
        Phase.DEPOSIT -> R.string.files_deposit
        Phase.CONTRACT -> R.string.files_contract
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            Text(pluralStringResource(R.plurals.files_count, count, count),
                style = MaterialTheme.typography.labelMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AddChip(R.string.files_camera, Icons.Filled.PhotoCamera, enabled, onCamera)
            AddChip(R.string.files_gallery, Icons.Filled.PhotoLibrary, enabled, onGallery)
            AddChip(R.string.files_pdf, Icons.Filled.PictureAsPdf, enabled, onPdf)
        }
        if (progress != null) {
            val step = if (progress.sending) R.string.files_sending else R.string.files_preparing
            Text(stringResource(step, progress.current, progress.total),
                style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AddChip(label: Int, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        enabled = enabled,
        label = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, contentDescription = null) },
    )
}

@Composable
private fun FileRow(file: TenantFile, onOpen: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onOpen),
        headlineContent = { Text(file.name) },
        leadingContent = {
            Icon(if (isPdf(file)) Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                contentDescription = null)
        },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.files_delete))
            }
        },
    )
}
