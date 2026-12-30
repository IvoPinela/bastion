package dev.bastion.app.data

import dev.bastion.app.domain.Cause
import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.House
import dev.bastion.app.domain.Payer
import dev.bastion.app.domain.Person
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.TenantFile
import java.time.LocalDate
import java.util.UUID

/** Invented data kept in memory, to try the app without an account. */
class DemoRepository : Repository {
    override val isDemo = true

    private val house = House("demo-house", "Oak Street house")
    private val year = LocalDate.now().year
    private val tenants = mutableListOf(
        Tenant("a", "Example tenant A", LocalDate.of(year - 4, 2, 1), LocalDate.of(year - 2, 7, 31),
            rent = "750".toBigDecimal(), deposit = "1500".toBigDecimal(),
            depositReturned = "1100".toBigDecimal(), monthlyCosts = "590".toBigDecimal(),
            unpaidMonths = 1, repairs = "50".toBigDecimal()),
        Tenant("b", "Example tenant B", LocalDate.of(year - 2, 9, 1),
            rent = "850".toBigDecimal(), deposit = "1700".toBigDecimal(),
            monthlyCosts = "580".toBigDecimal(), repairs = "120".toBigDecimal()),
    )
    private val people = mutableListOf(
        Person("p1", "b", "Example person 1", 1991, "Holder of the contract", "900 000 001"),
        Person("p2", "b", "Example person 2", 2018, "Child"),
        Person("p3", "a", "Example person 3", 1985, "Holder of the contract", "900 000 002",
            "person3@example.test"),
    )
    private val events = mutableListOf(
        TenantEvent("e1", "b", LocalDate.of(year - 1, 3, 12), EventKind.REPAIR,
            "120".toBigDecimal(), "Plumber came the same week", "Tap leaking", "Kitchen",
            Cause.WEAR, Payer.OWNER),
        TenantEvent("e2", "b", LocalDate.of(year - 1, 6, 2), EventKind.CONTACT,
            detail = "Asked about the contract renewal"),
        TenantEvent("e3", "b", LocalDate.of(year, 1, 20), EventKind.REPAIR,
            "240".toBigDecimal(), "Waiting for a technician", "Water heater stopped", "Bathroom",
            Cause.BUILDING, Payer.OWNER, fixed = false),
        TenantEvent("e4", "a", LocalDate.of(year - 3, 11, 4), EventKind.REPAIR,
            "180".toBigDecimal(), "Taken from the deposit", "Broken window", "Living room",
            Cause.DAMAGE, Payer.DEPOSIT),
    )
    private val files = mutableListOf<TenantFile>()

    private fun newId() = UUID.randomUUID().toString()

    override suspend fun houses() = listOf(house)
    override suspend fun tenants(houseId: String) = tenants.sortedByDescending { it.start }
    override suspend fun saveTenant(houseId: String, tenant: Tenant) {
        val at = tenants.indexOfFirst { it.id == tenant.id }
        if (at < 0) tenants += tenant.copy(id = newId()) else tenants[at] = tenant
    }
    override suspend fun deleteTenant(houseId: String, tenantId: String) {
        tenants.removeAll { it.id == tenantId }
        people.removeAll { it.tenantId == tenantId }
        events.removeAll { it.tenantId == tenantId }
        files.removeAll { it.tenantId == tenantId }
    }
    override suspend fun people(houseId: String) = people.toList()
    override suspend fun addPerson(houseId: String, person: Person) {
        people += person.copy(id = newId())
    }
    override suspend fun deletePerson(houseId: String, personId: String) {
        people.removeAll { it.id == personId }
    }
    override suspend fun events(houseId: String) = events.toList()
    override suspend fun addEvent(houseId: String, event: TenantEvent) {
        events += event.copy(id = newId())
    }
    override suspend fun deleteEvent(houseId: String, eventId: String) {
        events.removeAll { it.id == eventId }
    }
    override suspend fun files(houseId: String) = files.toList()
    override suspend fun addFile(houseId: String, tenantId: String, phase: Phase, name: String,
                                 data: ByteArray) {
        files += TenantFile(newId(), tenantId, phase, name)
    }
    override suspend fun fileUrl(houseId: String, fileId: String): String? = null
    override suspend fun deleteFile(houseId: String, fileId: String) {
        files.removeAll { it.id == fileId }
    }
}
