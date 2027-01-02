package dev.bastion.app.usecase.finance

import javax.inject.Inject
import dev.bastion.app.domain.finance.Limit
import dev.bastion.app.domain.finance.Investment
import dev.bastion.app.domain.finance.Movement
import dev.bastion.app.domain.finance.NIL
import dev.bastion.app.domain.finance.addMovements
import dev.bastion.app.domain.finance.readStatement
import dev.bastion.app.domain.finance.valuate
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.domain.finance.ACCOUNT_KINDS
import dev.bastion.app.domain.finance.Account
import dev.bastion.app.domain.finance.AmortiseChoice
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.BudgetChangedException
import dev.bastion.app.domain.finance.Certificate
import dev.bastion.app.domain.finance.Due
import dev.bastion.app.domain.finance.Housing
import dev.bastion.app.domain.finance.Loan
import dev.bastion.app.domain.finance.amortiseOrSave
import dev.bastion.app.domain.finance.confirmSalary
import dev.bastion.app.domain.finance.euriborUp
import dev.bastion.app.domain.finance.housingOf
import dev.bastion.app.domain.finance.isValid
import dev.bastion.app.domain.finance.monthPlan
import dev.bastion.app.domain.finance.monthsToGoal
import dev.bastion.app.domain.finance.proposeSplit
import dev.bastion.app.domain.finance.roomRent
import java.math.BigDecimal
import java.time.LocalDate

/** The figures were out of bounds, or a text looked like an account number. */
class InvalidFiguresException : Exception()

/** [base] as in [BudgetRepository.update]: given when figures are replaced. */
private suspend fun BudgetRepository.save(
    base: Long? = null,
    change: (Budget) -> Budget,
): Budget = update(base) {
    change(it).also { new -> if (new != it && !isValid(new)) throw InvalidFiguresException() }
}

/** For a change to one line: it must still be there as the person saw it. */
private fun <T> List<T>.holding(item: T): List<T> =
    also { if (item !in it) throw BudgetChangedException() }

data class MoneyOverview(
    val budget: Budget,
    val housing: Housing,
    val loan: Loan?,
    /** The estimate of the house less what is owed on it; null without an estimate. */
    val equity: BigDecimal? = null,
)

class LoadMoneyUseCase @Inject constructor(private val budgets: BudgetRepository,
                       private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String): MoneyOverview {
        val loan = houses.loan(houseId)
        val property = houses.property(houseId)
        val works = houses.expenses(houseId).fold(NIL) { sum, e -> sum + e.total }
        val equity = valuate(property, works).value?.takeIf { it.signum() != 0 }
            ?.let { it - (loan?.capital ?: NIL) }
        return MoneyOverview(budgets.budget(), housingOf(property.costs, loan),
            loan?.takeIf { it.owes }, equity)
    }
}

class EditMonthUseCase @Inject constructor(private val budgets: BudgetRepository) {
    /** Only the figures of the month change; accounts, certificates and dates stay. */
    suspend operator fun invoke(new: Budget) = budgets.save(new.version) {
        new.copy(saveRate = it.saveRate, confirmed = it.confirmed, accounts = it.accounts,
            certificates = it.certificates, payments = it.payments,
            investments = it.investments, movements = it.movements, history = it.history,
            limits = it.limits, applied = it.applied)
    }
}

class UpdateBalancesUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(balances: Map<String, BigDecimal>, base: Long) = budgets.save(base) {
        it.copy(accounts = ACCOUNT_KINDS.map { kind -> Account(kind, balances[kind] ?: BigDecimal.ZERO) })
    }
}

class AddCertificateUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(certificate: Certificate) = budgets.save {
        it.copy(certificates = it.certificates + certificate)
    }
}

class DeleteCertificateUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(certificate: Certificate) = budgets.save {
        it.copy(certificates = it.certificates.holding(certificate) - certificate)
    }
}

class SetSaveRateUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(percent: Int) = budgets.save { it.copy(saveRate = percent) }
}

class ConfirmSalaryUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(housing: Housing, today: LocalDate, base: Long) = budgets.save(base) {
        val plan = monthPlan(it, housing, today.monthValue)
        confirmSalary(it, plan, proposeSplit(plan, it.saveRate), today)
    }
}

class AddPaymentUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(due: Due) = budgets.save { it.copy(payments = it.payments + due) }
}

class DeletePaymentUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(due: Due) = budgets.save { it.copy(payments = it.payments.holding(due) - due) }
}

class SimulateGoalUseCase @Inject constructor() {
    operator fun invoke(goal: BigDecimal, saved: BigDecimal, monthly: BigDecimal): Int? =
        monthsToGoal(goal, saved, monthly)
}

class SimulateEuriborRiseUseCase @Inject constructor() {
    operator fun invoke(loan: Loan, points: BigDecimal): BigDecimal =
        euriborUp(loan.capital, loan.annualRate, loan.months, points)
}

class SimulateRoomRentUseCase @Inject constructor() {
    operator fun invoke(rent: BigDecimal, taxRate: BigDecimal, extra: BigDecimal): BigDecimal =
        roomRent(rent, taxRate, extra)
}

class SimulateAmortiseUseCase @Inject constructor() {
    operator fun invoke(loan: Loan, amount: BigDecimal, savingsRate: BigDecimal,
                        on: LocalDate): AmortiseChoice =
        amortiseOrSave(loan.capital, loan.annualRate, loan.months, loan.rateType, amount,
            savingsRate, on)
}

class SaveInvestmentUseCase @Inject constructor(private val budgets: BudgetRepository) {
    /** [old] is the one being changed, null for a new one. */
    suspend operator fun invoke(old: Investment?, new: Investment) = budgets.save {
        val rows = it.investments.toMutableList()
        if (old == null) rows.add(new) else rows[it.investments.holding(old).indexOf(old)] = new
        it.copy(investments = rows)
    }
}

class DeleteInvestmentUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(item: Investment) = budgets.save {
        it.copy(investments = it.investments.holding(item) - item)
    }
}

class ImportStatementUseCase @Inject constructor(private val budgets: BudgetRepository) {
    /** How many payments were added; null when the text holds none. */
    suspend operator fun invoke(text: String): Int? {
        val found = readStatement(text)
        if (found.isEmpty()) return null
        var added = 0
        budgets.save { budget -> addMovements(budget, found).also { added = it.second }.first }
        return added
    }
}

class ChangeMovementUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend fun category(item: Movement, category: String) = budgets.save {
        val rows = it.movements.holding(item).toMutableList()
        rows[rows.indexOf(item)] = item.copy(category = category)
        it.copy(movements = rows)
    }

    suspend fun delete(item: Movement) = budgets.save {
        it.copy(movements = it.movements.holding(item) - item)
    }
}

class SaveLimitsUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(limits: List<Limit>, base: Long) =
        budgets.save(base) { it.copy(limits = limits) }
}

class ReadStatementImageUseCase @Inject constructor(private val budgets: BudgetRepository) {
    suspend operator fun invoke(image: ByteArray): String? = budgets.readImage(image)
}
