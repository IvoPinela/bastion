package dev.bastion.app.ui.security

import dev.bastion.app.ui.SquishSwitch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.SmartDevice
import dev.bastion.app.domain.security.SmartStatus
import dev.bastion.feature.security.R

private const val SENSORS_SHOWN = 6 // more than this are folded away
private val OPENINGS = setOf("door", "window", "opening", "garage_door")
private val PRESENCE = setOf("motion", "occupancy", "presence")

@Composable
private fun stateText(device: SmartDevice): String = when {
    !device.available -> stringResource(R.string.security_smart_unavailable)
    device.kind == "sensor" -> "${device.state} ${device.unit.orEmpty()}".trim()
    device.kind == "binary_sensor" && device.deviceClass in OPENINGS -> stringResource(
        if (device.on) R.string.security_smart_opened else R.string.security_smart_closed)
    device.kind == "binary_sensor" && device.deviceClass in PRESENCE -> stringResource(
        if (device.on) R.string.security_smart_detected else R.string.security_smart_clear)
    else -> stringResource(if (device.on) R.string.security_smart_on else R.string.security_smart_off)
}

@Composable
internal fun SmartTab(
    state: SmartState,
    houseId: String,
    onLoad: () -> Unit,
    onSwitch: (SmartDevice, Boolean) -> Unit,
) {
    // The entity waiting for the person to confirm.
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val ready = state as? SmartState.Ready
    TabList {
        when (state) {
            SmartState.Loading -> item { CircularProgressIndicator() }
            is SmartState.Error -> item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.message ?: stringResource(R.string.security_failure))
                    Again(R.string.security_retry, onLoad)
                }
            }
            is SmartState.Ready -> {
                val home = state.home
                if (state.refreshing || state.switching != null) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
                when (home.status) {
                    SmartStatus.NOT_CONFIGURED -> item { Setup(houseId) }
                    SmartStatus.TOKEN_REFUSED -> item {
                        Text(stringResource(R.string.security_smart_refused))
                    }
                    SmartStatus.UNREACHABLE -> item {
                        Text(stringResource(R.string.security_smart_unreachable))
                    }
                    SmartStatus.OK -> {
                        if (home.devices.isEmpty()) {
                            item { Text(stringResource(R.string.security_smart_empty)) }
                        }
                        if (!home.areasKnown) {
                            item { Muted(stringResource(R.string.security_smart_areas_unknown)) }
                        }
                        home.byArea().forEach { (area, devices) ->
                            item(key = "area-$area") {
                                Area(area ?: stringResource(
                                    if (home.areasKnown) R.string.security_smart_no_area
                                    else R.string.security_smart_all), devices, state.switching) {
                                    asked = it.entityId
                                }
                            }
                        }
                    }
                }
                item { Again(R.string.security_smart_refresh, onLoad) }
            }
        }
    }

    ready?.home?.devices?.firstOrNull { it.entityId == asked }?.let { device ->
        val on = !device.on
        AlertDialog(
            onDismissRequest = { asked = null },
            title = {
                Text(stringResource(
                    if (on) R.string.security_smart_turn_on else R.string.security_smart_turn_off,
                    device.name))
            },
            text = { Text(stringResource(R.string.security_smart_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    asked = null
                    onSwitch(device, on)
                }) {
                    Text(stringResource(if (on) R.string.security_smart_confirm_on
                    else R.string.security_smart_confirm_off))
                }
            },
            dismissButton = {
                TextButton(onClick = { asked = null }) {
                    Text(stringResource(R.string.security_cancel))
                }
            },
        )
    }
}

@Composable
private fun Again(label: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Icon(Icons.Filled.Refresh, null)
        Text(" " + stringResource(label))
    }
}

@Composable
private fun Setup(houseId: String) {
    Section(stringResource(R.string.security_smart_connect)) {
        Muted(stringResource(R.string.security_smart_not_connected))
        Text(stringResource(R.string.security_smart_step_1))
        Text(stringResource(R.string.security_smart_step_2))
        Text("HA_URL=http://homeassistant.local:8123\nHA_TOKEN=\nHA_HOUSE_ID=$houseId",
            style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.security_smart_step_3))
        Muted(stringResource(R.string.security_smart_token))
    }
}

@Composable
private fun Area(
    name: String, devices: List<SmartDevice>, switching: String?, onAsk: (SmartDevice) -> Unit,
) {
    val (switches, sensors) = devices.partition { it.controllable }
    var unfolded by remember { mutableStateOf(false) }
    Section(name) {
        switches.forEach { DeviceRow(it, switching == null, onAsk) }
        if (sensors.size > SENSORS_SHOWN) {
            TextButton(onClick = { unfolded = !unfolded }) {
                Text(stringResource(R.string.security_smart_sensors, sensors.size))
            }
        }
        if (sensors.size <= SENSORS_SHOWN || unfolded) {
            sensors.forEach { DeviceRow(it, false, onAsk) }
        }
    }
}

@Composable
private fun DeviceRow(device: SmartDevice, enabled: Boolean, onAsk: (SmartDevice) -> Unit) {
    val icon = when (device.kind) {
        "light" -> Icons.Filled.Lightbulb
        "switch" -> Icons.Filled.PowerSettingsNew
        "fan" -> Icons.Filled.Air
        "input_boolean" -> Icons.Filled.ToggleOn
        "sensor", "binary_sensor" -> Icons.Filled.Sensors
        else -> Icons.Filled.DevicesOther
    }
    val lit = device.controllable && device.available && device.on
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (lit) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(device.name)
            Muted(stateText(device))
        }
        if (device.controllable) {
            SquishSwitch(
                checked = device.on,
                onChange = { onAsk(device) },
                enabled = enabled && device.available,
                modifier = Modifier.semantics { contentDescription = device.name },
            )
        }
    }
}
