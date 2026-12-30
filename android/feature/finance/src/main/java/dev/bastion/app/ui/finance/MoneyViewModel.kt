package dev.bastion.app.ui.finance

import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.Certificate
import dev.bastion.app.domain.finance.Due
import dev.bastion.app.usecase.finance.AddCertificateUseCase
import dev.bastion.app.usecase.finance.AddPaymentUseCase
import dev.bastion.app.usecase.finance.ConfirmSalaryUseCase
import dev.bastion.app.usecase.finance.DeleteCertificateUseCase
import dev.bastion.app.usecase.finance.DeletePaymentUseCase
import dev.bastion.app.usecase.finance.EditMonthUseCase
import dev.bastion.app.usecase.finance.LoadMoneyUseCase
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.app.usecase.finance.SetSaveRateUseCase
import dev.bastion.app.usecase.finance.SimulateAmortiseUseCase
import dev.bastion.app.usecase.finance.SimulateEuriborRiseUseCase
import dev.bastion.app.usecase.finance.SimulateGoalUseCase
import dev.bastion.app.usecase.finance.SimulateRoomRentUseCase
import dev.bastion.app.usecase.finance.UpdateBalancesUseCase
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate

internal class MoneyViewModel(data: FinanceData, houseId: String) : LoadViewModel<MoneyOverview>(
    { LoadMoneyUseCase(data.budgets, data.houses)(houseId) },
) {
    private val editMonth = EditMonthUseCase(data.budgets)
    private val updateBalances = UpdateBalancesUseCase(data.budgets)
    private val addCertificate = AddCertificateUseCase(data.budgets)
    private val deleteCertificate = DeleteCertificateUseCase(data.budgets)
    private val setSaveRate = SetSaveRateUseCase(data.budgets)
    private val confirmSalary = ConfirmSalaryUseCase(data.budgets)
    private val addPayment = AddPaymentUseCase(data.budgets)
    private val deletePayment = DeletePaymentUseCase(data.budgets)

    val simulateGoal = SimulateGoalUseCase()
    val simulateEuribor = SimulateEuriborRiseUseCase()
    val simulateRoomRent = SimulateRoomRentUseCase()
    val simulateAmortise = SimulateAmortiseUseCase()

    fun month(budget: Budget) = act { editMonth(budget) }
    fun balances(values: Map<String, BigDecimal>) = act { updateBalances(values) }
    fun add(certificate: Certificate) = act { addCertificate(certificate) }
    fun delete(certificate: Certificate) =
        act(R.string.finance_deleted) { deleteCertificate(certificate) }
    fun saveRate(percent: Int) = act { setSaveRate(percent) }
    fun confirm(overview: MoneyOverview) = act(R.string.finance_balances_updated) {
        confirmSalary(overview.housing, LocalDate.now())
    }
    fun add(due: Due) = act { addPayment(due) }
    fun delete(due: Due) = act(R.string.finance_deleted) { deletePayment(due) }
}
