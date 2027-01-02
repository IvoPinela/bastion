package dev.bastion.app.ui.home

import dev.bastion.app.ui.ThemeButton
import dev.bastion.app.ui.FloatCard
import dev.bastion.app.ui.Skeleton
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import dev.bastion.app.data.WidgetFigure
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.domain.House
import dev.bastion.app.usecase.GetHousesUseCase
import dev.bastion.feature.home.R

/** An area of the app; [route] is what the navigation uses. */
enum class Area(val route: String, val title: Int, val hint: Int, val icon: ImageVector) {
    WORKS("works", R.string.home_works, R.string.home_works_hint, Icons.Filled.Build),
    PROPERTY("property", R.string.home_property, R.string.home_property_hint, Icons.Filled.HomeWork),
    TIMELINE("timeline", R.string.home_timeline, R.string.home_timeline_hint, Icons.Filled.History),
    AGENDA("agenda", R.string.home_alerts, R.string.home_alerts_hint, Icons.Filled.Notifications),
    TENANTS("tenants", R.string.home_tenants, R.string.home_tenants_hint, Icons.Filled.Group),
    FINANCE("finance", R.string.home_finance, R.string.home_finance_hint, Icons.Filled.Calculate),
    DESIGN("design", R.string.home_design, R.string.home_design_hint, Icons.Filled.Map),
    SECURITY("security", R.string.home_security, R.string.home_security_hint, Icons.Filled.Security),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    sessionKey: Int,
    house: House?,
    onHouse: (House) -> Unit,
    onOpen: (Area) -> Unit,
    onSignOut: () -> Unit,
    /** Changes when an expense was added from outside this screen. */
    refresh: Int = 0,
) {
    val model = hiltViewModel<HomeViewModel>(key = "home-$sessionKey")
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.load() }
    LaunchedEffect(state.houses) {
        val current = state.houses.firstOrNull { it.id == house?.id } ?: state.houses.firstOrNull()
        if (current != null && current != house) onHouse(current)
    }
    val summary by model.summary.collectAsStateWithLifecycle()
    LaunchedEffect(house?.id, refresh) { house?.let { model.summarise(it.id) } }
    val context = LocalContext.current.applicationContext
    LaunchedEffect(summary) {
        // The widget is not moved back to an older figure.
        summary?.takeIf { !it.saved }?.spent?.let { WidgetFigure(context).save(it) }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(house?.name ?: "Bastion") },
            actions = {
                ThemeButton()
                IconButton(onClick = onSignOut) {
                    Icon(Icons.AutoMirrored.Filled.Logout, stringResource(R.string.home_sign_out))
                }
            },
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.loading) item { Skeleton() }
            state.error?.let { error ->
                item {
                    Column {
                        Text(error)
                        TextButton(onClick = model::load) { Text(stringResource(R.string.home_retry)) }
                    }
                }
            }
            if (!state.loading && state.error == null && state.houses.isEmpty()) {
                item { Text(stringResource(R.string.home_no_house)) }
            }
            if (state.houses.size > 1) {
                items(state.houses, key = { it.id }) {
                    FilterChip(selected = it == house, onClick = { onHouse(it) }, label = { Text(it.name) })
                }
            }
            if (house != null) {
                // The place is kept from the start, so that the list does not open
                // scrolled past the summary when it arrives.
                item(key = "summary") {
                    summary?.let { today ->
                        SummaryCard(today) { amount, what, category ->
                            model.spend(house.id, amount, what, category)
                        }
                    }
                }
                items(Area.entries, key = { it.route }) { area ->
                    FloatCard(onClick = { onOpen(area) }, modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(stringResource(area.title)) },
                            supportingContent = { Text(stringResource(area.hint)) },
                            leadingContent = { Icon(area.icon, null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
            }
        }
    }
}
