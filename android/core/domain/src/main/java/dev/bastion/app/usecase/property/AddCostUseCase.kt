package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.FixedCost

class AddCostUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, cost: FixedCost) = repository.addCost(houseId, cost)
}
