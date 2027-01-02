package dev.bastion.app.data.works

import dev.bastion.app.domain.House
import dev.bastion.app.domain.works.Attachment
import dev.bastion.app.domain.works.Expense
import dev.bastion.app.domain.works.ExpenseForm
import dev.bastion.app.domain.works.Material
import dev.bastion.app.domain.works.NewExpense
import dev.bastion.app.domain.works.PickedFile
import dev.bastion.app.domain.works.Room
import dev.bastion.app.domain.works.WorksHouse
import java.math.BigDecimal

/** Expenses started and not yet saved. They have no table: they live until the app closes. */
interface DraftStore {
    fun drafts(houseId: String): List<ExpenseForm>
    fun saveDraft(form: ExpenseForm)
    fun deleteDraft(formId: String)
}

class MemoryDrafts : DraftStore {
    private val kept = LinkedHashMap<String, ExpenseForm>()

    override fun drafts(houseId: String): List<ExpenseForm> =
        kept.values.filter { it.houseId == houseId }

    override fun saveDraft(form: ExpenseForm) {
        kept[form.id] = form
    }

    override fun deleteDraft(formId: String) {
        kept.remove(formId)
    }
}

/**
 * Rooms, materials, expenses and invoice files of a house. The files of a
 * [NewExpense] are not sent by [createExpense] or [updateExpense]: see [uploadFile].
 * Materials named in `newMaterial` must have been created first.
 */
interface WorksRepository : DraftStore {
    val isDemo: Boolean

    suspend fun house(house: House): WorksHouse
    /** Returns the id of the new house; empty in the demo, which keeps none. */
    suspend fun createHouse(name: String, budget: BigDecimal): String
    suspend fun updateHouse(houseId: String, name: String, budget: BigDecimal)

    suspend fun rooms(houseId: String): List<Room>
    suspend fun createRoom(houseId: String, name: String, budget: BigDecimal)
    suspend fun updateRoom(houseId: String, room: Room)
    suspend fun deleteRoom(houseId: String, roomId: String)

    suspend fun materials(houseId: String): List<Material>

    /** Returns the material with this name, creating it if needed. */
    suspend fun createMaterial(houseId: String, name: String): Material

    suspend fun expenses(houseId: String): List<Expense>

    /**
     * Returns the id of the new expense. With an [id] of the caller's, asking again
     * with the same one creates nothing new.
     */
    suspend fun createExpense(houseId: String, expense: NewExpense, id: String? = null): String
    suspend fun updateExpense(houseId: String, expenseId: String, expense: NewExpense)
    suspend fun deleteExpense(houseId: String, expenseId: String)

    /** With an [uploadId], sending the same file again adds nothing. */
    suspend fun uploadFile(
        houseId: String, expenseId: String, file: PickedFile, uploadId: String? = null,
    )
    suspend fun deleteFile(houseId: String, expenseId: String, attachment: Attachment)

    /** A link that opens the file and expires within minutes; null in the demo. */
    suspend fun fileUrl(houseId: String, expenseId: String, attachmentId: String): String?
}
