package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Finance

class SaveFinanceUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, finance: Finance) = repository.saveFinance(houseId, finance)
}
