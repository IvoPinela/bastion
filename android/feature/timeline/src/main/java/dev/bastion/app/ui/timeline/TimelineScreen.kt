package dev.bastion.app.ui.timeline

import dev.bastion.app.domain.localDecimals
import dev.bastion.app.domain.monthText
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Plumbing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.domain.House
import dev.bastion.app.domain.timeline.TimelineEntry
import dev.bastion.app.domain.timeline.TimelineKind
import dev.bastion.app.domain.timeline.TimelineType
import dev.bastion.app.ui.FloatCard
import dev.bastion.app.ui.Skeleton
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.feature.timeline.R
import java.math.BigDecimal


private val TimelineKind.label: Int
    get() = when (this) {
        TimelineKind.WORKS -> R.string.timeline_works
        TimelineKind.PAYMENTS -> R.string.timeline_payments
        TimelineKind.CONDOMINIUM -> R.string.timeline_condo
        TimelineKind.TENANTS -> R.string.timeline_tenants
        TimelineKind.REPAIRS -> R.string.timeline_repairs
        TimelineKind.PHOTOS -> R.string.timeline_photos
    }

private val TimelineKind.icon: ImageVector
    get() = when (this) {
        TimelineKind.WORKS -> Icons.Filled.Build
        TimelineKind.PAYMENTS -> Icons.Filled.Euro
        TimelineKind.CONDOMINIUM -> Icons.Filled.Apartment
        TimelineKind.TENANTS -> Icons.Filled.Group
        TimelineKind.REPAIRS -> Icons.Filled.Plumbing
        TimelineKind.PHOTOS -> Icons.Filled.Photo
    }

/** [onOpen] goes to the screen where the record is kept. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    sessionKey: Int,
    house: House,
    onBack: () -> Unit,
    onOpen: (TimelineEntry) -> Unit,
) {
    val model = hiltViewModel<TimelineViewModel>(key = "timeline-$sessionKey-${house.id}")
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(house.id) { model.load(house) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.timeline_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.timeline_back))
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf(null) + TimelineKind.entries).forEach { kind ->
                    FilterChip(
                        selected = state.kind == kind,
                        onClick = { model.filter(kind) },
                        label = { Text(stringResource(kind?.label ?: R.string.timeline_all)) },
                    )
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.loading) item { Skeleton() }
                state.error?.let { error ->
                    item {
                        Column {
                            Text(error)
                            TextButton(onClick = { model.load(house) }) {
                                Text(stringResource(R.string.timeline_retry))
                            }
                        }
                    }
                }
                if (!state.loading && state.error == null && state.shown.isEmpty()) {
                    item { Text(stringResource(R.string.timeline_empty)) }
                }
                state.shown.groupBy { it.date.year }.forEach { (year, entries) ->
                    item { Text("$year", style = MaterialTheme.typography.titleMedium) }
                    entries.forEach { entry -> item { EntryCard(entry) { onOpen(entry) } } }
                }
            }
        }
    }
}

@Composable
private fun EntryCard(entry: TimelineEntry, onClick: () -> Unit) {
    val kind = entry.type.kind
    FloatCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(headline(entry)) },
            supportingContent = { Text(about(entry)) },
            leadingContent = { Icon(kind.icon, stringResource(kind.label)) },
            trailingContent = entry.amount?.let { { Text(money(it)) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
private fun headline(entry: TimelineEntry): String = when (entry.type) {
    TimelineType.LOAN_CHANGE -> stringResource(R.string.timeline_loan)
    TimelineType.RENT -> stringResource(R.string.timeline_rent, entry.subject)
    TimelineType.MOVED_IN -> stringResource(R.string.timeline_moved_in, entry.subject)
    TimelineType.MOVED_OUT -> stringResource(R.string.timeline_moved_out, entry.subject)
    TimelineType.PHOTOS_BEFORE -> stringResource(R.string.timeline_photos_before)
    TimelineType.PHOTOS_AFTER -> stringResource(R.string.timeline_photos_after)
    else -> entry.subject.ifEmpty { stringResource(R.string.timeline_payment) }
}

private fun percent(value: BigDecimal?) =
    localDecimals(value?.stripTrailingZeros()?.toPlainString().orEmpty())

@Composable
private fun about(entry: TimelineEntry): String {
    val date = when {
        entry.dayKnown -> dateText(entry.date)
        entry.monthKnown -> monthText(entry.date)
        else -> entry.date.year.toString()
    }
    val detail = when (entry.type) {
        TimelineType.LOAN_CHANGE -> stringResource(R.string.timeline_rate,
            percent(entry.oldRate), percent(entry.newRate))
        TimelineType.PHOTOS_BEFORE, TimelineType.PHOTOS_AFTER ->
            stringResource(R.string.timeline_files, entry.subject, entry.photos)
        TimelineType.CONDO_WORK -> stringResource(R.string.timeline_share)
        else -> entry.detail
    }
    return listOf(
        date,
        detail,
        if (entry.planned) stringResource(R.string.timeline_planned) else "",
        if (entry.openRepair) stringResource(R.string.timeline_open_repair) else "",
    ).filter { it.isNotEmpty() }.joinToString(" · ")
}
