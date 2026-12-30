package dev.bastion.app.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.design.ApiDesignRepository
import dev.bastion.app.data.design.DemoDesignRepository
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.design.ItemGroup
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.domain.design.PlanRect
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.feature.design.R

/** Which dialog is open over the screen. */
internal sealed interface Editing {
    data class Room(val room: PlanRoom?, val rect: PlanRect) : Editing
    data class Record(val item: PlanItem?, val roomId: String?, val group: ItemGroup) : Editing
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesignScreen(session: AppSession, house: House, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val model = viewModel(key = "design-${session.hashCode()}-${house.id}") {
        val repository = session.keep<DesignRepository>("design") {
            session.client?.let { ApiDesignRepository(it) } ?: DemoDesignRepository()
        }
        DesignViewModel(context, DesignActions(repository), house.id)
    }
    val state by model.state.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(0) }
    var insideId by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    val inside = state.design?.plan?.rooms?.firstOrNull { it.id == insideId }

    BackHandler(enabled = inside != null) { insideId = null }

    val snackbar = remember { SnackbarHostState() }
    val notice = state.notice
    val message = notice?.let {
        it.text ?: if (it.arg == null) stringResource(it.res) else stringResource(it.res, it.arg)
    }
    val undoLabel = stringResource(R.string.design_undo)
    LaunchedEffect(notice) {
        if (notice == null || message == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message,
            actionLabel = if (notice.undo != null) undoLabel else null,
            duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        model.noticeShown(notice)
        if (result == SnackbarResult.ActionPerformed) notice.undo?.let(model::undo)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(inside?.name ?: stringResource(R.string.design_title)) },
                navigationIcon = {
                    IconButton(onClick = { if (inside != null) insideId = null else onBack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.design_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = model::load, enabled = !state.loading) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.design_refresh))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.busy || (state.loading && state.design != null)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (state.ai != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.design_ai_looking))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick = model::cancelSuggestion) {
                        Text(stringResource(R.string.design_cancel))
                    }
                }
            }
            val design = state.design
            when {
                design == null && state.loading ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                design == null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.loadError ?: stringResource(R.string.design_failed))
                    Button(onClick = model::load) {
                        Text(stringResource(R.string.design_retry))
                    }
                }
                inside != null -> RoomView(model, state, design, inside)
                else -> {
                    TabRow(selectedTabIndex = tab) {
                        listOf(R.string.design_tab_plan, R.string.design_tab_records)
                            .forEachIndexed { i, label ->
                                Tab(
                                    selected = tab == i,
                                    onClick = { tab = i },
                                    text = { Text(stringResource(label)) },
                                )
                            }
                    }
                    if (tab == 0) {
                        PlanTab(
                            model, state, design,
                            onEnter = { insideId = it },
                            onEdit = { editing = it },
                        )
                    } else {
                        RecordsTab(
                            model, design,
                            onEnter = { insideId = it },
                            onEdit = { editing = it },
                        )
                    }
                }
            }
        }
    }

    when (val open = editing) {
        is Editing.Room -> RoomDialog(
            open.room, open.rect, state.design?.houseRooms.orEmpty(),
            onSave = { model.saveRoom(it); editing = null },
            onDelete = { model.deleteRoom(it); editing = null },
            onDismiss = { editing = null },
        )
        is Editing.Record -> RecordDialog(
            open,
            onSave = { model.saveItem(it); editing = null },
            onDismiss = { editing = null },
        )
        null -> Unit
    }
    state.roomSuggestions?.let { rooms ->
        SuggestionsDialog(
            title = stringResource(R.string.design_ai_rooms_title),
            labels = rooms.map { it.name },
            onConfirm = { kept -> model.confirmRooms(rooms.filterIndexed { i, _ -> i in kept }) },
            onDismiss = model::dismissSuggestions,
        )
    }
    state.furnitureSuggestions?.let { pieces ->
        SuggestionsDialog(
            title = stringResource(R.string.design_ai_furniture_title),
            labels = pieces.map { stringResource(kindName(it.kind)) },
            onConfirm = { kept ->
                model.confirmFurniture(pieces.filterIndexed { i, _ -> i in kept })
            },
            onDismiss = model::dismissSuggestions,
        )
    }
}
