package dev.bastion.app.ui.home

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.House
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

    /** Called every time the screen comes back, so a new or renamed house shows at once. */
    fun load() {
        if (mutable.value.error != null) mutable.value = HomeState()
        viewModelScope.launch {
            mutable.value = try {
                HomeState(loading = false, houses = getHouses())
            } catch (e: RepositoryException) {
                HomeState(loading = false, error = e.message)
            }
        }
    }
}
