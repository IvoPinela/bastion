package dev.bastion.app.usecase.finance

import javax.inject.Inject
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.finance.Factors
import dev.bastion.app.domain.finance.ExpenseRow
import dev.bastion.app.domain.finance.Loan
import dev.bastion.app.domain.finance.NIL
import dev.bastion.app.domain.finance.PropertyData
import dev.bastion.app.domain.finance.Rental
import dev.bastion.app.domain.finance.ReportData
import dev.bastion.app.domain.finance.Valuation
import dev.bastion.app.domain.finance.balancesOf
import dev.bastion.app.domain.finance.equity
import dev.bastion.app.domain.finance.isValid
import dev.bastion.app.domain.finance.loanPlan
import dev.bastion.app.domain.finance.suggestedRental
import dev.bastion.app.domain.finance.valuate
import java.math.BigDecimal

data class ForecastData(
    val property: PropertyData,
    val loan: Loan?,
    val rental: Rental?,
    val factors: Factors,
    val condo: List<CondoWork>,
    val expenses: List<ExpenseRow>,
) {
    /** What was spent on works, VAT included. */
    val works: BigDecimal get() = expenses.fold(NIL) { sum, e -> sum + e.total }
    val valuation: Valuation get() = valuate(property, works)
    /** The saved scenario, or a start from what is recorded for the house. */
    val scenario: Rental get() = rental ?: suggestedRental(property)
}

class LoadForecastUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String) = ForecastData(
        houses.property(houseId), houses.loan(houseId), houses.rental(houseId),
        houses.factors(houseId), houses.condoWorks(houseId), houses.expenses(houseId),
    )
}

class SaveFactorsUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, factors: Factors) =
        houses.saveFactors(houseId, factors)
}

class AddCondoWorkUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, work: CondoWork) =
        houses.addCondoWork(houseId, work)
}

class DeleteCondoWorkUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, workId: String) =
        houses.deleteCondoWork(houseId, workId)
}

class SaveRentalUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    /** The price paid belongs to the house's figures; it is saved only when it changed. */
    suspend operator fun invoke(houseId: String, rental: Rental, price: BigDecimal) {
        if (!isValid(rental)) throw InvalidFiguresException()
        houses.saveRental(houseId, rental)
        val finance = houses.property(houseId).finance
        if (price.compareTo(finance.purchasePrice) != 0) {
            houses.saveFinance(houseId, finance.copy(purchasePrice = price))
        }
    }
}

class BuildReportUseCase @Inject constructor() {
    operator fun invoke(houseName: String, data: ForecastData): ReportData {
        val valuation = data.valuation
        val loan = data.loan?.takeIf { it.owes }
        val plan = loan?.let { loanPlan(it.capital, it.annualRate, it.months) }
        val rate = data.rental?.appreciationLow ?: BigDecimal("2")
        val value = valuation.value?.takeIf { it.signum() != 0 }
        return ReportData(
            houseName, data.property, data.factors, loan, plan, data.works, valuation, rate,
            value?.let { equity(it, rate, balancesOf(loan)) }.orEmpty(), data.expenses,
            data.condo,
        )
    }
}
