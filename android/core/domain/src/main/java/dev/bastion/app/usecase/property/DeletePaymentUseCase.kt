package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class DeletePaymentUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, paymentId: String) = repository.deletePayment(houseId, paymentId)
}
