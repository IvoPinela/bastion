package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.Attachment
import dev.bastion.app.domain.works.FilesNotSavedException
import dev.bastion.app.domain.works.NewExpense
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Replaces the figures of an expense, then removes and adds its files. */
class EditExpenseUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(
        houseId: String, expenseId: String, expense: NewExpense, removed: List<Attachment>,
    ) = withContext(NonCancellable) {
        checkFiles(expense)
        val ready = repository.withMaterials(houseId, expense)
        repository.updateExpense(houseId, expenseId, ready)
        try {
            removed.forEach { repository.deleteFile(houseId, expenseId, it) }
            ready.files.forEach { repository.uploadFile(houseId, expenseId, it) }
        } catch (error: RepositoryException) {
            throw FilesNotSavedException(error.message.orEmpty())
        }
    }
}
