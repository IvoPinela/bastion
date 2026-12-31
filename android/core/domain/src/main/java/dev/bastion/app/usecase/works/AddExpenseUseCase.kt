package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.FilesNotSavedException
import dev.bastion.app.domain.works.NewExpense
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Saves the expense with its files, or nothing. */
class AddExpenseUseCase @Inject constructor(private val repository: WorksRepository) {
    // Not cancellable: leaving the screen must not leave half an expense behind.
    suspend operator fun invoke(houseId: String, expense: NewExpense) = withContext(NonCancellable) {
        checkFiles(expense)
        val ready = repository.withMaterials(houseId, expense)
        val id = repository.createExpense(houseId, ready)
        try {
            ready.files.forEach { repository.uploadFile(houseId, id, it) }
        } catch (error: RepositoryException) {
            try {
                repository.deleteExpense(houseId, id)
            } catch (again: RepositoryException) {
                throw FilesNotSavedException(error.message.orEmpty())
            }
            throw error
        }
    }
}
