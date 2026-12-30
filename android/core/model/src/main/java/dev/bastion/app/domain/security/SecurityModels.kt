package dev.bastion.app.domain.security

import java.time.Instant

/*
 * Host names, vendors, service names and Home Assistant names come from the network:
 * untrusted text, only ever shown as plain text.
 */

/** Length of scanner and device names accepted by the API. */
const val MAX_LABEL = 100

/** Declared from the most urgent to the least: the order is the rank. */
enum class Severity(val wire: String) {
    CRITICAL("critical"), WARNING("warning"), INFO("info")
}

data class Scanner(
    val id: String,
    val name: String,
    val revokedAt: Instant? = null,
    val lastSeenAt: Instant? = null,
)

/** A scanner just created. The token can be seen only now and is never stored. */
data class NewScanner(val scanner: Scanner, val token: String, val apiAddress: String)

data class Port(
    val port: Int,
    val protocol: String,
    val service: String?,
    val open: Boolean,
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
)

data class Device(
    val id: String,
    val mac: String,
    val ip: String?,
    val hostname: String?,
    val vendor: String?,
    val name: String?,
    val roomId: String?,
    val known: Boolean,
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
    val ports: List<Port> = emptyList(),
) {
    val label: String get() = name ?: hostname ?: vendor ?: ip ?: mac
}

/** Only what is set is sent: a null [name] or [roomId] with its flag clears the value. */
data class DeviceChanges(
    val setName: Boolean = false,
    val name: String? = null,
    val setRoom: Boolean = false,
    val roomId: String? = null,
    val known: Boolean? = null,
) {
    val isEmpty: Boolean get() = !setName && !setRoom && known == null

    /** The changes that bring [before] back. */
    fun undoneOn(before: Device) = DeviceChanges(
        setName, before.name, setRoom, before.roomId, known?.let { before.known },
    )
}

data class Alert(
    val id: String,
    val deviceId: String,
    val kind: String,
    val severity: Severity,
    val message: String,
    val createdAt: Instant,
    val acknowledgedAt: Instant? = null,
)

data class SecurityRoom(val id: String, val name: String)

/** Everything the scanner and the owner know about one house. */
data class SecurityData(
    val scanners: List<Scanner> = emptyList(),
    val devices: List<Device> = emptyList(),
    /** Not acknowledged. */
    val alerts: List<Alert> = emptyList(),
    val recentlyClosed: List<Alert> = emptyList(),
    val rooms: List<SecurityRoom> = emptyList(),
)

/** What the owner can say was done; the scanner cannot check any of these. */
enum class Hardening {
    WPA, WIFI_PASSWORD, ADMIN_PASSWORD, WPS, UPNP, REMOTE, GUEST, UPDATES, IOT_PASSWORDS
}

data class SmartDevice(
    val entityId: String,
    val name: String,
    val kind: String,
    val state: String,
    val unit: String? = null,
    val deviceClass: String? = null,
    val area: String? = null,
    val available: Boolean = true,
    val controllable: Boolean = false,
) {
    val on: Boolean get() = state == "on"
}

enum class SmartStatus { OK, NOT_CONFIGURED, UNREACHABLE, TOKEN_REFUSED }

data class SmartHome(
    val status: SmartStatus,
    val devices: List<SmartDevice> = emptyList(),
    val areasKnown: Boolean = true,
) {
    /** By area name, the devices without an area last. */
    fun byArea(): List<Pair<String?, List<SmartDevice>>> = devices.groupBy { it.area }.toList()
        .sortedWith(compareBy<Pair<String?, List<SmartDevice>>>({ it.first == null }, { it.first }))
}
