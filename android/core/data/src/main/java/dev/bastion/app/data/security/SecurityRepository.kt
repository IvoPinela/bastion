package dev.bastion.app.data.security

import dev.bastion.app.data.AppSession
import dev.bastion.app.domain.security.Alert
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.domain.security.Hardening
import dev.bastion.app.domain.security.NewScanner
import dev.bastion.app.domain.security.Scanner
import dev.bastion.app.domain.security.SecurityRoom
import dev.bastion.app.domain.security.SmartHome

/**
 * Network monitoring and smart home of a house. Every call that suspends may throw
 * [dev.bastion.app.data.RepositoryException].
 *
 * The scanner itself runs on a computer (agent/) and sends what it found to the API;
 * the phone only reads and annotates it.
 */
interface SecurityRepository {
    val isDemo: Boolean

    suspend fun scanners(houseId: String): List<Scanner>
    suspend fun createScanner(houseId: String, name: String): NewScanner
    suspend fun revokeScanner(houseId: String, scannerId: String)

    suspend fun devices(houseId: String): List<Device>
    suspend fun updateDevice(houseId: String, deviceId: String, changes: DeviceChanges)

    /** Newest first. */
    suspend fun alerts(houseId: String, acknowledged: Boolean, limit: Int? = null): List<Alert>
    suspend fun setAlert(houseId: String, alertId: String, acknowledged: Boolean)

    suspend fun rooms(houseId: String): List<SecurityRoom>

    /** What the owner marked as done, kept only for as long as the session. */
    fun hardeningDone(houseId: String): Set<Hardening>
    fun setHardening(houseId: String, item: Hardening, done: Boolean)

    suspend fun smartHome(houseId: String): SmartHome
    suspend fun switchDevice(houseId: String, entityId: String, on: Boolean)
}

/** The ticks of the checklist, which no server keeps. */
internal class Ticks {
    private val done = mutableMapOf<String, Set<Hardening>>()

    fun of(houseId: String): Set<Hardening> = done[houseId].orEmpty()

    fun set(houseId: String, item: Hardening, value: Boolean) {
        done[houseId] = if (value) of(houseId) + item else of(houseId) - item
    }
}

/** One repository for the session, so that demo changes survive navigation. */
fun AppSession.securityRepository(): SecurityRepository = keep("security") {
    client?.let { ApiSecurityRepository(it) } ?: DemoSecurityRepository()
}
