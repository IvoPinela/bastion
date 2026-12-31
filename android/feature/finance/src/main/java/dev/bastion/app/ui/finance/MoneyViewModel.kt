package dev.bastion.app.ui.finance

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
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

@HiltViewModel(assistedFactory = MoneyViewModel.Factory::class)
internal class MoneyViewModel @AssistedInject constructor(
    loadMoney: LoadMoneyUseCase,
    private val editMonth: EditMonthUseCase,
    private val updateBalances: UpdateBalancesUseCase,
    private val addCertificate: AddCertificateUseCase,
    private val deleteCertificate: DeleteCertificateUseCase,
    private val setSaveRate: SetSaveRateUseCase,
    private val confirmSalary: ConfirmSalaryUseCase,
    private val addPayment: AddPaymentUseCase,
    private val deletePayment: DeletePaymentUseCase,
    val simulateGoal: SimulateGoalUseCase,
    val simulateEuribor: SimulateEuriborRiseUseCase,
    val simulateRoomRent: SimulateRoomRentUseCase,
    val simulateAmortise: SimulateAmortiseUseCase,
    @Assisted houseId: String,
) : LoadViewModel<MoneyOverview>(
    { loadMoney(houseId) },
) {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): MoneyViewModel
    }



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
