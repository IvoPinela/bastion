package dev.bastion.app.domain.security

// The same as client/logic/security_plan.py: kinds of open doors and a score per device.

private val EXPOSURE = listOf(
    "remote" to setOf(22, 23, 2323, 3389, 5555, 5900, 5901, 5902, 5985),
    "files" to setOf(21, 69, 139, 445, 548, 2049),
    "web" to setOf(80, 443, 8000, 8080, 8443),
    "data" to setOf(1433, 2375, 3306, 5432, 6379, 27017),
    "smart" to setOf(161, 554, 1883, 8883, 9100),
)

data class Exposed(val group: String, val ports: Int, val devices: Int)

/** The groups that have open ports, most ports first. */
fun exposure(devices: List<Device>): List<Exposed> =
    devices.flatMap { device -> device.ports.filter { it.open }.map { device.mac to it.port } }
        .groupBy { (_, port) -> EXPOSURE.firstOrNull { port in it.second }?.first ?: "other" }
        .map { (group, rows) -> Exposed(group, rows.size, rows.map { it.first }.distinct().size) }
        .sortedWith(compareByDescending<Exposed> { it.ports }.thenBy { it.group })

/** 100 is nothing known against it. A guide to what to look at first. */
fun deviceScore(device: Device): Int {
    val risks = device.ports.filter { it.open }
        .mapNotNull { findRisk(it.port, it.protocol, it.service) }.distinct()
    val lost = risks.sumOf { if (it.severity == Severity.CRITICAL) 60L else 25L }.toInt()
    return (100 - lost - if (device.known) 0 else 25).coerceAtLeast(0)
}

fun scoreLevel(score: Int): String = when {
    score >= 80 -> "good"
    score >= 50 -> "attention"
    else -> "danger"
}
