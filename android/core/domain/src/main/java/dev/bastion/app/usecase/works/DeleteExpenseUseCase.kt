package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.WorksRepository

class DeleteExpenseUseCase(private val repository: WorksRepository) {
    suspend operator fun invoke(houseId: String, expenseId: String) =
        repository.deleteExpense(houseId, expenseId)
}
