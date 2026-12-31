package dev.bastion.app.ui.property

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import dev.bastion.app.data.property.propertyRepository
import dev.bastion.app.domain.House
import dev.bastion.feature.property.R

private enum class Tab(val label: Int) {
    HOUSE(R.string.property_tab_house),
    MONEY(R.string.property_tab_money),
    LOAN(R.string.property_tab_loan),
    RENT(R.string.property_tab_rent),
}

/** False when no application on the phone can show the address. */
internal fun Context.view(address: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    true
} catch (e: ActivityNotFoundException) {
    false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PropertyScreen(house: House, onBack: () -> Unit) {
    val model: PropertyViewModel = hiltViewModel<PropertyViewModel, PropertyViewModel.Factory>(
        key = "property-${house.id}",
    ) { it.create(house.id) }
    val state by model.state.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(Tab.HOUSE) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    val message = state.message?.let { it.text ?: stringResource(it.res) }
    LaunchedEffect(state.message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            model.messageShown()
        }
    }
    LaunchedEffect(state.openUrl) {
        state.openUrl?.let {
            model.urlOpened()
            if (!context.view(it)) model.notify(R.string.property_no_app)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.property_title, house.name)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.property_back))
                    }
                },
                actions = {
                    IconButton(onClick = model::load) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.property_refresh))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Tab.entries.forEach {
                    FilterChip(
                        selected = section == it,
                        onClick = { section = it },
                        label = { Text(stringResource(it.label)) },
                    )
                }
            }
            if (state.loading || state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val overview = state.overview
            when {
                overview != null -> when (section) {
                    Tab.HOUSE -> HouseTab(overview, state.busy, model)
                    Tab.MONEY -> MoneyTab(overview, model)
                    Tab.LOAN -> LoanTab(overview, state.comparison, model)
                    Tab.RENT -> RentTab(overview, model)
                }
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    CircularProgressIndicator()
                }
                else -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.loadError?.let { it.text ?: stringResource(it.res) }
                        ?: stringResource(R.string.property_failed))
                    Button(onClick = model::load) {
                        Text(stringResource(R.string.property_retry))
                    }
                }
            }
        }
    }
    PropertyDialogs(state, model)
}
