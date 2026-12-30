package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Comparable

class AddComparableUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, comparable: Comparable) = repository.addComparable(houseId, comparable)
}
