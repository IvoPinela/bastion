@file:OptIn(ExperimentalMaterial3Api::class)

package dev.bastion.app.ui.tenants

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.feature.tenants.R
import dev.bastion.app.data.Repository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.colours
import dev.bastion.app.usecase.GetHousesUseCase
import dev.bastion.app.usecase.tenants.DeleteTenantUseCase
import dev.bastion.app.usecase.tenants.GetEventsUseCase
import dev.bastion.app.usecase.tenants.GetPeopleUseCase
import dev.bastion.app.usecase.tenants.GetTenantsUseCase
import dev.bastion.app.usecase.tenants.SaveTenantUseCase
import java.text.Normalizer
import java.time.LocalDate
import kotlinx.coroutines.launch

private enum class Filter(val label: Int) {
    ALL(R.string.tenants_filter_all),
    NOW(R.string.tenants_filter_now),
    LEFT(R.string.tenants_filter_left);

    fun accepts(tenant: Tenant, today: LocalDate): Boolean {
        val end = tenant.end
        val gone = end != null && end < today
        return when (this) {
            ALL -> true
            NOW -> !gone && tenant.start <= today
            LEFT -> gone
        }
    }
}

private val MARKS = Regex("\\p{Mn}+")

/** For searching without minding capitals or accents. */
private fun plain(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

@Composable
fun TenantsScreen(repository: Repository, house: House?, onHouse: (House) -> Unit,
                  onOpen: (String) -> Unit, onCalendar: () -> Unit, onSignOut: () -> Unit) {
    val model = viewModel(key = "tenants-${System.identityHashCode(repository)}") {
        TenantsViewModel(
            GetHousesUseCase(repository), GetTenantsUseCase(repository),
            GetPeopleUseCase(repository), GetEventsUseCase(repository),
            SaveTenantUseCase(repository), DeleteTenantUseCase(repository),
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val form by model.form.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val content = state as? TenantsState.Content
    val snackbar = remember { SnackbarHostState() }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    // Runs on the first show and each time the screen is returned to.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.load(house?.id) }

    LaunchedEffect(content?.house) {
        val found = content?.house
        if (house == null && found != null) onHouse(found)
    }

    val failure = stringResource(R.string.tenants_failure)
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.showSnackbar(it.message ?: failure)
            model.noticeShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(content?.house?.name ?: stringResource(R.string.tenants_title),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    IconButton(onClick = onCalendar, enabled = content?.house != null) {
                        Icon(Icons.Filled.CalendarMonth, stringResource(R.string.tenants_calendar))
                    }
                    IconButton(onClick = { model.load(house?.id) }) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.tenants_refresh))
                    }
                    IconButton(onClick = onSignOut) {
                        Icon(Icons.AutoMirrored.Filled.Logout,
                            stringResource(R.string.tenants_sign_out))
                    }
                },
            )
        },
        floatingActionButton = {
            if (content?.house != null) {
                ExtendedFloatingActionButton(
                    onClick = { model.openForm(null) },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text(stringResource(R.string.tenants_add)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            when (val current = state) {
                TenantsState.Loading ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                is TenantsState.Error -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(current.message ?: failure, textAlign = TextAlign.Center)
                    Button(onClick = { model.load(house?.id) }) {
                        Text(stringResource(R.string.tenants_retry))
                    }
                }
                is TenantsState.Content -> {
                    TenantList(
                        content = current,
                        onHouse = {
                            onHouse(it)
                            model.load(it.id)
                        },
                        onOpen = onOpen,
                        onEdit = model::openForm,
                        onDelete = { deleting = it },
                    )
                    if (current.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }

    form?.let { TenantFormDialog(it, onSave = model::save, onClose = model::closeForm) }

    val doomed = content?.tenants?.firstOrNull { it.id == deleting }
    if (doomed != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.tenants_delete_title, doomed.name)) },
            text = { Text(stringResource(R.string.tenants_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    doomed.id?.let(model::delete)
                    deleting = null
                }) {
                    Text(stringResource(R.string.tenants_delete),
                        color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.tenants_cancel))
                }
            },
        )
    }
}

@Composable
private fun TenantList(content: TenantsState.Content, onHouse: (House) -> Unit,
                       onOpen: (String) -> Unit, onEdit: (Tenant) -> Unit,
                       onDelete: (String) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val tint = remember(content.tenants) { colours(content.tenants) }
    val wanted = plain(search.trim())
    val shown = content.tenants.filter { filter.accepts(it, today) && wanted in plain(it.name) }
    val picker = content.houses.size > 1
    // Items that come before the first tenant card.
    val header = (if (picker) 1 else 0) + 3

    LazyColumn(
        state = list,
        modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (picker) {
            item(key = "houses") {
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    content.houses.forEach {
                        FilterChip(selected = it.id == content.house?.id,
                            onClick = { onHouse(it) }, label = { Text(it.name) })
                    }
                }
            }
        }
        if (content.tenants.isEmpty()) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (content.house == null) R.string.tenants_no_house
                        else R.string.tenants_start_here),
                        style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    if (content.house != null) {
                        Text(stringResource(R.string.tenants_start_hint),
                            textAlign = TextAlign.Center)
                    }
                }
            }
            return@LazyColumn
        }
        item(key = "summary") { SummaryCard(content, today) }
        item(key = "timeline") {
            TimelineCard(content.tenants, tint, today) { id ->
                // Clear what could hide the card, then bring it into view.
                search = ""
                filter = Filter.ALL
                expanded = id
                val at = content.tenants.indexOfFirst { it.id == id }
                if (at >= 0) scope.launch { list.animateScrollToItem(header + at) }
            }
        }
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.tenants_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Clear,
                                    stringResource(R.string.tenants_clear_search))
                            }
                        }
                    },
                )
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Filter.entries.forEach {
                        FilterChip(selected = filter == it, onClick = { filter = it },
                            label = { Text(stringResource(it.label)) })
                    }
                }
            }
        }
        items(shown, key = { "tenant-${it.id}" }) { tenant ->
            val id = tenant.id.orEmpty()
            TenantCard(
                tenant = tenant,
                colour = tint[id],
                people = content.people.count { it.tenantId == id },
                events = content.events.filter { it.tenantId == id },
                today = today,
                expanded = expanded == id,
                onToggle = { expanded = if (expanded == id) null else id },
                onOpen = { onOpen(id) },
                onEdit = { onEdit(tenant) },
                onDelete = { onDelete(id) },
                modifier = Modifier.animateItem(),
            )
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                Text(stringResource(R.string.tenants_none_match),
                    Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
            }
        }
    }
}
