package dev.bastion.app.data.works

import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.money
import dev.bastion.app.data.text
import dev.bastion.app.domain.House
import dev.bastion.app.domain.works.Attachment
import dev.bastion.app.domain.works.Expense
import dev.bastion.app.domain.works.ExpenseLine
import dev.bastion.app.domain.works.LineKind
import dev.bastion.app.domain.works.Material
import dev.bastion.app.domain.works.NewExpense
import dev.bastion.app.domain.works.PickedFile
import dev.bastion.app.domain.works.Room
import dev.bastion.app.domain.works.WorksHouse
import dev.bastion.app.domain.works.newestFirst
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.optionalId(name: String): String? = if (isNull(name)) null else getString(name)

private fun <T> JSONArray.objects(item: (JSONObject) -> T): List<T> =
    List(length()) { item(getJSONObject(it)) }

class ApiWorksRepository(
    private val client: ApiClient,
    drafts: DraftStore = MemoryDrafts(),
) : WorksRepository, DraftStore by drafts {
    override val isDemo = false

    private fun path(houseId: String, vararg more: String) = listOf("houses", houseId, *more)

    private fun named(name: String, budget: BigDecimal) =
        JSONObject().put("name", name).put("budget", budget.toPlainString())

    override suspend fun house(house: House): WorksHouse =
        client.list(listOf("houses")) {
            WorksHouse(it.getString("id"), it.getString("name"), it.money("budget"))
        }.firstOrNull { it.id == house.id } ?: throw client.unexpected()

    override suspend fun createHouse(name: String, budget: BigDecimal): String =
        JSONObject(client.post(listOf("houses"), named(name, budget))).getString("id")

    override suspend fun updateHouse(houseId: String, name: String, budget: BigDecimal) {
        client.patch(path(houseId), named(name, budget))
    }

    override suspend fun rooms(houseId: String): List<Room> =
        client.list(path(houseId, "rooms")) {
            Room(it.getString("id"), it.getString("name"), it.money("budget"))
        }

    override suspend fun createRoom(houseId: String, name: String, budget: BigDecimal) {
        client.post(path(houseId, "rooms"), named(name, budget))
    }

    override suspend fun updateRoom(houseId: String, room: Room) {
        client.patch(path(houseId, "rooms", room.id), named(room.name, room.budget))
    }

    override suspend fun deleteRoom(houseId: String, roomId: String) {
        client.delete(path(houseId, "rooms", roomId))
    }

    private fun material(row: JSONObject) = Material(row.getString("id"), row.getString("name"))

    override suspend fun materials(houseId: String): List<Material> =
        client.list(path(houseId, "materials"), ::material).sortedBy { it.name.lowercase() }

    override suspend fun createMaterial(houseId: String, name: String): Material {
        val text = client.post(path(houseId, "materials"), JSONObject().put("name", name))
        return client.read { material(JSONObject(text)) }
    }

    private fun attachment(row: JSONObject): Attachment {
        // Stored as "<random>-<name>"; the size is not recorded.
        val name = row.getString("storage_path").substringAfterLast('/').substringAfter('-', "")
        return Attachment(
            row.getString("id"),
            name.ifEmpty { "invoice" },
            row.getString("mime_type") == "application/pdf",
        )
    }

    private fun expense(row: JSONObject) = Expense(
        id = row.getString("id"),
        spentOn = LocalDate.parse(row.getString("spent_on")),
        supplier = row.getString("supplier"),
        note = row.text("note").ifEmpty { null },
        lines = row.getJSONArray("lines").objects { line ->
            ExpenseLine(
                net = line.money("net_amount"),
                vatRate = line.money("vat_rate"),
                vat = line.money("vat_amount"),
                kind = LineKind.entries.firstOrNull { it.wire == line.getString("kind") }
                    ?: LineKind.OTHER,
                roomId = line.optionalId("room_id"),
                materialId = line.optionalId("material_id"),
                description = line.text("description"),
            )
        },
        attachments = row.getJSONArray("attachments").objects(::attachment),
    )

    override suspend fun expenses(houseId: String): List<Expense> =
        newestFirst(client.list(path(houseId, "expenses"), ::expense))

    private fun body(expense: NewExpense): JSONObject {
        val lines = JSONArray()
        expense.lines.forEach {
            lines.put(
                JSONObject()
                    .put("room_id", it.roomId ?: JSONObject.NULL)
                    .put("material_id", it.materialId ?: JSONObject.NULL)
                    .put("kind", it.kind.wire)
                    .put("description", it.description)
                    .put("net_amount", it.net.toPlainString())
                    .put("vat_rate", it.vatRate.toPlainString())
                    .put("vat_amount", it.vat.toPlainString()),
            )
        }
        return JSONObject()
            .put("spent_on", expense.spentOn.toString())
            .put("supplier", expense.supplier)
            .put("note", expense.note ?: JSONObject.NULL)
            .put("lines", lines)
    }

    override suspend fun createExpense(houseId: String, expense: NewExpense, id: String?): String {
        val sent = body(expense).also { if (id != null) it.put("id", id) }
        val text = client.post(path(houseId, "expenses"), sent)
        return client.read { JSONObject(text).getString("id") }
    }

    override suspend fun updateExpense(houseId: String, expenseId: String, expense: NewExpense) {
        client.patch(path(houseId, "expenses", expenseId), body(expense))
    }

    override suspend fun deleteExpense(houseId: String, expenseId: String) {
        client.delete(path(houseId, "expenses", expenseId))
    }

    override suspend fun uploadFile(
        houseId: String, expenseId: String, file: PickedFile, uploadId: String?,
    ) {
        client.upload(
            path(houseId, "expenses", expenseId, "attachments"),
            file.data,
            listOfNotNull(
                "filename" to file.name.ifBlank { "file" }.takeLast(255),
                uploadId?.let { "upload_id" to it },
            ).toMap(),
        )
    }

    override suspend fun deleteFile(houseId: String, expenseId: String, attachment: Attachment) {
        client.delete(path(houseId, "expenses", expenseId, "attachments", attachment.id))
    }

    override suspend fun fileUrl(houseId: String, expenseId: String, attachmentId: String): String {
        val text = client.get(
            path(houseId, "expenses", expenseId, "attachments", attachmentId, "url"),
        )
        val url = client.resolve(client.read { JSONObject(text).getString("url") })
        if (!url.startsWith("https://")) throw client.unexpected()
        return url
    }
}
