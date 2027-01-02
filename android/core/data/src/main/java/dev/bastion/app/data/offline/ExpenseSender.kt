package dev.bastion.app.data.offline

import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.SignedOutException
import dev.bastion.app.data.UnreachableException
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.finance.addExpense
import dev.bastion.app.domain.offline.PendingExpense
import dev.bastion.app.domain.offline.PendingSpending
import dev.bastion.app.domain.offline.PendingWorks
import dev.bastion.app.domain.works.FilesNotSavedException
import java.util.UUID

/** How many expense ids the budget remembers, as many as the server accepts. */
private const val REMEMBERED = 100

/**
 * Saves one expense on the server. Safe to repeat: after a lost answer, or the app
 * closing halfway, sending it again adds nothing twice.
 */
open class ExpenseSender(
    private val works: WorksRepository,
    private val budgets: BudgetRepository,
) {
    /**
     * [allOrNothing] is for a form still open: an expense whose file is refused is
     * removed, so that the form can be saved again.
     */
    open suspend fun send(item: PendingExpense, allOrNothing: Boolean) {
        when (item) {
            is PendingSpending -> spending(item)
            is PendingWorks -> works(item, allOrNothing)
        }
    }

    // The latest budget is read each time, also after another device saved (409).
    private suspend fun spending(item: PendingSpending) {
        budgets.update { budget ->
            if (item.id in budget.applied) budget
            else addExpense(budget, item.on, item.amount, item.description, item.category)
                .copy(applied = (budget.applied + item.id).takeLast(REMEMBERED))
        }
    }

    private suspend fun works(item: PendingWorks, allOrNothing: Boolean) {
        val house = item.houseId
        val ready = item.expense.copy(
            lines = item.expense.lines.map { line ->
                val name = line.newMaterial ?: return@map line
                line.copy(materialId = works.createMaterial(house, name).id, newMaterial = null)
            },
        )
        val id = works.createExpense(house, ready, item.id)
        try {
            ready.files.forEachIndexed { index, file ->
                val upload = UUID.nameUUIDFromBytes("${item.id}/$index".toByteArray())
                works.uploadFile(house, id, file, upload.toString())
            }
        } catch (error: UnreachableException) {
            throw error
        } catch (error: SignedOutException) {
            throw error
        } catch (error: RepositoryException) {
            if (!allOrNothing) throw FilesNotSavedException(error.message.orEmpty())
            try {
                works.deleteExpense(house, id)
            } catch (again: RepositoryException) {
                throw FilesNotSavedException(error.message.orEmpty())
            }
            throw error
        }
    }
}
