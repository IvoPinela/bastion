package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class OpenDocumentUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, documentId: String) = repository.documentUrl(houseId, documentId)
}
