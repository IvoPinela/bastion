package dev.bastion.app.ui.security

import dev.bastion.app.ui.FloatCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.security.Check
import dev.bastion.app.domain.security.DeviceLevel
import dev.bastion.app.domain.security.Hardening
import dev.bastion.app.domain.security.Port
import dev.bastion.app.domain.security.Risk
import dev.bastion.app.domain.security.Severity
import dev.bastion.app.ui.dateText
import dev.bastion.feature.security.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

internal fun momentText(value: Instant): String {
    val local = value.atZone(ZoneId.systemDefault())
    return "${dateText(local.toLocalDate())}, ${local.format(TIME)}"
}

internal fun portText(port: Port): String =
    "${port.port}/${port.protocol}" + (port.service?.let { " ($it)" } ?: "")

internal val Severity.word: Int
    get() = when (this) {
        Severity.CRITICAL -> R.string.security_critical
        Severity.WARNING -> R.string.security_warning
        Severity.INFO -> R.string.security_info
    }

internal val Severity.icon: ImageVector
    get() = when (this) {
        Severity.CRITICAL -> Icons.Filled.Dangerous
        Severity.WARNING -> Icons.Filled.Warning
        Severity.INFO -> Icons.Filled.Info
    }

@Composable
internal fun severityColor(severity: Severity): Color = when (severity) {
    Severity.CRITICAL -> MaterialTheme.colorScheme.error
    Severity.WARNING -> MaterialTheme.colorScheme.tertiary
    Severity.INFO -> MaterialTheme.colorScheme.primary
}

internal val Risk.why: Int
    get() = when (this) {
        Risk.TELNET -> R.string.security_why_telnet
        Risk.ADB -> R.string.security_why_adb
        Risk.DOCKER -> R.string.security_why_docker
        Risk.FTP -> R.string.security_why_ftp
        Risk.TFTP -> R.string.security_why_tftp
        Risk.FILE_SHARING -> R.string.security_why_smb
        Risk.REMOTE_DESKTOP -> R.string.security_why_rdp
        Risk.VNC -> R.string.security_why_vnc
        Risk.MQTT -> R.string.security_why_mqtt
        Risk.SNMP -> R.string.security_why_snmp
    }

internal val Risk.todo: Int
    get() = when (this) {
        Risk.TELNET -> R.string.security_todo_telnet
        Risk.ADB -> R.string.security_todo_adb
        Risk.DOCKER -> R.string.security_todo_docker
        Risk.FTP -> R.string.security_todo_ftp
        Risk.TFTP -> R.string.security_todo_tftp
        Risk.FILE_SHARING -> R.string.security_todo_smb
        Risk.REMOTE_DESKTOP -> R.string.security_todo_rdp
        Risk.VNC -> R.string.security_todo_vnc
        Risk.MQTT -> R.string.security_todo_mqtt
        Risk.SNMP -> R.string.security_todo_snmp
    }

internal val Check.text: Int
    get() = when (this) {
        Check.RECENT_SCAN -> R.string.security_check_recent
        Check.NO_CRITICAL_PORT -> R.string.security_check_critical
        Check.NO_RISKY_PORT -> R.string.security_check_risky
        Check.ALL_KNOWN -> R.string.security_check_known
        Check.NO_ALERTS -> R.string.security_check_alerts
    }

internal val DeviceLevel.words: Int
    get() = when (this) {
        DeviceLevel.CRITICAL -> R.string.security_node_critical
        DeviceLevel.WARNING -> R.string.security_node_warning
        DeviceLevel.NEW -> R.string.security_node_new
        DeviceLevel.OK -> R.string.security_node_ok
    }

internal val Hardening.what: Int
    get() = when (this) {
        Hardening.WPA -> R.string.security_h_wpa
        Hardening.WIFI_PASSWORD -> R.string.security_h_wifi
        Hardening.ADMIN_PASSWORD -> R.string.security_h_admin
        Hardening.WPS -> R.string.security_h_wps
        Hardening.UPNP -> R.string.security_h_upnp
        Hardening.REMOTE -> R.string.security_h_remote
        Hardening.GUEST -> R.string.security_h_guest
        Hardening.UPDATES -> R.string.security_h_updates
        Hardening.IOT_PASSWORDS -> R.string.security_h_iot
    }

internal val Hardening.how: Int
    get() = when (this) {
        Hardening.WPA -> R.string.security_h_wpa_how
        Hardening.WIFI_PASSWORD -> R.string.security_h_wifi_how
        Hardening.ADMIN_PASSWORD -> R.string.security_h_admin_how
        Hardening.WPS -> R.string.security_h_wps_how
        Hardening.UPNP -> R.string.security_h_upnp_how
        Hardening.REMOTE -> R.string.security_h_remote_how
        Hardening.GUEST -> R.string.security_h_guest_how
        Hardening.UPDATES -> R.string.security_h_updates_how
        Hardening.IOT_PASSWORDS -> R.string.security_h_iot_how
    }

/** The scrolling body of a tab, kept readable on wide screens. */
@Composable
internal fun TabList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.widthIn(max = 720.dp).fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    FloatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Heading(title)
            content()
        }
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An icon with its words: colour is never the only signal. */
@Composable
internal fun StatusLine(icon: ImageVector, text: String, color: Color = Color.Unspecified) {
    val tint = if (color == Color.Unspecified) LocalContentColor.current else color
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint)
        Text(text, color = tint)
    }
}

@Composable
internal fun LabelValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}
