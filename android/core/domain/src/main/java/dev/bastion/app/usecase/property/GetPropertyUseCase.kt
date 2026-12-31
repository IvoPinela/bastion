package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.InvestmentEstimate
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.LoanChange
import dev.bastion.app.domain.property.Plan
import dev.bastion.app.domain.property.Property
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.domain.property.Valuation
import dev.bastion.app.domain.property.estimateInvestment
import dev.bastion.app.domain.property.plan
import dev.bastion.app.domain.property.suggestedRental
import dev.bastion.app.domain.property.valuate
import java.math.BigDecimal
import java.time.LocalDate

/** Everything the property screen shows. */
data class PropertyOverview(
    val property: Property,
    val works: BigDecimal,
    val valuation: Valuation,
    val loan: Loan?,
    /** The loan from today; null without a loan or once it is paid off. */
    val plan: Plan?,
    /** Newest first. */
    val changes: List<LoanChange>,
    /** The saved renting figures, or a suggestion from what is already recorded. */
    val rental: Rental,
    val investment: InvestmentEstimate?,
)

class GetPropertyUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(
        houseId: String, today: LocalDate = LocalDate.now(),
    ): PropertyOverview {
        val property = repository.property(houseId)
        val works = repository.worksSpent(houseId)
        val loan = repository.loan(houseId)
        val rental = repository.rental(houseId) ?: suggestedRental(property)
        return PropertyOverview(
            property = property,
            works = works,
            valuation = valuate(
                property.finance, property.payments.map { it.amount }, property.comparables, works,
            ),
            loan = loan,
            plan = loan?.takeIf { it.capital.signum() > 0 }
                ?.let { plan(it.capital, it.annualRate, it.months) },
            changes = repository.loanChanges(houseId).sortedByDescending { it.onDate },
            rental = rental,
            investment = estimateInvestment(property, works, loan, rental, today),
        )
    }
}
