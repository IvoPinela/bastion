package dev.bastion.app.ui.finance

import dev.bastion.app.usecase.finance.BackgroundStatementUseCase
import dev.bastion.app.data.statement.StatementReading
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope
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
import dev.bastion.app.domain.finance.Limit
import dev.bastion.app.usecase.finance.SaveLimitsUseCase
import dev.bastion.app.domain.finance.Investment
import dev.bastion.app.domain.finance.Movement
import dev.bastion.app.usecase.finance.ChangeMovementUseCase
import dev.bastion.app.usecase.finance.DeleteInvestmentUseCase
import dev.bastion.app.usecase.finance.ImportStatementUseCase
import dev.bastion.app.usecase.finance.SaveInvestmentUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    private val saveInvestment: SaveInvestmentUseCase,
    private val deleteInvestment: DeleteInvestmentUseCase,
    private val importStatement: ImportStatementUseCase,
    private val changeMovement: ChangeMovementUseCase,
    private val saveLimits: SaveLimitsUseCase,
    private val statement: BackgroundStatementUseCase,
    @Assisted houseId: String,
) : LoadViewModel<MoneyOverview>(
    { loadMoney(houseId) },
) {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): MoneyViewModel
    }



    private val mutableImported = MutableStateFlow<Int?>(null)
    /** Payments added by the last statement; -1 when it held none. */
    val imported: StateFlow<Int?> = mutableImported.asStateFlow()

    private val demo = MutableStateFlow(false)

    /** The screenshot being read, or what was read on it, kept outside this screen. */
    val image: StateFlow<ImageReading> = combine(statement.reading, demo) { reading, noServer ->
        ImageReading(
            busy = reading == StatementReading.Reading,
            text = (reading as? StatementReading.Ready)?.text,
            demo = noServer,
            problem = (reading as? StatementReading.Failed)?.message,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ImageReading())

    fun screenshot(data: ByteArray) {
        demo.value = !statement.start(data)
    }

    fun discardScreenshot() = statement.done()

    fun import(text: String) = act {
        val added = importStatement(text)
        mutableImported.value = added ?: -1
        // Kept while nothing could be read from it, so that it can be corrected.
        if (added != null) statement.done()
    }
    fun invest(old: Investment?, new: Investment) = act { saveInvestment(old, new) }
    fun delete(item: Investment) = act(R.string.finance_deleted) { deleteInvestment(item) }
    fun category(item: Movement, category: String) = act { changeMovement.category(item, category) }
    fun delete(item: Movement) = act(R.string.finance_deleted) { changeMovement.delete(item) }

    fun limits(values: List<Limit>, base: Long) = act { saveLimits(values, base) }

    fun month(budget: Budget) = act { editMonth(budget) }
    fun balances(values: Map<String, BigDecimal>, base: Long) = act { updateBalances(values, base) }
    fun add(certificate: Certificate) = act { addCertificate(certificate) }
    fun delete(certificate: Certificate) =
        act(R.string.finance_deleted) { deleteCertificate(certificate) }
    fun saveRate(percent: Int) = act { setSaveRate(percent) }
    fun confirm(overview: MoneyOverview) = act(R.string.finance_balances_updated) {
        confirmSalary(overview.housing, LocalDate.now(), overview.budget.version)
    }
    fun add(due: Due) = act { addPayment(due) }
    fun delete(due: Due) = act(R.string.finance_deleted) { deletePayment(due) }
}

internal data class ImageReading(
    val busy: Boolean = false,
    val text: String? = null,
    val demo: Boolean = false,
    val problem: String? = null,
)
