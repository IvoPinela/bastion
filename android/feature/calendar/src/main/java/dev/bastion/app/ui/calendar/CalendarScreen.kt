package dev.bastion.app.ui.calendar

import dev.bastion.app.ui.FloatCard
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.feature.calendar.R
import dev.bastion.app.data.Repository
import dev.bastion.app.usecase.tenants.GetTenantsUseCase

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(houseId: String, onBack: () -> Unit,
                   onOpen: (String) -> Unit) {
    val model: CalendarViewModel = hiltViewModel<CalendarViewModel, CalendarViewModel.Factory>(
        key = "calendar-$houseId",
    ) { it.create(houseId) }
    val state by model.state.collectAsStateWithLifecycle()
    // Each time the screen comes back, a tenant may have been changed.
    LaunchedEffect(model) { model.load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.calendar_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.calendar_back))
                    }
                },
            )
        },
    ) { padding ->
        when (val now = state) {
            CalendarUiState.Loading -> Centred(padding) { CircularProgressIndicator() }
            is CalendarUiState.Error -> Centred(padding) {
                Text(now.message.ifBlank { stringResource(R.string.calendar_error) },
                    textAlign = TextAlign.Center)
                Button(onClick = model::load) { Text(stringResource(R.string.calendar_retry)) }
            }
            is CalendarUiState.Ready ->
                if (now.data.tenants.isEmpty()) {
                    Centred(padding) {
                        Text(stringResource(R.string.calendar_no_tenants),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center)
                        Text(stringResource(R.string.calendar_no_tenants_hint),
                            textAlign = TextAlign.Center)
                    }
                } else {
                    Content(now, padding, model, onOpen)
                }
        }
    }
}

@Composable
private fun Centred(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(padding).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun Content(state: CalendarUiState.Ready, padding: PaddingValues,
                    model: CalendarViewModel, onOpen: (String) -> Unit) {
    val data = state.data
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section {
            MonthBar(data, state.month, onShow = model::show, onStep = model::step)
            WeekdayHeader()
            Box(Modifier.fillMaxWidth().monthSwipe(model::step)) {
                AnimatedContent(
                    targetState = state.month,
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally { it * direction } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it * direction } + fadeOut())
                    },
                    label = "month",
                ) { month ->
                    MonthGrid(data, month, state.picked, onPick = model::pick)
                }
            }
            Legend(data)
        }
        state.picked?.let { PickedDay(data, it, onOpen) }
        MonthFigures(data, state.month)
        YearView(data, state.month, onShow = model::show)
        Breaks(data, state.month.year)
    }
}

@Composable
internal fun Section(content: @Composable ColumnScope.() -> Unit) {
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content)
    }
}
