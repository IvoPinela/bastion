package dev.bastion.app.security

import dev.bastion.app.data.security.DemoSecurityRepository
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.usecase.security.GetNetworkUseCase
import dev.bastion.app.usecase.security.SetAlertAcknowledgedUseCase
import dev.bastion.app.usecase.security.UpdateDeviceUseCase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val HOUSE = "demo-house"

class SecurityUseCasesTest {
    private val repository = DemoSecurityRepository()
    private val getNetwork = GetNetworkUseCase(repository)

    @Test
    fun trustingADeviceCanBeUndone() = runBlocking {
        val update = UpdateDeviceUseCase(repository)
        val device = getNetwork(HOUSE).devices.first { !it.known }
        val changes = DeviceChanges(setName = true, name = "  Phone ", known = true)
        update(HOUSE, device, changes)
        val saved = getNetwork(HOUSE).devices.first { it.id == device.id }
        assertEquals("Phone", saved.name)
        assertEquals(true, saved.known)

        update(HOUSE, saved, changes.undoneOn(device))
        val back = getNetwork(HOUSE).devices.first { it.id == device.id }
        assertNull(back.name)
        assertEquals(false, back.known)
    }

    @Test
    fun closedAlertsMoveToTheRecentList() = runBlocking {
        val alert = getNetwork(HOUSE).alerts.first()
        SetAlertAcknowledgedUseCase(repository)(HOUSE, alert, true)
        val data = getNetwork(HOUSE)
        assertEquals(1, data.alerts.size)
        assertEquals(alert.id, data.recentlyClosed.single().id)
    }
}
