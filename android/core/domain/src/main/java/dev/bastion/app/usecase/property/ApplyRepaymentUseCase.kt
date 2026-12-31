package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.Plan

/** Updates the figures kept here; the repayment itself is made at the bank. */
class ApplyRepaymentUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, loan: Loan, chosen: Plan) {
        repository.saveLoan(houseId, loan.copy(capital = chosen.capital, months = chosen.months))
    }
}
