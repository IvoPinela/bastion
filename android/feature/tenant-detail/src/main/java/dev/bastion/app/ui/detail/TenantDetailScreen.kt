@file:OptIn(ExperimentalMaterial3Api::class)

package dev.bastion.app.ui.detail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.feature.tenantdetail.R
import dev.bastion.app.data.Repository
import dev.bastion.app.usecase.tenants.AddEventUseCase
import dev.bastion.app.usecase.tenants.AddPersonUseCase
import dev.bastion.app.usecase.tenants.DeleteEventUseCase
import dev.bastion.app.usecase.tenants.DeletePersonUseCase
import dev.bastion.app.usecase.tenants.GetTenantRecordUseCase
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
fun TenantDetailScreen(repository: Repository, houseId: String, tenantId: String,
                       onBack: () -> Unit, onFiles: () -> Unit) {
    val model: TenantDetailViewModel = viewModel(key = "detail-$houseId-$tenantId") {
        TenantDetailViewModel(
            GetTenantRecordUseCase(repository), AddPersonUseCase(repository),
            DeletePersonUseCase(repository), AddEventUseCase(repository),
            DeleteEventUseCase(repository), houseId, tenantId,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val content = state as? DetailState.Content

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var form by rememberSaveable { mutableStateOf<Form?>(null) }
    var completedAtOpen by rememberSaveable { mutableIntStateOf(0) }
    var deletion by remember { mutableStateOf<Deletion?>(null) }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val noDialler = stringResource(R.string.detail_no_dialler)
    val noMail = stringResource(R.string.detail_no_mail)

    fun open(intent: Intent, missing: String) {
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar(missing) }
        }
    }
    val contact = ContactActions(
        dial = { open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null)), noDialler) },
        mail = {
            open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(it, "@"))), noMail)
        },
    )
    fun openForm(wanted: Form) {
        model.clearError()
        completedAtOpen = content?.completed ?: 0
        form = wanted
    }

    LaunchedEffect(content?.completed) {
        if (content != null && content.completed > completedAtOpen) form = null
    }
    // While a form is open it shows the error itself.
    LaunchedEffect(content?.actionError, form) {
        val message = content?.actionError
        if (message != null && form == null) {
            snackbar.showSnackbar(message)
            model.clearError()
        }
    }

    val titles = listOf(R.string.detail_tab_summary, R.string.detail_tab_people,
        R.string.detail_tab_repairs, R.string.detail_tab_history)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(content?.tenant?.name ?: stringResource(R.string.detail_title),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.detail_back))
                    }
                },
                actions = {
                    if (content != null) {
                        IconButton(onClick = onFiles) {
                            Icon(Icons.Filled.Folder, stringResource(R.string.detail_files))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            val wanted = when (tab) {
                1 -> Form.PERSON
                2 -> Form.REPAIR
                3 -> Form.ENTRY
                else -> null
            }
            if (content != null && wanted != null) {
                FloatingActionButton(onClick = { openForm(wanted) }) {
                    Icon(Icons.Filled.Add, stringResource(wanted.title))
                }
            }
        },
    ) { padding ->
        val body = Modifier.fillMaxSize().padding(padding)
        when (val current = state) {
            DetailState.Loading -> Box(body, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is DetailState.Error -> Column(
                body.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(current.message ?: stringResource(R.string.detail_not_found))
                Button(onClick = model::load) { Text(stringResource(R.string.detail_retry)) }
            }
            is DetailState.Content -> Column(body) {
                TabRow(selectedTabIndex = tab) {
                    titles.forEachIndexed { index, title ->
                        Tab(
                            selected = tab == index,
                            onClick = { tab = index },
                            text = {
                                Text(stringResource(title), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            },
                        )
                    }
                }
                if (current.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val today = LocalDate.now()
                when (tab) {
                    0 -> SummaryTab(current, today, contact, onFiles)
                    1 -> PeopleTab(current, today, contact, onDelete = { person ->
                        person.id?.let { deletion = Deletion(it, person.name, true) }
                    })
                    2 -> RepairsTab(current.events, onDelete = { event, name ->
                        event.id?.let { deletion = Deletion(it, name, false) }
                    })
                    else -> HistoryTab(current, onDelete = { event, name ->
                        event.id?.let { deletion = Deletion(it, name, false) }
                    })
                }
            }
        }
    }

    val open = form
    if (open != null && content != null) {
        val close = { form = null; model.clearError() }
        when (open) {
            Form.PERSON -> PersonForm(tenantId, content.busy, content.actionError, close,
                model::addPerson)
            Form.REPAIR -> RepairForm(tenantId, content.busy, content.actionError, close,
                model::addEvent)
            Form.ENTRY -> EntryForm(tenantId, content.busy, content.actionError, close,
                model::addEvent)
        }
    }

    deletion?.let { wanted ->
        AlertDialog(
            onDismissRequest = { deletion = null },
            title = { Text(stringResource(R.string.detail_delete_title)) },
            text = { Text(stringResource(R.string.detail_delete_text, wanted.name)) },
            confirmButton = {
                TextButton(
                    enabled = content?.busy == false,
                    onClick = {
                        if (wanted.isPerson) model.deletePerson(wanted.id)
                        else model.deleteEvent(wanted.id)
                        deletion = null
                    },
                ) { Text(stringResource(R.string.detail_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deletion = null }) {
                    Text(stringResource(R.string.detail_cancel))
                }
            },
        )
    }
}

private data class Deletion(val id: String, val name: String, val isPerson: Boolean)

internal class ContactActions(val dial: (String) -> Unit, val mail: (String) -> Unit)
