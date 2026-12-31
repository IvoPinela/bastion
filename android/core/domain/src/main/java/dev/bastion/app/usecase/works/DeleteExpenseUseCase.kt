package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository

class DeleteExpenseUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(houseId: String, expenseId: String) =
        repository.deleteExpense(houseId, expenseId)
}
