package dev.bastion.app.usecase

import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.domain.DueAlert
import dev.bastion.app.domain.finance.addExpense
import dev.bastion.app.domain.finance.monthPlan
import dev.bastion.app.domain.finance.spending
import dev.bastion.app.usecase.finance.LoadMoneyUseCase
import dev.bastion.app.usecase.security.GetNetworkUseCase
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** What matters today. A null or empty part could not be read or is not filled in. */
data class Summary(
    val left: BigDecimal? = null,
    val spent: BigDecimal? = null,
    val due: List<DueAlert> = emptyList(),
    val alerts: Int? = null,
)

class GetSummaryUseCase @Inject constructor(
    private val money: LoadMoneyUseCase,
    private val agenda: GetDueAlertsUseCase,
    private val network: GetNetworkUseCase,
) {
    suspend operator fun invoke(houseId: String): Summary {
        val today = LocalDate.now()
        // One part failing must not hide the others.
        val overview = orNull { money(houseId) }
        val budget = overview?.budget
        return Summary(
            left = overview?.takeIf { it.budget.salary.signum() > 0 }
                ?.let { monthPlan(it.budget, it.housing, today.monthValue).left },
            spent = budget?.let {
                spending(it, YearMonth.from(today).toString())
                    .fold(BigDecimal.ZERO) { sum, row -> sum + row.second }
            },
            due = orNull { agenda(houseId) }.orEmpty().sortedBy { it.due }.take(3),
            alerts = orNull { network(houseId).alerts.size },
        )
    }

    private suspend fun <T> orNull(read: suspend () -> T): T? = try {
        read()
    } catch (e: RepositoryException) {
        null
    }
}

class AddSpendingUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(amount: BigDecimal, description: String, category: String) =
        budgets.update { addExpense(it, LocalDate.now(), amount, description, category) }
}
