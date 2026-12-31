package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.DocumentKind

class UploadDocumentUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(
        houseId: String, kind: DocumentKind, name: String, data: ByteArray,
    ) = repository.addDocument(houseId, kind, name, data)
}
