package dev.bastion.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.savedThenFresh
import dev.bastion.app.domain.DueAlert
import dev.bastion.app.domain.TaxSummary
import dev.bastion.app.usecase.AddReminderUseCase
import dev.bastion.app.usecase.BackupUseCase
import dev.bastion.app.usecase.CloseReminderUseCase
import dev.bastion.app.usecase.GetDueAlertsUseCase
import dev.bastion.app.usecase.GetTaxSummaryUseCase
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AgendaState(
    val loading: Boolean = true,
    val alerts: List<DueAlert> = emptyList(),
    val tax: TaxSummary? = null,
    val year: Int = LocalDate.now().let { if (it.monthValue <= 6) it.year - 1 else it.year },
    val error: String? = null,
    val copied: String? = null,
    val invalid: Boolean = false,
)

@HiltViewModel
class AgendaViewModel @Inject constructor(
    private val getAlerts: GetDueAlertsUseCase,
    private val addReminder: AddReminderUseCase,
    private val closeReminder: CloseReminderUseCase,
    private val getTax: GetTaxSummaryUseCase,
    private val backup: BackupUseCase,
) : ViewModel() {
    private val mutable = MutableStateFlow(AgendaState())
    val state = mutable.asStateFlow()

    fun load(houseId: String) = run { refresh(houseId) }

    fun year(houseId: String, year: Int) {
        mutable.update { it.copy(year = year) }
        load(houseId)
    }

    fun add(houseId: String, title: String, date: String, every: Int, onDone: () -> Unit) = run {
        val saved = addReminder(houseId, title, date, every)
        mutable.update { it.copy(invalid = !saved) }
        if (saved) {
            onDone()
            refresh(houseId)
        }
    }

    fun done(houseId: String, id: String) = run {
        closeReminder.done(houseId, id)
        refresh(houseId)
    }

    fun delete(houseId: String, id: String) = run {
        closeReminder.delete(houseId, id)
        refresh(houseId)
    }

    fun copy() = run {
        val file = backup()
        mutable.update { it.copy(copied = file) }
    }

    private suspend fun refresh(houseId: String) {
        val year = mutable.value.year
        savedThenFresh(
            nothingShown = mutable.value.loading,
            load = { getAlerts(houseId) to getTax(houseId, year) },
        ) { (alerts, tax), _ ->
            mutable.update { it.copy(loading = false, alerts = alerts, tax = tax, error = null) }
        }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: RepositoryException) {
                mutable.update { it.copy(loading = false, error = e.message) }
            }
        }
    }
}
