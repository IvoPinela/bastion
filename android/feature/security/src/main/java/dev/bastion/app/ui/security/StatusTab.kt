package dev.bastion.app.ui.security

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Action
import dev.bastion.app.domain.security.NetworkLevel
import dev.bastion.app.domain.security.NetworkStatus
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.Severity
import dev.bastion.app.domain.security.actionPlan
import dev.bastion.app.domain.security.exposedServices
import dev.bastion.app.domain.security.postureChecks
import dev.bastion.app.domain.security.recentChanges
import dev.bastion.feature.security.R
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FIRST_ACTIONS = 5
private const val MAX_SERVICE_BARS = 8

internal val NetworkStatus.headline: Int
    get() = when (level) {
        NetworkLevel.NOT_MONITORED -> R.string.security_level_unknown
        NetworkLevel.CRITICAL -> R.string.security_level_critical
        NetworkLevel.WARNING -> R.string.security_level_warning
        NetworkLevel.STALE -> R.string.security_level_stale
        NetworkLevel.NO_DEVICES -> R.string.security_level_empty
        NetworkLevel.REVIEW -> R.string.security_level_review
        NetworkLevel.OK -> R.string.security_level_ok
    }

internal val NetworkStatus.detail: Int
    get() = when (level) {
        NetworkLevel.NOT_MONITORED ->
            if (hasActiveScanner) R.string.security_detail_waiting
            else R.string.security_detail_no_scanner
        NetworkLevel.CRITICAL -> R.string.security_detail_critical
        NetworkLevel.WARNING -> R.string.security_detail_warning
        NetworkLevel.STALE -> R.string.security_detail_stale
        NetworkLevel.NO_DEVICES -> R.string.security_detail_empty
        NetworkLevel.REVIEW -> R.string.security_detail_review
        NetworkLevel.OK -> R.string.security_detail_ok
    }

