package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class DeleteLoanUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String) = repository.deleteLoan(houseId)
}
