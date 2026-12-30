package dev.bastion.app.usecase.property

import dev.bastion.app.domain.property.Comparison
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.compareRepayment
import java.math.BigDecimal

/** Pure arithmetic: nothing is stored. */
class SimulateRepaymentUseCase {
    operator fun invoke(loan: Loan, amount: BigDecimal, feeRate: BigDecimal): Comparison =
        compareRepayment(
            loan.capital, loan.annualRate, loan.months, amount, feeRate, loan.insurance,
        )
}
