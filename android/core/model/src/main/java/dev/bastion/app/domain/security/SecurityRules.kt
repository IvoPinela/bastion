package dev.bastion.app.domain.security

import java.time.Duration
import java.time.Instant

/*
 * The same rules as client/screens/security_rules.py and client/logic/security_plan.py,
 * which follow the backend's port rules (app/security_rules/rules.py): change them together.
 */

private val WEEK: Duration = Duration.ofDays(7)

private fun tcp(vararg numbers: Int) = numbers.map { it to "tcp" }.toSet()

/** A kind of open port that is risky. The words for each one belong to the screen. */
enum class Risk(
    val severity: Severity,
    val ports: Set<Pair<Int, String>>,
    val services: Set<String>,
    val ignoreServiceOn: Set<Int> = emptySet(),
) {
    TELNET(Severity.CRITICAL, tcp(23, 2323), setOf("telnet")),
    ADB(Severity.CRITICAL, tcp(5555), setOf("adb")),
    DOCKER(Severity.CRITICAL, tcp(2375), setOf("docker")),
    FTP(Severity.WARNING, tcp(21), setOf("ftp")),
    TFTP(Severity.WARNING, setOf(69 to "udp"), setOf("tftp")),
    FILE_SHARING(Severity.WARNING, tcp(139, 445), setOf("microsoft-ds", "netbios-ssn")),
    REMOTE_DESKTOP(Severity.WARNING, tcp(3389), setOf("ms-wbt-server")),
    VNC(Severity.WARNING, tcp(5900, 5901, 5902), setOf("vnc")),
    MQTT(Severity.WARNING, tcp(1883), setOf("mqtt"), setOf(8883)),
    SNMP(Severity.WARNING, setOf(161 to "udp"), setOf("snmp")),
}

/** The same matching as the backend: port number first, then service name. */
fun findRisk(number: Int, protocol: String, service: String?): Risk? {
    Risk.entries.firstOrNull { (number to protocol) in it.ports }?.let { return it }
    val name = service.orEmpty().lowercase()
    return Risk.entries.firstOrNull { risk ->
        name in risk.services && number !in risk.ignoreServiceOn &&
            risk.ports.any { it.second == protocol }
    }
}

val Port.risk: Risk? get() = findRisk(port, protocol, service)

val Device.openPorts: List<Port> get() = ports.filter { it.open }

val Device.worstRisk: Severity?
    get() = openPorts.mapNotNull { it.risk?.severity }.minOrNull()

private val PORT_IN_TEXT = Regex("""\b(\d{1,5})/(tcp|udp)\b""")

/** The ports named in the backend's message, which holds only fixed text and numbers. */
fun alertPorts(alert: Alert): List<Pair<Int, String>> =
    PORT_IN_TEXT.findAll(alert.message)
        .map { it.groupValues[1].toInt() to it.groupValues[2] }
        .toList()

/** The rules behind a risky port alert. Empty when this app does not know the rule. */
fun alertRisks(alert: Alert, device: Device?): List<Risk> {
    val services = device?.ports.orEmpty().associate { (it.port to it.protocol) to it.service }
    return alertPorts(alert).mapNotNull { findRisk(it.first, it.second, services[it]) }.distinct()
}

/** True when none of the alert's ports was open in the latest scan of the device. */
fun closedSince(alert: Alert, device: Device): Boolean =
    alert.kind != "new_device" &&
        alertPorts(alert).none { named ->
            device.openPorts.any { it.port == named.first && it.protocol == named.second }
        }

enum class NetworkLevel { NOT_MONITORED, CRITICAL, WARNING, STALE, NO_DEVICES, REVIEW, OK }

data class NetworkStatus(
    val level: NetworkLevel,
    val lastScan: Instant?,
    val stale: Boolean,
    val hasActiveScanner: Boolean,
    /** Open alerts by severity. */
    val counts: Map<Severity, Int>,
    val unknown: Int,
    val riskyOpen: Int,
    val worst: Severity?,
)

/** What can honestly be said. */
fun assess(data: SecurityData, now: Instant): NetworkStatus {
    val devices = data.devices
    val lastScan = (data.scanners.mapNotNull { it.lastSeenAt } + devices.map { it.lastSeenAt })
        .maxOrNull()
    val active = data.scanners.any { it.revokedAt == null }
    val stale = lastScan != null && (!active || Duration.between(lastScan, now) > WEEK)
    val counts = Severity.entries.associateWith { level -> data.alerts.count { it.severity == level } }
    val risks = devices.flatMap { device -> device.openPorts.mapNotNull { it.risk } }
    val worst = risks.minOfOrNull { it.severity }
    val unknown = devices.count { !it.known }
    fun any(level: Severity) = (counts[level] ?: 0) > 0 || worst == level
    val level = when {
        lastScan == null -> NetworkLevel.NOT_MONITORED
        any(Severity.CRITICAL) -> NetworkLevel.CRITICAL
        any(Severity.WARNING) -> NetworkLevel.WARNING
        stale -> NetworkLevel.STALE
        devices.isEmpty() -> NetworkLevel.NO_DEVICES
        unknown > 0 || (counts[Severity.INFO] ?: 0) > 0 -> NetworkLevel.REVIEW
        else -> NetworkLevel.OK
    }
    return NetworkStatus(level, lastScan, stale, active, counts, unknown, risks.size, worst)
}

