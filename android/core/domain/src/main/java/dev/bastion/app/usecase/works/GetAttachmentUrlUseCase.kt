package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.WorksRepository

class GetAttachmentUrlUseCase(private val repository: WorksRepository) {
    /** Null when the file cannot be opened (demo). */
    suspend operator fun invoke(houseId: String, expenseId: String, attachmentId: String): String? =
        repository.fileUrl(houseId, expenseId, attachmentId)
}