@Composable
internal fun StatusTab(
    houseName: String,
    data: SecurityData,
    status: NetworkStatus,
    onNotice: (Int) -> Unit,
) {
    var allActions by rememberSaveable { mutableStateOf(false) }
    TabList {
        item { StatusCard(status, data.devices.size) }
        // Without any result, setting up the scanner is the thing to do.
        if (status.lastScan == null) {
            item { Text(stringResource(R.string.security_setup_hint)) }
            return@TabList
        }
        item { GaugeCard(status, data) }
        item { ScoreCard(data.devices) }
        item { ExposureCard(data.devices) }
        item { PlanCard(data, status, allActions) { allActions = true } }
        item { WeekCard(data) }
        item { ReportCard(houseName, data, status, onNotice) }
        if (data.devices.isNotEmpty()) {
            item {
                Section(stringResource(R.string.security_donut_title)) {
                    Donut(data.devices.size - status.unknown, status.unknown)
                }
            }
        }
        item {
            Section(stringResource(R.string.security_severity_title)) {
                Bars(Severity.entries.map {
                    Bar(it.icon, stringResource(it.word), status.counts[it] ?: 0, severityColor(it))
                })
            }
        }
        val services = exposedServices(data.devices)
        if (services.isNotEmpty()) {
            item {
                Section(stringResource(R.string.security_services_title)) {
                    Muted(stringResource(R.string.security_services_hint))
                    Bars(services.take(MAX_SERVICE_BARS).map { service ->
                        val severity = service.risk?.severity
                        if (severity == null) {
                            Bar(Icons.Filled.Lan, service.label, service.devices,
                                MaterialTheme.colorScheme.primary)
                        } else {
                            Bar(severity.icon,
                                "${service.label} · ${stringResource(severity.word)}",
                                service.devices, severityColor(severity))
                        }
                    })
                    if (services.size > MAX_SERVICE_BARS) {
                        Muted(stringResource(R.string.security_and_more,
                            services.size - MAX_SERVICE_BARS))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(status: NetworkStatus, total: Int) {
    val icon = when (status.level) {
        NetworkLevel.NOT_MONITORED -> Icons.AutoMirrored.Filled.HelpOutline
        NetworkLevel.CRITICAL -> Icons.Filled.Dangerous
        NetworkLevel.WARNING -> Icons.Filled.Warning
        NetworkLevel.STALE -> Icons.Filled.History
        NetworkLevel.OK -> Icons.Filled.CheckCircle
        NetworkLevel.NO_DEVICES, NetworkLevel.REVIEW -> Icons.Filled.Info
    }
    val color = if (status.level == NetworkLevel.CRITICAL) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface
    Section {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(32.dp), color)
            Text(stringResource(status.headline), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = color)
        }
        Text(stringResource(status.detail))
        LabelValue(stringResource(R.string.security_last_scan),
            status.lastScan?.let(::momentText) ?: stringResource(R.string.security_never))
        if (status.stale) {
            StatusLine(Icons.Filled.History, stringResource(R.string.security_stale_hint))
        }
        if (status.lastScan != null) {
            LabelValue(stringResource(R.string.security_risky_open), "${status.riskyOpen}")
            LabelValue(stringResource(R.string.security_devices_found), "$total")
            LabelValue(stringResource(R.string.security_not_known_count), "${status.unknown}")
        }
        Muted(stringResource(R.string.security_limits))
    }
}

@Composable
private fun GaugeCard(status: NetworkStatus, data: SecurityData) {
    val checks = postureChecks(status, data.devices)
    val passed = checks.count { it.second == true }
    Section(stringResource(R.string.security_gauge_title)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Gauge(passed, checks.size,
                if (status.level == NetworkLevel.CRITICAL) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary)
            Text(
                if (passed == checks.size) stringResource(R.string.security_gauge_all)
                else stringResource(R.string.security_gauge_some,
                    checks.size - passed, checks.size),
                textAlign = TextAlign.Center,
            )
        }
        checks.forEach { (check, ok) ->
            val text = stringResource(check.text)
            when (ok) {
                null -> StatusLine(Icons.AutoMirrored.Filled.HelpOutline,
                    stringResource(R.string.security_cannot_tell, text))
                true -> StatusLine(Icons.Filled.CheckCircle,
                    stringResource(R.string.security_passed, text))
                false -> StatusLine(Icons.Filled.Cancel,
                    stringResource(R.string.security_not_passed, text))
            }
        }
        Muted(stringResource(R.string.security_gauge_how, checks.size))
    }
}

/** The reason and the remedy, as resources. */
internal val Action.words: kotlin.Pair<Int, Int>
    get() = when (this) {
        is Action.ClosePort -> risk.why to risk.todo
        is Action.Recognise ->
            R.string.security_unknown_why to R.string.security_unknown_todo
        Action.ScanAgain ->
            R.string.security_old_scan_why to R.string.security_old_scan_todo
    }

@Composable
private fun PlanCard(data: SecurityData, status: NetworkStatus, all: Boolean, onAll: () -> Unit) {
    val found = actionPlan(data.devices, status)
    Section(stringResource(R.string.security_plan_title)) {
        if (found.isEmpty()) {
            Muted(stringResource(R.string.security_plan_nothing))
            return@Section
        }
        Muted(stringResource(R.string.security_plan_order))
        val shown = if (all) found else found.take(FIRST_ACTIONS)
        shown.forEachIndexed { index, action ->
            val (why, todo) = action.words
            val subject = if (action.subject.isEmpty()) "" else " · ${action.subject}"
            StatusLine(action.severity.icon,
                "${index + 1}. ${stringResource(action.severity.word)}$subject",
                severityColor(action.severity))
            Text(stringResource(why))
            Text(stringResource(R.string.security_what_to_do, stringResource(todo)),
                fontWeight = FontWeight.Medium)
        }
        if (found.size > shown.size) {
            TextButton(onClick = onAll) {
                Text(stringResource(R.string.security_show_all, found.size))
            }
        }
    }
}

@Composable
private fun WeekCard(data: SecurityData) {
    val (devices, ports) = recentChanges(data.devices, Instant.now())
    Section(stringResource(R.string.security_week_title)) {
        LabelValue(stringResource(R.string.security_new_devices), "$devices")
        LabelValue(stringResource(R.string.security_new_ports), "$ports")
        Muted(stringResource(
            if (devices > 0 || ports > 0) R.string.security_week_changes
            else R.string.security_week_none))
    }
}

@Composable
private fun ReportCard(
    houseName: String,
    data: SecurityData,
    status: NetworkStatus,
    onNotice: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val done = withContext(Dispatchers.IO) {
                    writeReport(context, uri, houseName, data, status)
                }
                onNotice(if (done) R.string.security_report_done
                else R.string.security_report_failed)
            }
        }
    }
    Section(stringResource(R.string.security_report_title)) {
        Muted(stringResource(R.string.security_report_hint))
        OutlinedButton(onClick = { save.launch("Bastion security ${LocalDate.now()}.pdf") }) {
            Icon(Icons.Filled.PictureAsPdf, null)
            Text(" " + stringResource(R.string.security_report_save))
        }
    }
}
