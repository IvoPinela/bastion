package dev.bastion.app.ui.security

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.domain.security.DeviceLevel
import dev.bastion.app.domain.security.MAX_LABEL
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.SecurityRoom
import dev.bastion.app.domain.security.byUrgency
import dev.bastion.app.domain.security.deviceLevel
import dev.bastion.app.domain.security.findRouter
import dev.bastion.app.domain.security.openPorts
import dev.bastion.app.domain.security.risk
import dev.bastion.feature.security.R
import kotlin.math.cos
import kotlin.math.sin

private const val MAX_HARMLESS_PORTS = 12
private const val NODE = 48f
private const val ROUTER_NODE = 56f

@Composable
internal fun DevicesTab(data: SecurityData, busy: Boolean, onSave: (Device, DeviceChanges) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val rooms = data.rooms.associate { it.id to it.name }
    val card: @Composable (Device) -> Unit = { device ->
        DeviceCard(device, rooms, busy, onSave = onSave, onEdit = { editing = device.id })
    }

    TabList {
        if (data.devices.isNotEmpty()) {
            item(key = "map") {
                NetworkMap(data.devices, selected) { selected = it }
            }
            data.devices.firstOrNull { it.id == selected }?.let { device ->
                item(key = "selected") { card(device) }
            }
        }
        item(key = "count") {
            Heading(stringResource(R.string.security_devices_count, data.devices.size))
        }
        if (data.devices.isEmpty()) {
            item(key = "empty") { Muted(stringResource(R.string.security_devices_empty)) }
        }
        items(byUrgency(data.devices), key = { it.id }) { card(it) }
    }

    data.devices.firstOrNull { it.id == editing }?.let { device ->
        EditDevice(device, data.rooms, onClose = { editing = null }) {
            editing = null
            onSave(device, it)
        }
    }
}

@Composable
private fun DeviceCard(
    device: Device,
    rooms: Map<String, String>,
    busy: Boolean,
    onSave: (Device, DeviceChanges) -> Unit,
    onEdit: () -> Unit,
) {
    Section(device.label) {
        StatusLine(
            if (device.known) Icons.Filled.VerifiedUser else Icons.AutoMirrored.Filled.HelpOutline,
            stringResource(
                if (device.known) R.string.security_known_device else R.string.security_node_new),
        )
        LabelValue(stringResource(R.string.security_room), rooms[device.roomId] ?: "-")
        LabelValue(stringResource(R.string.security_ip), device.ip ?: "-")
        LabelValue(stringResource(R.string.security_mac), device.mac)
        val reported = listOfNotNull(device.hostname, device.vendor).joinToString(" · ")
        if (reported.isNotEmpty()) Muted(stringResource(R.string.security_reported, reported))
        Muted(stringResource(R.string.security_last_seen, momentText(device.lastSeenAt)))
        HorizontalDivider()
        Ports(device)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!device.known) {
                OutlinedButton(
                    onClick = { onSave(device, DeviceChanges(known = true)) }, enabled = !busy,
                ) {
                    Icon(Icons.Filled.Done, null)
                    Text(" " + stringResource(R.string.security_mark_known))
                }
            }
            OutlinedButton(onClick = onEdit, enabled = !busy) {
                Icon(Icons.Filled.Edit, null)
                Text(" " + stringResource(R.string.security_edit_device))
            }
        }
    }
}

@Composable
private fun Ports(device: Device) {
    val open = device.openPorts
    if (open.isEmpty()) {
        Muted(stringResource(R.string.security_no_ports))
        return
    }
    Muted(stringResource(R.string.security_open_ports))
    val (risky, harmless) = open.partition { it.risk != null }
    risky.forEach { port ->
        val risk = port.risk ?: return@forEach
        StatusLine(
            risk.severity.icon,
            "${portText(port)} · ${stringResource(risk.severity.word)}. ${stringResource(risk.why)}",
            severityColor(risk.severity),
        )
        Muted(stringResource(R.string.security_what_to_do, stringResource(risk.todo)))
    }
    if (harmless.isNotEmpty()) {
        var listed = harmless.take(MAX_HARMLESS_PORTS).joinToString { portText(it) }
        if (harmless.size > MAX_HARMLESS_PORTS) {
            listed += " " + stringResource(
                R.string.security_and_more, harmless.size - MAX_HARMLESS_PORTS)
        }
        Text(stringResource(R.string.security_no_risk, listed))
    }
}

