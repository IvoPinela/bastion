package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.checkedLoan

class SaveLoanUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, loan: Loan) {
        repository.saveLoan(houseId, requireNotNull(checkedLoan(loan)) { "Invalid loan." })
    }
}
