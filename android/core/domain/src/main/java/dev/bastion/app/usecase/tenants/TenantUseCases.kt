package dev.bastion.app.usecase.tenants

import javax.inject.Inject
import dev.bastion.app.data.Repository
import dev.bastion.app.domain.Person
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent

class GetTenantsUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String): List<Tenant> = repository.tenants(houseId)
}

/** Creates when the tenant has no id, changes otherwise. */
class SaveTenantUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, tenant: Tenant) =
        repository.saveTenant(houseId, tenant)
}

class DeleteTenantUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, tenantId: String) =
        repository.deleteTenant(houseId, tenantId)
}

class GetPeopleUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String): List<Person> = repository.people(houseId)
}

class AddPersonUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, person: Person) =
        repository.addPerson(houseId, person)
}

class DeletePersonUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, personId: String) =
        repository.deletePerson(houseId, personId)
}

class GetEventsUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String): List<TenantEvent> = repository.events(houseId)
}

class AddEventUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, event: TenantEvent) =
        repository.addEvent(houseId, event)
}

class DeleteEventUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, eventId: String) =
        repository.deleteEvent(houseId, eventId)
}

data class TenantRecord(
    val tenant: Tenant,
    val people: List<Person>,
    /** Newest first. */
    val events: List<TenantEvent>,
)

/** One tenant with everything about them, or null when the tenant no longer exists. */
class GetTenantRecordUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, tenantId: String): TenantRecord? {
        val tenant = repository.tenants(houseId).firstOrNull { it.id == tenantId } ?: return null
        val people = repository.people(houseId).filter { it.tenantId == tenantId }
        val events = repository.events(houseId).filter { it.tenantId == tenantId }
            .sortedByDescending { it.happened }
        return TenantRecord(tenant, people, events)
    }
}
