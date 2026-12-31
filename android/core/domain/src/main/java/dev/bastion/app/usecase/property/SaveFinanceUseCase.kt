package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Finance

class SaveFinanceUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, finance: Finance) = repository.saveFinance(houseId, finance)
}
