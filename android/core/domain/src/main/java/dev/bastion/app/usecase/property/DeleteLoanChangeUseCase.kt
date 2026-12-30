package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class DeleteLoanChangeUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, changeId: String) = repository.deleteLoanChange(houseId, changeId)
}
