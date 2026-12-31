package dev.bastion.app.ui.calendar

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.Gap
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.colours
import dev.bastion.app.domain.gaps
import dev.bastion.app.domain.tenantOn
import dev.bastion.app.usecase.tenants.GetTenantsUseCase
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What one day of the home was. */
sealed interface Day {
    data class Rented(val tenant: Tenant) : Day
    data object Empty : Day

    /** Before the first tenant or after today. */
    data object Outside : Day
}

/** Everything the calendar is drawn from. [tenants] is never empty here, except when new. */
data class CalendarData(val tenants: List<Tenant>, val today: LocalDate) {
    /** Oldest first, the order of the legend. */
    val byStart: List<Tenant> = tenants.sortedBy { it.start }
    val tints: Map<String, Long> = colours(tenants)
    val breaks: List<Gap> = gaps(tenants, today)
    val first: LocalDate = byStart.firstOrNull()?.start ?: today
    val lastMonth: YearMonth = YearMonth.from(today)
    val firstMonth: YearMonth = minOf(YearMonth.from(first), lastMonth)
    val emptyDaysInTotal: Int = breaks.sumOf { it.days }

    fun clamp(month: YearMonth): YearMonth = month.coerceIn(firstMonth, lastMonth)

    fun day(date: LocalDate): Day {
        val tenant = tenantOn(tenants, date, today)
        return when {
            tenant != null -> Day.Rented(tenant)
            date >= first && date <= today -> Day.Empty
            else -> Day.Outside
        }
    }

    /** Everyone who had the home on a day: two on a changeover day. */
    fun allOn(date: LocalDate): List<Tenant> =
        byStart.filter { date >= it.start && date <= (it.end ?: today) }

    /** Rented and empty days of a month, counting from the first tenant until today. */
    fun count(month: YearMonth): Pair<Int, Int> {
        var rented = 0
        var empty = 0
        for (number in 1..month.lengthOfMonth()) {
            val date = month.atDay(number)
            if (date < first || date > today) continue
            if (day(date) is Day.Rented) rented++ else empty++
        }
        return rented to empty
    }

    fun emptyDaysIn(year: Int): Int = breaks.sumOf { gap ->
        val start = maxOf(gap.first, LocalDate.of(year, 1, 1))
        val end = minOf(gap.last, LocalDate.of(year, 12, 31))
        if (start > end) 0 else Gap(start, end).days
    }

    /** The empty days at the latest rent, or null when there is nothing to tell. */
    fun rentNotReceived(): BigDecimal? {
        val rent = byStart.lastOrNull()?.rent ?: return null
        if (emptyDaysInTotal == 0 || rent.signum() == 0) return null
        return (rent * 12.toBigDecimal() * emptyDaysInTotal.toBigDecimal())
            .divide(365.toBigDecimal(), 2, RoundingMode.HALF_UP)
    }
}

sealed interface CalendarUiState {
    data object Loading : CalendarUiState
    data class Error(val message: String) : CalendarUiState
    data class Ready(val data: CalendarData, val month: YearMonth, val picked: LocalDate? = null) :
        CalendarUiState
}

@HiltViewModel(assistedFactory = CalendarViewModel.Factory::class)
class CalendarViewModel @AssistedInject constructor(
    private val getTenants: GetTenantsUseCase,
    @Assisted private val houseId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): CalendarViewModel
    }


    private val _state = MutableStateFlow<CalendarUiState>(CalendarUiState.Loading)
    val state: StateFlow<CalendarUiState> = _state.asStateFlow()

    private var loading: Job? = null

    /** Also refreshes: what is shown stays on screen while the new list comes. */
    fun load() {
        loading?.cancel()
        if (_state.value !is CalendarUiState.Ready) _state.value = CalendarUiState.Loading
        loading = viewModelScope.launch {
            try {
                val data = CalendarData(getTenants(houseId), LocalDate.now())
                _state.update { old ->
                    val ready = old as? CalendarUiState.Ready
                    CalendarUiState.Ready(
                        data, data.clamp(ready?.month ?: data.lastMonth), ready?.picked)
                }
            } catch (e: RepositoryException) {
                _state.value = CalendarUiState.Error(e.message.orEmpty())
            }
        }
    }

    fun show(month: YearMonth) = _state.update { old ->
        if (old !is CalendarUiState.Ready) return@update old
        val wanted = old.data.clamp(month)
        if (wanted == old.month) old else old.copy(month = wanted, picked = null)
    }

    fun step(months: Long) {
        val ready = _state.value as? CalendarUiState.Ready ?: return
        show(ready.month.plusMonths(months))
    }

    fun pick(date: LocalDate) = _state.update { old ->
        if (old is CalendarUiState.Ready) old.copy(picked = date) else old
    }
}
