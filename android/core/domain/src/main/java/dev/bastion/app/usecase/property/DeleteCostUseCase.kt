package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository

class DeleteCostUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, costId: String) = repository.deleteCost(houseId, costId)
}
