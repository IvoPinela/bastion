@file:OptIn(ExperimentalMaterial3Api::class)

package dev.bastion.app.ui.security

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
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
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.security.securityRepository
import dev.bastion.app.domain.House
import dev.bastion.feature.security.R

private enum class Page(val label: Int) {
    STATUS(R.string.security_tab_status),
    DEVICES(R.string.security_tab_devices),
    ALERTS(R.string.security_tab_alerts),
    PROTECT(R.string.security_tab_protect),
    SMART(R.string.security_tab_smart),
}

@Composable
fun SecurityScreen(session: AppSession, house: House, onBack: () -> Unit) {
    val key = "${session.hashCode()}-${house.id}"
    val model = hiltViewModel<SecurityViewModel, SecurityViewModel.Factory>(
        key = "security-$key",
    ) { it.create(house.id) }
    val smart = hiltViewModel<SmartViewModel, SmartViewModel.Factory>(
        key = "smart-$key",
    ) { it.create(house.id) }
    val state by model.state.collectAsStateWithLifecycle()
    val smartState by smart.state.collectAsStateWithLifecycle()
    val hardening by model.hardening.collectAsStateWithLifecycle()
    val created by model.newScanner.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val smartNotice by smart.notice.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val page = Page.entries[selected]
    val ready = state as? NetworkState.Ready
    val snackbar = remember { SnackbarHostState() }

    // Runs on the first show and each time the app is returned to.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        model.load()
        if (page == Page.SMART) smart.load()
    }
    // Lights are switched elsewhere too: read again each time the tab is opened.
    LaunchedEffect(page) {
        if (page == Page.SMART) smart.load()
    }

    Told(notice, snackbar, model::noticeShown)
    Told(smartNotice, snackbar, smart::noticeShown)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.security_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.security_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (page == Page.SMART) smart.load() else model.load()
                    }) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.security_reload))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryScrollableTabRow(selectedTabIndex = selected, edgePadding = 8.dp) {
                Page.entries.forEach {
                    Tab(selected = it == page, onClick = { selected = it.ordinal },
                        text = { Text(stringResource(it.label)) })
                }
            }
            if (session.isDemo) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Muted(stringResource(R.string.security_demo))
                }
            }
            if (ready != null && (ready.refreshing || ready.busy)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                when {
                    page == Page.SMART ->
                        SmartTab(smartState, house.id, smart::load, smart::switch)
                    page == Page.PROTECT -> ProtectTab(
                        done = hardening,
                        scanners = ready?.data?.scanners,
                        busy = ready?.busy == true,
                        onTick = model::tick,
                        onCreate = model::createScanner,
                        onRevoke = model::revokeScanner,
                    )
                    ready != null -> when (page) {
                        Page.DEVICES -> DevicesTab(ready.data, ready.busy, model::saveDevice)
                        Page.ALERTS ->
                            AlertsTab(ready.data, ready.busy, model::setAlert, model::saveDevice)
                        else -> StatusTab(house.name, ready.data, ready.status, model::notify)
                    }
                    else -> Waiting(state, model::load)
                }
            }
        }
    }

    created?.let { TokenDialog(it, session.isDemo, model::tokenSaved) }
}

@Composable
private fun Waiting(state: NetworkState, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (state is NetworkState.Error) {
            Text(state.message ?: stringResource(R.string.security_failure))
            Button(onClick = onRetry) { Text(stringResource(R.string.security_retry)) }
        } else {
            CircularProgressIndicator()
        }
    }
}

/** Shows a notice once, with a way back when there is one. */
@Composable
private fun Told(notice: Notice?, snackbar: SnackbarHostState, onShown: () -> Unit) {
    val context = LocalContext.current
    val failure = stringResource(R.string.security_failure)
    val undo = stringResource(R.string.security_undo)
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        val message = notice.text
            ?: if (notice.res != 0) context.getString(notice.res) else failure
        val result = snackbar.showSnackbar(
            message,
            actionLabel = if (notice.undo != null) undo else null,
            duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        onShown()
        if (result == SnackbarResult.ActionPerformed) notice.undo?.invoke()
    }
}
