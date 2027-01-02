package dev.bastion.app.data.security

import dev.bastion.app.data.demoText
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.security.Alert
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.domain.security.Hardening
import dev.bastion.app.domain.security.NewScanner
import dev.bastion.app.domain.security.Port
import dev.bastion.app.domain.security.Scanner
import dev.bastion.app.domain.security.SecurityRoom
import dev.bastion.app.domain.security.Severity
import dev.bastion.app.domain.security.SmartDevice
import dev.bastion.app.domain.security.SmartHome
import dev.bastion.app.domain.security.SmartStatus
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val DEMO_HOUSE = "demo-house"

/** Invented data kept in memory. Only the demo house has any. */
class DemoSecurityRepository(now: Instant = Instant.now()) : SecurityRepository {
    override val isDemo = true

    private val ticks = Ticks()
    private val scanned = now.minus(Duration.ofHours(3))
    private val before = now.minus(Duration.ofDays(20))

    private val rooms = listOf(
        SecurityRoom("demo-kitchen", demoText("Kitchen")),
        SecurityRoom("demo-bathroom", demoText("Bathroom")),
        SecurityRoom("demo-living", demoText("Living room")),
        SecurityRoom("demo-bedroom", demoText("Bedroom")),
    )

    private fun found(
        last: Int, name: String?, hostname: String, vendor: String?, known: Boolean,
        ports: List<Pair<Int, String>> = emptyList(), room: String? = null,
    ) = Device(
        id = "demo-device-$last",
        mac = "3c:52:82:00:00:%02x".format(last),
        ip = "192.168.1.$last",
        hostname = hostname,
        vendor = vendor,
        name = name,
        roomId = room,
        known = known,
        firstSeenAt = before,
        lastSeenAt = scanned,
        ports = ports.map { Port(it.first, "tcp", it.second, true, before, scanned) },
    )

    private val devices = mutableListOf(
        found(1, demoText("Router"), "gateway", "Example Networks", true,
            listOf(53 to "domain", 80 to "http", 443 to "https")),
        found(23, demoText("Hall camera"), "ipcam", "Example Cameras", true,
            listOf(23 to "telnet", 554 to "rtsp"), "demo-living"),
        found(57, null, "android-7f3a", null, false),
    )

    private val scanners = mutableListOf(Scanner("demo-scanner", demoText("Office PC"), lastSeenAt = scanned))

    private val alerts = mutableListOf(
        Alert("demo-alert-1", "demo-device-23", "risky_port", Severity.CRITICAL,
            "Risky open port on 192.168.1.23 (3c:52:82:00:00:17): 23/tcp.", scanned),
        Alert("demo-alert-2", "demo-device-57", "new_device", Severity.WARNING,
            "A new device joined your network: 192.168.1.57 (3c:52:82:00:00:39).", scanned),
    )

    private val smart = listOf(
        smartDevice("light.kitchen_ceiling", demoText("Ceiling light"), demoText("Kitchen"), "on"),
        smartDevice("switch.coffee_machine", demoText("Coffee machine"), demoText("Kitchen"), "off"),
        smartDevice("sensor.kitchen_temperature", demoText("Temperature"), demoText("Kitchen"), "21.4", "°C"),
        smartDevice("light.living_room_lamp", demoText("Floor lamp"), demoText("Living room"), "off"),
        smartDevice("fan.living_room", demoText("Ceiling fan"), demoText("Living room"), "off"),
        smartDevice("binary_sensor.front_window", demoText("Front window"), demoText("Living room"), "off",
            deviceClass = "window"),
        smartDevice("fan.bathroom_extractor", demoText("Extractor fan"), demoText("Bathroom"), "off"),
        smartDevice("sensor.bathroom_humidity", demoText("Humidity"), demoText("Bathroom"), "58", "%"),
        smartDevice("light.bedroom", demoText("Bedside light"), demoText("Bedroom"), "unavailable"),
        smartDevice("input_boolean.holiday_mode", demoText("Holiday mode"), null, "off"),
    ).toMutableList()

    private fun smartDevice(
        entityId: String, name: String, area: String?, state: String, unit: String? = null,
        deviceClass: String? = null,
    ): SmartDevice {
        val kind = entityId.substringBefore('.')
        return SmartDevice(
            entityId, name, kind, state, unit, deviceClass, area,
            available = state != "unavailable",
            controllable = kind in setOf("light", "switch", "fan", "input_boolean"),
        )
    }

    // A screen never asks for something that is not there, so these are not translated.
    private fun <T> MutableList<T>.change(match: (T) -> Boolean, change: (T) -> T) {
        val index = indexOfFirst(match)
        if (index < 0) throw RepositoryException("Not found")
        this[index] = change(this[index])
    }

    private fun <T> ofHouse(houseId: String, items: List<T>): List<T> =
        if (houseId == DEMO_HOUSE) items.toList() else emptyList()

    override suspend fun scanners(houseId: String): List<Scanner> =
        ofHouse(houseId, scanners).sortedBy { it.name }

    override suspend fun createScanner(houseId: String, name: String): NewScanner {
        val scanner = Scanner(UUID.randomUUID().toString(), name)
        if (houseId == DEMO_HOUSE) scanners.add(scanner)
        return NewScanner(scanner, "demo-token-that-does-not-work", "https://bastion.example")
    }

    override suspend fun revokeScanner(houseId: String, scannerId: String) {
        scanners.change({ it.id == scannerId && it.revokedAt == null }) {
            it.copy(revokedAt = Instant.now())
        }
    }

    override suspend fun devices(houseId: String): List<Device> =
        ofHouse(houseId, devices).sortedByDescending { it.lastSeenAt }

    override suspend fun updateDevice(houseId: String, deviceId: String, changes: DeviceChanges) {
        devices.change({ it.id == deviceId }) {
            it.copy(
                name = if (changes.setName) changes.name else it.name,
                roomId = if (changes.setRoom) changes.roomId else it.roomId,
                known = changes.known ?: it.known,
            )
        }
    }

    override suspend fun alerts(houseId: String, acknowledged: Boolean, limit: Int?): List<Alert> =
        ofHouse(houseId, alerts)
            .filter { (it.acknowledgedAt != null) == acknowledged }
            .sortedByDescending { it.createdAt }
            .let { if (limit == null) it else it.take(limit) }

    override suspend fun setAlert(houseId: String, alertId: String, acknowledged: Boolean) {
        alerts.change({ it.id == alertId }) {
            it.copy(acknowledgedAt = if (acknowledged) Instant.now() else null)
        }
    }

    override suspend fun rooms(houseId: String): List<SecurityRoom> = ofHouse(houseId, rooms)

    override fun hardeningDone(houseId: String): Set<Hardening> = ticks.of(houseId)

    override fun setHardening(houseId: String, item: Hardening, done: Boolean) =
        ticks.set(houseId, item, done)

    override suspend fun smartHome(houseId: String): SmartHome =
        if (houseId == DEMO_HOUSE) SmartHome(SmartStatus.OK, smart.toList())
        else SmartHome(SmartStatus.NOT_CONFIGURED)

    override suspend fun switchDevice(houseId: String, entityId: String, on: Boolean) {
        if (houseId != DEMO_HOUSE) throw RepositoryException("Not found")
        smart.change({ it.entityId == entityId && it.controllable && it.available }) {
            it.copy(state = if (on) "on" else "off")
        }
    }
}
