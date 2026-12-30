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
import org.json.JSONObject

private const val MAX_FILE_BYTES = 10 * 1024 * 1024 // the server refuses more

/** Tenants and their records, read and written through the API. */
class ApiRepository(private val client: ApiClient) : Repository {
    override val isDemo = false

    private fun house(houseId: String, vararg more: String) = listOf("houses", houseId, *more)

    override suspend fun houses(): List<House> =
        client.list(listOf("houses")) { House(it.getString("id"), it.getString("name")) }

    override suspend fun tenants(houseId: String): List<Tenant> =
        client.list(house(houseId, "tenants")) {
            Tenant(
                id = it.getString("id"),
                name = it.getString("name"),
                start = LocalDate.parse(it.getString("start_date")),
                end = if (it.isNull("end_date")) null
                else LocalDate.parse(it.getString("end_date")),
                rent = it.money("rent"),
                deposit = it.money("deposit"),
                depositReturned = it.money("deposit_returned"),
                monthlyCosts = it.money("monthly_costs"),
                unpaidMonths = it.getInt("unpaid_months"),
                repairs = it.money("repairs"),
                note = it.text("note"),
                phone = it.text("phone"),
                email = it.text("email"),
            )
        }.sortedByDescending { it.start }

    override suspend fun saveTenant(houseId: String, tenant: Tenant) {
        val body = JSONObject()
            .put("name", tenant.name)
            .put("start_date", tenant.start.toString())
            .put("end_date", tenant.end?.toString() ?: JSONObject.NULL)
            .put("rent", tenant.rent.toPlainString())
            .put("deposit", tenant.deposit.toPlainString())
            .put("deposit_returned", tenant.depositReturned.toPlainString())
            .put("monthly_costs", tenant.monthlyCosts.toPlainString())
            .put("unpaid_months", tenant.unpaidMonths)
            .put("repairs", tenant.repairs.toPlainString())
            .put("note", tenant.note)
            .put("phone", tenant.phone)
            .put("email", tenant.email)
            
        val id = tenant.id
        if (id == null) client.post(house(houseId, "tenants"), body)
        else client.put(house(houseId, "tenants", id), body)
    }

    override suspend fun deleteTenant(houseId: String, tenantId: String) {
        client.delete(house(houseId, "tenants", tenantId))
    }

    override suspend fun people(houseId: String): List<Person> =
        client.list(house(houseId, "tenant-people")) {
            Person(
                id = it.getString("id"),
                tenantId = it.getString("tenant_id"),
                name = it.getString("name"),
                birthYear = it.getInt("birth_year"),
                relation = it.text("relation"),
                phone = it.text("phone"),
                email = it.text("email"),
            )
        }

    override suspend fun addPerson(houseId: String, person: Person) {
        val body = JSONObject()
            .put("tenant_id", person.tenantId)
            .put("name", person.name)
            .put("birth_year", person.birthYear)
            .put("relation", person.relation)
            .put("phone", person.phone)
            .put("email", person.email)
            
        client.post(house(houseId, "tenant-people"), body)
    }

    override suspend fun deletePerson(houseId: String, personId: String) {
        client.delete(house(houseId, "tenant-people", personId))
    }

    override suspend fun events(houseId: String): List<TenantEvent> =
        client.list(house(houseId, "tenant-events")) { row ->
            TenantEvent(
                id = row.getString("id"),
                tenantId = row.getString("tenant_id"),
                happened = LocalDate.parse(row.getString("happened")),
                kind = EventKind.entries.firstOrNull { it.wire == row.text("kind") }
                    ?: EventKind.NOTE,
                amount = row.money("amount"),
                detail = row.text("detail"),
                item = row.text("item"),
                place = row.text("place"),
                cause = Cause.entries.firstOrNull { it.wire == row.text("cause") }
                    ?: Cause.NOT_SAID,
                paidBy = Payer.entries.firstOrNull { it.wire == row.text("paid_by") }
                    ?: Payer.OWNER,
                fixed = row.optBoolean("fixed", true),
            )
        }

    override suspend fun addEvent(houseId: String, event: TenantEvent) {
        val body = JSONObject()
            .put("tenant_id", event.tenantId)
            .put("happened", event.happened.toString())
            .put("kind", event.kind.wire)
            .put("amount", event.amount.toPlainString())
            .put("detail", event.detail)
            .put("item", event.item)
            .put("place", event.place)
            .put("cause", event.cause.wire)
            .put("paid_by", event.paidBy.wire)
            .put("fixed", event.fixed)
            
        client.post(house(houseId, "tenant-events"), body)
    }

    override suspend fun deleteEvent(houseId: String, eventId: String) {
        client.delete(house(houseId, "tenant-events", eventId))
    }

    override suspend fun files(houseId: String): List<TenantFile> =
        client.list(house(houseId, "tenant-files")) { row ->
            Phase.entries.firstOrNull { it.wire == row.getString("phase") }?.let {
                TenantFile(row.getString("id"), row.getString("tenant_id"), it,
                    row.getString("name"))
            }
        }.filterNotNull()

    override suspend fun addFile(
        houseId: String, tenantId: String, phase: Phase, name: String, data: ByteArray,
    ) {
        if (data.size > MAX_FILE_BYTES) {
            throw client.tooLarge()
        }
        client.upload(
            house(houseId, "tenants", tenantId, "files"),
            data,
            mapOf("filename" to name.ifBlank { "file" }.takeLast(255), "phase" to phase.wire),
        )
    }

    override suspend fun fileUrl(houseId: String, fileId: String): String {
        val text = client.get(house(houseId, "tenant-files", fileId, "url"))
        val url = client.read { JSONObject(text).getString("url") }
        return client.resolve(url)
    }

    override suspend fun deleteFile(houseId: String, fileId: String) {
        client.delete(house(houseId, "tenant-files", fileId))
    }
}
