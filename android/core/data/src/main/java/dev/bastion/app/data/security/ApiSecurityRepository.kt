package dev.bastion.app.data.security

import dev.bastion.app.data.ApiClient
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
import java.time.Instant
import java.time.OffsetDateTime
import org.json.JSONArray
import org.json.JSONObject

private const val PAGE_SIZE = 500 // the most the API returns at once

private fun moment(text: String): Instant = OffsetDateTime.parse(text).toInstant()

private fun JSONObject.textOrNull(name: String): String? = if (isNull(name)) null else getString(name)

private fun <T> JSONArray.map(item: (JSONObject) -> T): List<T> =
    List(length()) { item(getJSONObject(it)) }

private fun scanner(row: JSONObject) = Scanner(
    id = row.getString("id"),
    name = row.getString("name"),
    revokedAt = row.textOrNull("revoked_at")?.let(::moment),
    lastSeenAt = row.textOrNull("last_seen_at")?.let(::moment),
)

private fun port(row: JSONObject) = Port(
    port = row.getInt("port"),
    protocol = row.getString("protocol"),
    service = row.textOrNull("service"),
    open = row.getBoolean("open"),
    firstSeenAt = moment(row.getString("first_seen_at")),
    lastSeenAt = moment(row.getString("last_seen_at")),
)

private fun device(row: JSONObject) = Device(
    id = row.getString("id"),
    mac = row.getString("mac"),
    ip = row.textOrNull("ip"),
    hostname = row.textOrNull("hostname"),
    vendor = row.textOrNull("vendor"),
    name = row.textOrNull("name"),
    roomId = row.textOrNull("room_id"),
    known = row.getBoolean("known"),
    firstSeenAt = moment(row.getString("first_seen_at")),
    lastSeenAt = moment(row.getString("last_seen_at")),
    ports = row.getJSONArray("ports").map(::port)
        .sortedWith(compareBy<Port>({ it.port }, { it.protocol })),
)

private fun alert(row: JSONObject) = Alert(
    id = row.getString("id"),
    deviceId = row.getString("device_id"),
    kind = row.getString("kind"),
    severity = Severity.entries.firstOrNull { it.wire == row.getString("severity") }
        ?: Severity.INFO,
    message = row.getString("message"),
    createdAt = moment(row.getString("created_at")),
    acknowledgedAt = row.textOrNull("acknowledged_at")?.let(::moment),
)

private fun smartDevice(row: JSONObject) = SmartDevice(
    entityId = row.getString("entity_id"),
    name = row.getString("name"),
    kind = row.getString("kind"),
    state = row.getString("state"),
    unit = row.textOrNull("unit"),
    deviceClass = row.textOrNull("device_class"),
    area = row.textOrNull("area"),
    available = row.getBoolean("available"),
    controllable = row.getBoolean("controllable"),
)

/** The Bastion API. The Home Assistant token stays on the server. */
class ApiSecurityRepository(private val client: ApiClient) : SecurityRepository {
    override val isDemo = false

    private val ticks = Ticks()

    private fun house(houseId: String, vararg more: String) = listOf("houses", houseId, *more)

    /** Every row, or the first [limit]. */
    private suspend fun <T> pages(
        path: List<String>,
        query: Map<String, String> = emptyMap(),
        limit: Int? = null,
        item: (JSONObject) -> T,
    ): List<T> {
        val size = minOf(limit ?: PAGE_SIZE, PAGE_SIZE)
        val found = mutableListOf<T>()
        while (true) {
            val page = mapOf("limit" to size.toString(), "offset" to found.size.toString())
            val text = client.get(path, query + page)
            val rows = client.read { JSONArray(text).map(item) }
            found += rows
            if (rows.size < size || (limit != null && found.size >= limit)) break
        }
        return if (limit == null) found else found.take(limit)
    }

    override suspend fun scanners(houseId: String): List<Scanner> =
        client.list(house(houseId, "scanners"), ::scanner)

    override suspend fun createScanner(houseId: String, name: String): NewScanner {
        val text = client.post(house(houseId, "scanners"), JSONObject().put("name", name))
        return client.read {
            val row = JSONObject(text)
            NewScanner(scanner(row), row.getString("token"), client.address)
        }
    }

    override suspend fun revokeScanner(houseId: String, scannerId: String) {
        client.delete(house(houseId, "scanners", scannerId))
    }

    override suspend fun devices(houseId: String): List<Device> =
        pages(house(houseId, "devices"), item = ::device)

    override suspend fun updateDevice(houseId: String, deviceId: String, changes: DeviceChanges) {
        val body = JSONObject()
        if (changes.setName) body.put("name", changes.name ?: JSONObject.NULL)
        if (changes.setRoom) body.put("room_id", changes.roomId ?: JSONObject.NULL)
        changes.known?.let { body.put("known", it) }
        client.patch(house(houseId, "devices", deviceId), body)
    }

    override suspend fun alerts(houseId: String, acknowledged: Boolean, limit: Int?): List<Alert> =
        pages(
            house(houseId, "alerts"),
            mapOf("acknowledged" to acknowledged.toString()),
            limit,
            ::alert,
        )

    override suspend fun setAlert(houseId: String, alertId: String, acknowledged: Boolean) {
        client.patch(house(houseId, "alerts", alertId), JSONObject().put("acknowledged", acknowledged))
    }

    override suspend fun rooms(houseId: String): List<SecurityRoom> =
        client.list(house(houseId, "rooms")) {
            SecurityRoom(it.getString("id"), it.getString("name"))
        }

    override fun hardeningDone(houseId: String): Set<Hardening> = ticks.of(houseId)

    override fun setHardening(houseId: String, item: Hardening, done: Boolean) =
        ticks.set(houseId, item, done)

    override suspend fun smartHome(houseId: String): SmartHome {
        val text = client.get(house(houseId, "smart"))
        return client.read {
            val body = JSONObject(text)
            val status = SmartStatus.entries
                .firstOrNull { it.name.equals(body.getString("status"), ignoreCase = true) }
                ?: throw client.unexpected()
            SmartHome(
                status,
                body.optJSONArray("devices")?.map(::smartDevice).orEmpty(),
                body.optBoolean("areas_known", false),
            )
        }
    }

    override suspend fun switchDevice(houseId: String, entityId: String, on: Boolean) {
        client.put(house(houseId, "smart", "devices", entityId), JSONObject().put("on", on))
    }
}
