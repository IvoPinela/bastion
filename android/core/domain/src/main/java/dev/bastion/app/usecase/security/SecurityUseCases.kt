package dev.bastion.app.usecase.security

import javax.inject.Inject
import dev.bastion.app.data.security.SecurityRepository
import dev.bastion.app.domain.security.Alert
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.domain.security.Hardening
import dev.bastion.app.domain.security.MAX_LABEL
import dev.bastion.app.domain.security.NewScanner
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.SmartDevice
import dev.bastion.app.domain.security.SmartHome

private const val RECENT_CLOSED = 5

/** Everything the network screen shows. */
class GetNetworkUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String) = SecurityData(
        scanners = repository.scanners(houseId),
        devices = repository.devices(houseId),
        alerts = repository.alerts(houseId, acknowledged = false),
        recentlyClosed = repository.alerts(houseId, acknowledged = true, limit = RECENT_CLOSED),
        rooms = repository.rooms(houseId),
    )
}

/** Trust, rename or place a device. */
class UpdateDeviceUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String, device: Device, changes: DeviceChanges) {
        // The API refuses an empty change.
        if (changes.isEmpty) return
        val clean = changes.copy(name = changes.name?.trim()?.take(MAX_LABEL)?.ifEmpty { null })
        repository.updateDevice(houseId, device.id, clean)
    }
}

/** Close an alert, or reopen it. */
class SetAlertAcknowledgedUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String, alert: Alert, acknowledged: Boolean) =
        repository.setAlert(houseId, alert.id, acknowledged)
}

class CreateScannerUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String, name: String): NewScanner {
        val label = name.trim().take(MAX_LABEL)
        require(label.isNotEmpty())
        return repository.createScanner(houseId, label)
    }
}

class RevokeScannerUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String, scannerId: String) =
        repository.revokeScanner(houseId, scannerId)
}

class GetHardeningUseCase @Inject constructor(private val repository: SecurityRepository) {
    operator fun invoke(houseId: String): Set<Hardening> = repository.hardeningDone(houseId)
}

class SetHardeningUseCase @Inject constructor(private val repository: SecurityRepository) {
    operator fun invoke(houseId: String, item: Hardening, done: Boolean) =
        repository.setHardening(houseId, item, done)
}

class GetSmartHomeUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String): SmartHome = repository.smartHome(houseId)
}

/** Only what Home Assistant says can be switched, and is answering. */
class SwitchSmartDeviceUseCase @Inject constructor(private val repository: SecurityRepository) {
    suspend operator fun invoke(houseId: String, device: SmartDevice, on: Boolean) {
        require(device.controllable && device.available)
        repository.switchDevice(houseId, device.entityId, on)
    }
}
