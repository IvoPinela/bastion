package dev.bastion.app.data

import dev.bastion.app.domain.House
import dev.bastion.app.domain.Person
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.TenantFile

/** What the screens read and write. Every call may throw [RepositoryException]. */
interface Repository {
    val isDemo: Boolean

    suspend fun houses(): List<House>

    suspend fun tenants(houseId: String): List<Tenant>
    /** Creates when the tenant has no id, changes otherwise. */
    suspend fun saveTenant(houseId: String, tenant: Tenant)
    suspend fun deleteTenant(houseId: String, tenantId: String)

    suspend fun people(houseId: String): List<Person>
    suspend fun addPerson(houseId: String, person: Person)
    suspend fun deletePerson(houseId: String, personId: String)

    suspend fun events(houseId: String): List<TenantEvent>
    suspend fun addEvent(houseId: String, event: TenantEvent)
    suspend fun deleteEvent(houseId: String, eventId: String)

    suspend fun files(houseId: String): List<TenantFile>
    suspend fun addFile(houseId: String, tenantId: String, phase: Phase, name: String,
                        data: ByteArray)
    /** A short-lived address of the file, or null when there is none to open (demo). */
    suspend fun fileUrl(houseId: String, fileId: String): String?
    suspend fun deleteFile(houseId: String, fileId: String)
}
