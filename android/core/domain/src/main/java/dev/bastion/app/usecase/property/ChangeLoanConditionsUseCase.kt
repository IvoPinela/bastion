package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.applyChange
import java.math.BigDecimal
import java.time.LocalDate

/** Records the change and stores the loan under its new conditions. */
class ChangeLoanConditionsUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(
        houseId: String, loan: Loan, onDate: LocalDate, rateType: RateType, rate: BigDecimal,
        spread: BigDecimal,
    ) {
        val (after, change) = requireNotNull(applyChange(loan, onDate, rateType, rate, spread)) {
            "Invalid conditions."
        }
        repository.addLoanChange(houseId, change)
        repository.saveLoan(houseId, after)
    }
}
