package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class DeleteDocumentUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, documentId: String) = repository.deleteDocument(houseId, documentId)
}
