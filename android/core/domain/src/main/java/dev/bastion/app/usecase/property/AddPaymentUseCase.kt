package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Payment

class AddPaymentUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, payment: Payment) = repository.addPayment(houseId, payment)
}
