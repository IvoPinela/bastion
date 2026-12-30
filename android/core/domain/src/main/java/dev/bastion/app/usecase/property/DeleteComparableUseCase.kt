package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class DeleteComparableUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, comparableId: String) = repository.deleteComparable(houseId, comparableId)
}
