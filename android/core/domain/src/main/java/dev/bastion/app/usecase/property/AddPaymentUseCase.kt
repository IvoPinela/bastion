package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Payment

class AddPaymentUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, payment: Payment) = repository.addPayment(houseId, payment)
}
