package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class DeleteCostUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, costId: String) = repository.deleteCost(houseId, costId)
}
