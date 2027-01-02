package dev.bastion.app.ui.security

import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceLevel
import dev.bastion.app.domain.security.deviceLevel
import dev.bastion.app.domain.security.findRouter
import dev.bastion.app.domain.security.openPorts
import dev.bastion.feature.security.R

private const val MAX_DRAWN = 60

private val FILTERS = listOf(
    "all" to R.string.security_diagram_all, "risk" to R.string.security_diagram_risk,
    "new" to R.string.security_diagram_new,
)

private val byAddress = compareBy<Device> { device ->
    val parts = device.ip.orEmpty().split(".").mapNotNull { it.toIntOrNull() }
    if (parts.size == 4) parts.fold(0L) { sum, part -> sum * 256 + part } else Long.MAX_VALUE
}.thenBy { it.mac }

private val Device.atRisk: Boolean
    get() = deviceLevel(this).let { it == DeviceLevel.CRITICAL || it == DeviceLevel.WARNING }

/**
 * Internet, router, then every device with its addresses. A logical picture: the scan
 * cannot see cables or which access point a device uses.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NetworkDiagram(devices: List<Device>, detail: @Composable (Device) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var open by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val router = findRouter(devices)
    val words = query.trim()
    val shown = devices.filter { it.id != router?.id }
        .filter { filter != "risk" || it.atRisk }
        .filter { filter != "new" || !it.known }
        .filter { device ->
            listOfNotNull(device.label, device.ip, device.mac)
                .any { it.contains(words, ignoreCase = true) }
        }
        .sortedWith(byAddress)
    val line = MaterialTheme.colorScheme.outlineVariant

    @Composable
    fun node(device: Device) {
        val level = deviceLevel(device)
        val scheme = MaterialTheme.colorScheme
        val (fill, on) = when (level) {
            DeviceLevel.CRITICAL -> scheme.error to scheme.onError
            DeviceLevel.WARNING -> scheme.tertiary to scheme.onTertiary
            DeviceLevel.NEW -> scheme.secondaryContainer to scheme.onSecondaryContainer
            DeviceLevel.OK -> scheme.primaryContainer to scheme.onPrimaryContainer
        }
        val chosen = open == device.id
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedCard(
                onClick = { open = if (chosen) "" else device.id },
                border = BorderStroke(if (chosen) 2.dp else 1.dp,
                    if (chosen) scheme.primary else line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).background(fill, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(if (device.id == router?.id) Icons.Filled.Router
                            else levelIcon(level), null, Modifier.size(20.dp), on)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(device.label, fontWeight = FontWeight.SemiBold)
                        Text("IP ${device.ip ?: "-"}", style = MaterialTheme.typography.bodySmall)
                        Text("MAC ${device.mac}", style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.security_diagram_ports,
                            stringResource(level.words), device.openPorts.size),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(if (chosen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                }
            }
            if (chosen) detail(device)
        }
    }

    Section(stringResource(R.string.security_diagram_title)) {
        Muted(stringResource(R.string.security_map_hint))
        Text(stringResource(R.string.security_diagram_summary, devices.size,
            devices.count { it.atRisk }, devices.count { !it.known },
            devices.sumOf { it.openPorts.size }), fontWeight = FontWeight.SemiBold)
        // A magnifier that opens into the search field.
        AnimatedContent(searching || query.isNotEmpty(), label = "search",
            transitionSpec = {
                (expandHorizontally() + fadeIn()) togetherWith fadeOut()
            }) { wide ->
            if (wide) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.security_diagram_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        IconButton(onClick = { query = ""; searching = false }) {
                            Icon(Icons.Filled.Close,
                                stringResource(R.string.security_diagram_close))
                        }
                    })
            } else {
                FilledTonalIconButton(onClick = { searching = true }) {
                    Icon(Icons.Filled.Search,
                        stringResource(R.string.security_diagram_search))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FILTERS.forEach { (key, name) ->
                FilterChip(filter == key, { filter = key }, { Text(stringResource(name)) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Public, null, Modifier.padding(horizontal = 14.dp))
            Text(stringResource(R.string.security_diagram_internet), fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.padding(start = 26.dp).width(2.dp).height(12.dp).background(line))
        if (router != null) node(router)
        else Text(stringResource(R.string.security_map_no_router))
        // One trunk down the side and a branch to each device.
        Column(Modifier.fillMaxWidth().padding(start = 26.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.isEmpty()) Muted(stringResource(R.string.security_diagram_none))
            shown.take(MAX_DRAWN).forEach { device ->
                Box(Modifier.fillMaxWidth().drawBehind {
                    val x = 1.dp.toPx()
                    val y = 34.dp.toPx()
                    drawLine(line, Offset(x, -8.dp.toPx()), Offset(x, y), 2.dp.toPx())
                    if (device.id != shown.last().id) {
                        drawLine(line, Offset(x, y), Offset(x, size.height), 2.dp.toPx())
                    }
                    drawLine(line, Offset(x, y), Offset(20.dp.toPx(), y), 2.dp.toPx())
                }.padding(start = 20.dp)) { node(device) }
            }
        }
        if (shown.size > MAX_DRAWN) {
            Muted(stringResource(R.string.security_map_more, shown.size - MAX_DRAWN))
        }
        Muted(stringResource(R.string.security_map_tap))
    }
}
