package dev.bastion.app.data.works

import dev.bastion.app.data.demoText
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
import dev.bastion.app.domain.works.computeVat
import dev.bastion.app.domain.works.newestFirst
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

private fun newId() = UUID.randomUUID().toString()

/** Invented works, kept in memory. */
class DemoWorksRepository(
    drafts: DraftStore = MemoryDrafts(),
    private val today: LocalDate = LocalDate.now(),
) : WorksRepository, DraftStore by drafts {
    override val isDemo = true

    private class Data(
        var house: WorksHouse,
        val rooms: MutableList<Room>,
        val materials: MutableList<Material>,
        val expenses: MutableList<Expense>,
    )

    private val houses = mutableMapOf<String, Data>()

    private fun data(houseId: String) = houses.getValue(houseId)

    private fun seed(house: House): Data {
        val kitchen = Room(newId(), demoText("Kitchen"), BigDecimal("12000.00"))
        val bathroom = Room(newId(), demoText("Bathroom"), BigDecimal("4500.00"))
        val living = Room(newId(), demoText("Living room"), BigDecimal("6000.00"))
        val attic = Room(newId(), demoText("Attic"), BigDecimal("0.00"))
        val tiles = Material(newId(), demoText("Ceramic tiles"))
        val paint = Material(newId(), demoText("Paint"))
        val wood = Material(newId(), demoText("Oak flooring"))

        fun line(
            net: String, room: Room?, kind: LineKind, material: Material? = null,
            what: String = "", rate: String = "23.00",
        ) = ExpenseLine(
            BigDecimal(net), BigDecimal(rate), computeVat(BigDecimal(net), BigDecimal(rate)),
            kind, room?.id, material?.id, what,
        )

        fun expense(daysAgo: Long, supplier: String, vararg lines: ExpenseLine, file: String? = null) =
            Expense(
                newId(), today.minusDays(daysAgo), supplier, null, lines.toList(),
                listOfNotNull(file?.let { Attachment(newId(), it, it.endsWith(".pdf")) }),
            )

        return Data(
            WorksHouse(house.id, house.name, BigDecimal("30000.00")),
            mutableListOf(kitchen, bathroom, living, attic),
            mutableListOf(tiles, paint, wood),
            mutableListOf(
                expense(
                    2, "Azulejos Silva", line("1240.00", kitchen, LineKind.MATERIAL, tiles, demoText("Wall tiles")),
                    line("380.00", bathroom, LineKind.MATERIAL, tiles), file = "invoice-tiles.pdf",
                ),
                expense(
                    9, "Obras Lima", line("3200.00", bathroom, LineKind.LABOUR, what = demoText("Plumbing")),
                    line("1900.00", kitchen, LineKind.LABOUR, what = demoText("Electrical wiring")),
                ),
                expense(
                    20, "Casa das Tintas", line("210.50", living, LineKind.MATERIAL, paint),
                    file = "receipt.jpg",
                ),
                expense(
                    35, "Madeiras Norte", line("4800.00", living, LineKind.MATERIAL, wood),
                    file = "flooring.pdf",
                ),
                expense(48, "Camara Municipal", line("420.00", null, LineKind.LICENCE, rate = "0.00")),
                expense(
                    60, "Aluga Tudo", line("260.00", kitchen, LineKind.EQUIPMENT, what = demoText("Scaffolding")),
                    file = "rental.pdf",
                ),
            ),
        )
    }

    override suspend fun house(house: House): WorksHouse =
        houses.getOrPut(house.id) { seed(house) }.house

    /** The demo has one list of houses, which belongs to another area: nothing to add to. */
    override suspend fun createHouse(name: String, budget: BigDecimal): String = ""

    override suspend fun updateHouse(houseId: String, name: String, budget: BigDecimal) {
        data(houseId).house = WorksHouse(houseId, name, budget)
    }

    override suspend fun rooms(houseId: String): List<Room> =
        data(houseId).rooms.sortedBy { it.name.lowercase() }

    override suspend fun createRoom(houseId: String, name: String, budget: BigDecimal) {
        data(houseId).rooms.add(Room(newId(), name, budget))
    }

    override suspend fun updateRoom(houseId: String, room: Room) {
        val rooms = data(houseId).rooms
        val index = rooms.indexOfFirst { it.id == room.id }
        if (index >= 0) rooms[index] = room
    }

    override suspend fun deleteRoom(houseId: String, roomId: String) {
        data(houseId).rooms.removeAll { it.id == roomId }
    }

    override suspend fun materials(houseId: String): List<Material> =
        data(houseId).materials.sortedBy { it.name.lowercase() }

    override suspend fun createMaterial(houseId: String, name: String): Material {
        val materials = data(houseId).materials
        return materials.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: Material(newId(), name).also { materials.add(it) }
    }

    override suspend fun expenses(houseId: String): List<Expense> =
        newestFirst(data(houseId).expenses)

    private fun stored(id: String, expense: NewExpense, attachments: List<Attachment>) = Expense(
        id, expense.spentOn, expense.supplier, expense.note,
        expense.lines.map { it.copy(newMaterial = null) }, attachments,
    )

    private fun change(houseId: String, expenseId: String, edit: (Expense) -> Expense) {
        val expenses = data(houseId).expenses
        val index = expenses.indexOfFirst { it.id == expenseId }
        if (index >= 0) expenses[index] = edit(expenses[index])
    }

    override suspend fun createExpense(houseId: String, expense: NewExpense, id: String?): String {
        val made = newId()
        data(houseId).expenses.add(stored(made, expense, emptyList()))
        return made
    }

    override suspend fun updateExpense(houseId: String, expenseId: String, expense: NewExpense) =
        change(houseId, expenseId) { stored(expenseId, expense, it.attachments) }

    override suspend fun deleteExpense(houseId: String, expenseId: String) {
        data(houseId).expenses.removeAll { it.id == expenseId }
    }

    override suspend fun uploadFile(
        houseId: String, expenseId: String, file: PickedFile, uploadId: String?,
    ) =
        change(houseId, expenseId) {
            val added = Attachment(newId(), file.name, file.name.endsWith(".pdf", ignoreCase = true))
            it.copy(attachments = it.attachments + added)
        }

    override suspend fun deleteFile(houseId: String, expenseId: String, attachment: Attachment) =
        change(houseId, expenseId) { expense ->
            expense.copy(attachments = expense.attachments.filterNot { it.id == attachment.id })
        }

    override suspend fun fileUrl(houseId: String, expenseId: String, attachmentId: String): String? =
        null
}
