@file:OptIn(ExperimentalMaterial3Api::class)

package dev.bastion.app.ui.works

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.works.ApiWorksRepository
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.SharedFile
import dev.bastion.feature.works.R

@Composable
fun WorksScreen(
    session: AppSession,
    house: House,
    onBack: () -> Unit,
    /** An invoice shared by another app, to start a new expense with. */
    shared: SharedFile? = null,
    onSharedTaken: () -> Unit = {},
) {
    val model = hiltViewModel<WorksViewModel, WorksViewModel.Factory>(
        key = "works-${session.hashCode()}-${house.id}",
    ) { it.create(house) }
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        val text = context.getString(notice.text, notice.arg)
        snackbar.showSnackbar(text)
        model.noticeShown()
    }
    LaunchedEffect(state.openUrl) {
        val url = state.openUrl ?: return@LaunchedEffect
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            model.notify(Notice(R.string.works_no_app))
        }
        model.urlOpened()
    }

    val works = state.works
    val form = state.form
    // An expense already open is not disturbed: the file waits until it is closed.
    if (shared != null && works != null) {
        LaunchedEffect(shared, form == null) {
            if (form != null) {
                model.notify(Notice(R.string.works_shared_waits))
                return@LaunchedEffect
            }
            val invoice = sharedInvoice(context, shared)
            if (invoice == null) {
                model.notify(Notice(R.string.works_file_unreadable))
            } else {
                model.addNew()
                model.readInvoice(invoice.file, invoice.picture)
            }
            onSharedTaken()
        }
    }
    val expense = works?.expenses?.firstOrNull { it.id == state.openExpense }

    // Scaffold consumes no Back by itself; a write in progress keeps the screen.
    BackHandler(enabled = form != null || expense != null || state.busy) {
        if (form != null) model.leaveForm() else if (!state.busy) model.open(null)
    }

    if (form != null && works != null) {
        ExpenseFormScreen(model, state, works, form, snackbar)
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(expense?.supplier ?: works?.house?.name ?: house.name) },
                    navigationIcon = {
                        IconButton(
                            enabled = !state.busy,
                            onClick = { if (expense != null) model.open(null) else onBack() },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.works_back))
                        }
                    },
                    actions = {
                        IconButton(enabled = !state.busy && !state.loading, onClick = model::load) {
                            Icon(Icons.Filled.Refresh, stringResource(R.string.works_refresh))
                        }
                    },
                )
            },
            bottomBar = {
                if (expense == null) {
                    NavigationBar {
                        listOf(
                            Triple(Tab.OVERVIEW, R.string.works_overview, Icons.Filled.BarChart),
                            Triple(Tab.ROOMS, R.string.works_rooms, Icons.Filled.MeetingRoom),
                            Triple(Tab.EXPENSES, R.string.works_expenses, Icons.Filled.Receipt),
                        ).forEach { (tab, label, icon) ->
                            NavigationBarItem(
                                selected = state.tab == tab,
                                onClick = { model.show(tab) },
                                icon = { Icon(icon, null) },
                                label = { Text(stringResource(label)) },
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (works != null && expense == null) {
                    val rooms = state.tab == Tab.ROOMS
                    ExtendedFloatingActionButton(
                        onClick = { if (rooms) model.ask(Dialog.RoomEdit(null)) else model.addNew() },
                        icon = { Icon(Icons.Filled.Add, null) },
                        text = {
                            Text(
                                stringResource(
                                    if (rooms) R.string.works_new_room else R.string.works_add_expense,
                                ),
                            )
                        },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                state.loadError?.let { error ->
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(error)
                        TextButton(onClick = model::load) { Text(stringResource(R.string.works_retry)) }
                    }
                }
                when {
                    works == null -> if (state.loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    expense != null -> ExpenseDetail(model, state, works, expense)
                    state.tab == Tab.OVERVIEW -> OverviewTab(model, works)
                    state.tab == Tab.ROOMS -> RoomsTab(model, works)
                    else -> ExpensesTab(model, state, works)
                }
            }
            if (state.busy || (state.loading && works != null)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
            }
        }
    }
    WorksDialogs(model, state)
}
