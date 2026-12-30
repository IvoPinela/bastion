package dev.bastion.app.security

import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.NetworkLevel
import dev.bastion.app.domain.security.Port
import dev.bastion.app.domain.security.Risk
import dev.bastion.app.domain.security.Scanner
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.actionPlan
import dev.bastion.app.domain.security.assess
import dev.bastion.app.domain.security.findRisk
import dev.bastion.app.domain.security.postureChecks
import dev.bastion.app.domain.security.recentChanges
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val NOW = Instant.parse("2026-06-15T12:00:00Z")

private fun device(ports: List<Int> = emptyList(), known: Boolean = true, daysOld: Long = 30) =
    Device(
        "d", "3c:52:82:00:00:01", "192.168.1.5", null, null, "Camera", null, known,
        NOW.minus(Duration.ofDays(daysOld)), NOW,
        ports.map { Port(it, "tcp", null, true, NOW, NOW) },
    )

class SecurityRulesTest {
    @Test
    fun portNumberWinsOverServiceName() {
        assertEquals(Risk.TELNET, findRisk(23, "tcp", "ftp"))
        assertEquals(Risk.FTP, findRisk(2121, "tcp", "FTP"))
        assertNull(findRisk(8883, "tcp", "mqtt"))
        assertNull(findRisk(23, "udp", null))
    }

    @Test
    fun nothingScannedIsNotCalledSafe() {
        val status = assess(SecurityData(), NOW)
        assertEquals(NetworkLevel.NOT_MONITORED, status.level)
        assertEquals(0, postureChecks(status, emptyList()).count { it.second == true })
    }

    @Test
    fun criticalPortAsksToActNow() {
        val data = SecurityData(
            scanners = listOf(Scanner("s", "PC", lastSeenAt = NOW)),
            devices = listOf(device(listOf(23))),
        )
        assertEquals(NetworkLevel.CRITICAL, assess(data, NOW).level)
    }

    @Test
    fun oldScanIsOutOfDate() {
        val data = SecurityData(devices = listOf(device()))
        val later = NOW.plus(Duration.ofDays(8))
        assertEquals(NetworkLevel.STALE, assess(data, later).level)
    }

    @Test
    fun twoFileSharingPortsAreOneThingToDo() {
        val data = SecurityData(
            scanners = listOf(Scanner("s", "PC", lastSeenAt = NOW)),
            devices = listOf(device(listOf(139, 445), known = false)),
        )
        assertEquals(2, actionPlan(data.devices, assess(data, NOW)).size)
    }

    @Test
    fun portsOfANewDeviceAreNotCountedTwice() {
        assertEquals(1 to 0, recentChanges(listOf(device(listOf(80), daysOld = 1)), NOW))
        assertEquals(0 to 1, recentChanges(listOf(device(listOf(80))), NOW))
    }
}
