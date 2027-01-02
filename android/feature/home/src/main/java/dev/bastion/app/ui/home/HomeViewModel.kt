package dev.bastion.app.ui.home

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.saved
import kotlinx.coroutines.Job
import dev.bastion.app.domain.House
import dev.bastion.app.usecase.AddSpendingUseCase
import dev.bastion.app.usecase.GetSummaryUseCase
import dev.bastion.app.usecase.Summary
import java.math.BigDecimal
import dev.bastion.app.usecase.BackupUseCase
import dev.bastion.app.usecase.GetHousesUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeState(
    val loading: Boolean = true,
    val houses: List<House> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val getHouses: GetHousesUseCase,
    private val backup: BackupUseCase,
    private val getSummary: GetSummaryUseCase,
    private val addSpending: AddSpendingUseCase,
) : ViewModel() {
    init {
        // One copy a day, made quietly when the app is opened.
        viewModelScope.launch {
            try {
                backup(auto = true)
            } catch (e: RepositoryException) {
                // The button in "Deadlines and taxes" says why.
            }
        }
    }

    private val mutable = MutableStateFlow(HomeState())
    val state = mutable.asStateFlow()

    private val mutableSummary = MutableStateFlow<Summary?>(null)
    val summary = mutableSummary.asStateFlow()

    private var summarised: String? = null
    private var summarising: Job? = null

    fun summarise(houseId: String) {
        summarising?.cancel()
        summarising = viewModelScope.launch {
            // Saved figures first, only where none of this house are shown yet.
            if (summarised != houseId) {
                val kept = saved { getSummary(houseId) }
                if (kept != null && kept != Summary()) {
                    mutableSummary.value = kept.copy(saved = true)
                    summarised = houseId
                }
            }
            mutableSummary.value = getSummary(houseId)
            summarised = houseId
        }
    }

    fun spend(houseId: String, amount: BigDecimal, what: String, category: String) {
        viewModelScope.launch {
            try {
                addSpending(amount, what, category)
                mutableSummary.value = getSummary(houseId)
            } catch (e: RepositoryException) {
                mutable.value = mutable.value.copy(error = e.message)
            }
        }
    }

    /** Called every time the screen comes back, so a new or renamed house shows at once. */
    fun load() {
        if (mutable.value.error != null) mutable.value = HomeState()
        viewModelScope.launch {
            if (mutable.value.loading) {
                val kept = saved { getHouses() }
                if (!kept.isNullOrEmpty()) mutable.value = HomeState(loading = false, houses = kept)
            }
            mutable.value = try {
                HomeState(loading = false, houses = getHouses())
            } catch (e: RepositoryException) {
                HomeState(loading = false, error = e.message)
            }
        }
    }
}