enum class Check { RECENT_SCAN, NO_CRITICAL_PORT, NO_RISKY_PORT, ALL_KNOWN, NO_ALERTS }

/** The gauge. A null result means the data cannot tell, which does not pass. */
fun postureChecks(status: NetworkStatus, devices: List<Device>): List<Pair<Check, Boolean?>> {
    fun open(severity: Severity) =
        devices.any { device -> device.openPorts.any { it.risk?.severity == severity } }

    fun seen(result: () -> Boolean): Boolean? = if (devices.isEmpty()) null else result()

    return listOf(
        Check.RECENT_SCAN to (status.lastScan != null && !status.stale),
        Check.NO_CRITICAL_PORT to seen { !open(Severity.CRITICAL) },
        Check.NO_RISKY_PORT to seen { !open(Severity.WARNING) },
        Check.ALL_KNOWN to seen { status.unknown == 0 },
        Check.NO_ALERTS to seen { status.counts.values.all { it == 0 } },
    )
}

/** A port with the number of devices that have it open. */
data class Service(val label: String, val devices: Int, val risk: Risk?)

/** Risky first, then the most common. */
fun exposedServices(devices: List<Device>): List<Service> =
    devices.flatMap { device -> device.openPorts.map { device.id to it } }
        .groupBy { (_, port) -> port.port to port.protocol }
        .map { (key, found) ->
            val service = found.firstNotNullOfOrNull { it.second.service }
            val label = "${key.first}/${key.second}" + (service?.let { " ($it)" } ?: "")
            val risk = found.firstNotNullOfOrNull { it.second.risk }
            key to Service(label, found.map { it.first }.distinct().size, risk)
        }
        .sortedWith(
            compareBy<Pair<Pair<Int, String>, Service>>(
                { it.second.risk?.severity?.ordinal ?: Severity.entries.size },
                { -it.second.devices },
                { it.first.first },
                { it.first.second },
            ),
        )
        .map { it.second }

/** Declared from the most urgent to the least. */
enum class DeviceLevel { CRITICAL, WARNING, NEW, OK }

/** The worst open risky port, else whether the owner knows the device. */
fun deviceLevel(device: Device): DeviceLevel = when (device.worstRisk) {
    Severity.CRITICAL -> DeviceLevel.CRITICAL
    Severity.WARNING -> DeviceLevel.WARNING
    else -> if (device.known) DeviceLevel.OK else DeviceLevel.NEW
}

/** A guess: the API does not say which device is the router. */
fun findRouter(devices: List<Device>): Device? = listOf(".1", ".254").firstNotNullOfOrNull { end ->
    devices.firstOrNull { it.ip.orEmpty().endsWith(end) }
}

/** Risky first, then the ones not yet known; otherwise the order received. */
fun byUrgency(devices: List<Device>): List<Device> = devices.sortedWith(
    compareBy<Device>({ it.worstRisk?.ordinal ?: Severity.entries.size }, { it.known }),
)

/** One thing to do, about [subject] (empty when it is about the scanner). */
sealed interface Action {
    val severity: Severity
    val subject: String

    data class ClosePort(override val subject: String, val risk: Risk) : Action {
        override val severity get() = risk.severity
    }

    data class Recognise(override val subject: String) : Action {
        override val severity get() = Severity.WARNING
    }

    data object ScanAgain : Action {
        override val severity get() = Severity.WARNING
        override val subject get() = ""
    }
}

/** Most urgent first. */
fun actionPlan(devices: List<Device>, status: NetworkStatus): List<Action> {
    val found = mutableListOf<Action>()
    for (device in devices) {
        // 139 and 445 are one thing to do.
        device.openPorts.mapNotNull { it.risk }.distinct()
            .forEach { found += Action.ClosePort(device.label, it) }
        if (!device.known) found += Action.Recognise(device.label)
    }
    if (status.lastScan != null && status.stale) found += Action.ScanAgain
    return found.sortedBy { it.severity.ordinal }
}

/**
 * (new devices, ports newly open) first seen in the last week. Ports of a new device are not
 * counted: the device already is.
 */
fun recentChanges(devices: List<Device>, now: Instant): Pair<Int, Int> {
    val since = now.minus(WEEK)
    val new = devices.count { it.firstSeenAt >= since }
    val ports = devices.filter { it.firstSeenAt < since }
        .sumOf { device -> device.ports.count { it.open && it.firstSeenAt >= since } }
    return new to ports
}
