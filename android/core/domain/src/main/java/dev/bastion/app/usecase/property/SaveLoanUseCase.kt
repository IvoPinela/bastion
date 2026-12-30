package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.checkedLoan

class SaveLoanUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, loan: Loan) {
        repository.saveLoan(houseId, requireNotNull(checkedLoan(loan)) { "Invalid loan." })
    }
}