/** The router in the middle and the others around it, most urgent first. */
@Composable
private fun NetworkMap(devices: List<Device>, selected: String?, onSelect: (String) -> Unit) {
    val router = findRouter(devices)
    val others = devices.filter { it.id != router?.id }.sortedBy { deviceLevel(it).ordinal }
    val worry = others.count {
        deviceLevel(it) == DeviceLevel.CRITICAL || deviceLevel(it) == DeviceLevel.WARNING
    }
    var hidden by remember { mutableIntStateOf(0) }
    Section(stringResource(R.string.security_map_title)) {
        Muted(stringResource(R.string.security_map_hint))
        Text(
            if (worry > 0) stringResource(R.string.security_map_worry, worry)
            else stringResource(R.string.security_map_fine),
            fontWeight = FontWeight.SemiBold,
        )
        Muted(stringResource(R.string.security_map_port))
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = maxWidth.value.coerceIn(240f, 440f)
            val radius = side / 2 - NODE / 2 - 4
            val capacity = (2 * Math.PI * radius / (NODE + 8)).toInt()
            val shown = others.take(capacity)
            hidden = others.size - shown.size
            val middle = side / 2
            val points = shown.indices.map {
                val angle = 2 * Math.PI * it / shown.size - Math.PI / 2
                (middle + radius * cos(angle)).toFloat() to (middle + radius * sin(angle)).toFloat()
            }
            val line = MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(side.dp)) {
                Canvas(Modifier.matchParentSize()) {
                    points.forEach { (x, y) ->
                        drawLine(line, Offset(middle.dp.toPx(), middle.dp.toPx()),
                            Offset(x.dp.toPx(), y.dp.toPx()), 2.dp.toPx())
                    }
                }
                if (router != null) {
                    MapNode(router, middle, middle, ROUTER_NODE, router.id == selected, true,
                        onSelect)
                } else {
                    val none = stringResource(R.string.security_map_no_router)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .offset((middle - ROUTER_NODE / 2).dp, (middle - ROUTER_NODE / 2).dp)
                            .size(ROUTER_NODE.dp)
                            .semantics { contentDescription = none },
                    ) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Router, null) }
                    }
                }
                shown.forEachIndexed { index, device ->
                    val (x, y) = points[index]
                    MapNode(device, x, y, NODE, device.id == selected, false, onSelect)
                }
            }
        }
        DeviceLevel.entries.forEach {
            StatusLine(levelIcon(it), stringResource(it.words))
        }
        Muted(stringResource(R.string.security_map_tap))
        if (hidden > 0) Muted(stringResource(R.string.security_map_more, hidden))
    }
}

private fun levelIcon(level: DeviceLevel) = when (level) {
    DeviceLevel.CRITICAL -> Icons.Filled.Dangerous
    DeviceLevel.WARNING -> Icons.Filled.Warning
    DeviceLevel.NEW -> Icons.AutoMirrored.Filled.HelpOutline
    DeviceLevel.OK -> Icons.Filled.Check
}

@Composable
private fun MapNode(
    device: Device, x: Float, y: Float, size: Float, chosen: Boolean, router: Boolean,
    onSelect: (String) -> Unit,
) {
    val level = deviceLevel(device)
    val scheme = MaterialTheme.colorScheme
    val (fill, on) = when (level) {
        DeviceLevel.CRITICAL -> scheme.error to scheme.onError
        DeviceLevel.WARNING -> scheme.tertiary to scheme.onTertiary
        DeviceLevel.NEW -> scheme.secondaryContainer to scheme.onSecondaryContainer
        DeviceLevel.OK -> scheme.primaryContainer to scheme.onPrimaryContainer
    }
    val description = "${device.label}: ${stringResource(level.words)}"
    // A router with a problem shows the problem's icon instead of its own.
    val problem = level == DeviceLevel.CRITICAL || level == DeviceLevel.WARNING
    Surface(
        onClick = { onSelect(device.id) },
        shape = CircleShape,
        color = fill,
        contentColor = on,
        border = BorderStroke(3.dp, if (chosen) scheme.onSurface else Color.Transparent),
        modifier = Modifier
            .offset((x - size / 2).dp, (y - size / 2).dp)
            .size(size.dp)
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (router && !problem) Icons.Filled.Router else levelIcon(level), null)
        }
    }
}

@Composable
private fun EditDevice(
    device: Device,
    rooms: List<SecurityRoom>,
    onClose: () -> Unit,
    onSave: (DeviceChanges) -> Unit,
) {
    var name by rememberSaveable(device.id) { mutableStateOf(device.name.orEmpty()) }
    var room by rememberSaveable(device.id) { mutableStateOf(device.roomId) }
    var known by rememberSaveable(device.id) { mutableStateOf(device.known) }
    var picking by remember { mutableStateOf(false) }
    val none = stringResource(R.string.security_no_room)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.security_edit_device)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_LABEL) },
                    label = { Text(stringResource(R.string.security_name)) },
                    singleLine = true,
                )
                Box {
                    OutlinedButton(onClick = { picking = true }) {
                        Text(stringResource(R.string.security_room) + ": " +
                            (rooms.firstOrNull { it.id == room }?.name ?: none))
                    }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        DropdownMenuItem(text = { Text(none) }, onClick = {
                            room = null
                            picking = false
                        })
                        rooms.forEach {
                            DropdownMenuItem(text = { Text(it.name) }, onClick = {
                                room = it.id
                                picking = false
                            })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = known, onCheckedChange = { known = it })
                    Text(stringResource(R.string.security_recognise))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val typed = name.trim().ifEmpty { null }
                onSave(DeviceChanges(
                    setName = typed != device.name,
                    name = typed,
                    setRoom = room != device.roomId,
                    roomId = room,
                    known = known.takeIf { it != device.known },
                ))
            }) { Text(stringResource(R.string.security_save)) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.security_cancel)) }
        },
    )
}
