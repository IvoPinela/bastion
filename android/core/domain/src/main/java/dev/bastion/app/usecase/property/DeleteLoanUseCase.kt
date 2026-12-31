package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository

class DeleteLoanUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String) = repository.deleteLoan(houseId)
}
