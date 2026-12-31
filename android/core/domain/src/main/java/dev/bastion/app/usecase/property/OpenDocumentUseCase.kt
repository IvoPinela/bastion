package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository

class OpenDocumentUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, documentId: String) = repository.documentUrl(houseId, documentId)
}
