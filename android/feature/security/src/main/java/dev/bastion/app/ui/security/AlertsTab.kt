package dev.bastion.app.ui.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Alert
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.alertPorts
import dev.bastion.app.domain.security.alertRisks
import dev.bastion.app.domain.security.closedSince
import dev.bastion.feature.security.R

/** A heading and (what it means, what to do) pairs in the person's language. */
@Composable
private fun explain(alert: Alert, device: Device?): kotlin.Pair<String, List<kotlin.Pair<String, String>>> {
    if (alert.kind == "new_device") {
        var meaning = stringResource(R.string.security_new_device_meaning)
        if ("randomised" in alert.message) {
            meaning += " " + stringResource(R.string.security_randomised)
        }
        return stringResource(R.string.security_new_device) to
            listOf(meaning to stringResource(R.string.security_new_device_todo))
    }
    val listed = alertPorts(alert).joinToString { "${it.first}/${it.second}" }
    if (alert.kind == "new_port") {
        return stringResource(R.string.security_new_port) to listOf(
            stringResource(R.string.security_new_port_meaning, listed) to
                stringResource(R.string.security_new_port_todo))
    }
    var found = alertRisks(alert, device).map {
        stringResource(it.why) to stringResource(it.todo)
    }
    // A rule this app does not know yet: show what the server said.
    if (found.isEmpty()) {
        found = listOf(alert.message to stringResource(R.string.security_check_settings))
    }
    return stringResource(R.string.security_risky_port, listed) to found
}

@Composable
internal fun AlertsTab(
    data: SecurityData,
    busy: Boolean,
    onAlert: (Alert, Boolean) -> Unit,
    onSave: (Device, DeviceChanges) -> Unit,
) {
    val devices = data.devices.associateBy { it.id }
    val rooms = data.rooms.associate { it.id to it.name }
    TabList {
        item { Heading(stringResource(R.string.security_alerts_count, data.alerts.size)) }
        item {
            Muted(stringResource(
                if (data.alerts.isEmpty()) R.string.security_alerts_none
                else R.string.security_alerts_hint))
        }
        items(data.alerts.sortedBy { it.severity.ordinal }, key = { it.id }) { alert ->
            val device = devices[alert.deviceId]
            val (name, explanations) = explain(alert, device)
            Section {
                StatusLine(alert.severity.icon,
                    "${stringResource(alert.severity.word)} · $name",
                    severityColor(alert.severity))
                if (device != null) {
                    Muted(listOfNotNull(device.label, device.ip, rooms[device.roomId])
                        .joinToString(" · "))
                }
                explanations.forEach { (meaning, todo) ->
                    Text(meaning)
                    Text(stringResource(R.string.security_what_to_do, todo),
                        fontWeight = FontWeight.Medium)
                }
                if (device != null && closedSince(alert, device)) {
                    StatusLine(Icons.Filled.CheckCircle,
                        stringResource(R.string.security_closed_since))
                }
                Muted(stringResource(R.string.security_raised, momentText(alert.createdAt)))
                OutlinedButton(onClick = { onAlert(alert, true) }, enabled = !busy) {
                    Icon(Icons.Filled.Done, null)
                    Text(" " + stringResource(R.string.security_dealt))
                }
                if (device != null && !device.known) {
                    OutlinedButton(
                        onClick = { onSave(device, DeviceChanges(known = true)) }, enabled = !busy,
                    ) { Text(stringResource(R.string.security_mark_known)) }
                }
            }
        }
        if (data.recentlyClosed.isNotEmpty()) {
            item {
                Section(stringResource(R.string.security_alerts_closed)) {
                    data.recentlyClosed.forEach { alert ->
                        val device = devices[alert.deviceId]
                        val (name, _) = explain(alert, device)
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(name)
                                if (device != null) Muted(device.label)
                            }
                            IconButton(onClick = { onAlert(alert, false) }, enabled = !busy) {
                                Icon(Icons.AutoMirrored.Filled.Undo,
                                    stringResource(R.string.security_reopen, name))
                            }
                        }
                    }
                }
            }
        }
    }
}
