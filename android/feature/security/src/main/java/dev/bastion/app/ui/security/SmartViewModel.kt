package dev.bastion.app.ui.security

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.security.SecurityRepository
import dev.bastion.app.domain.security.SmartDevice
import dev.bastion.app.domain.security.SmartHome
import dev.bastion.app.usecase.security.GetSmartHomeUseCase
import dev.bastion.app.usecase.security.SwitchSmartDeviceUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SmartState {
    data object Loading : SmartState
    data class Error(val message: String?) : SmartState
    data class Ready(
        val home: SmartHome,
        val refreshing: Boolean = false,
        /** The entity being switched. */
        val switching: String? = null,
    ) : SmartState
}

@HiltViewModel(assistedFactory = SmartViewModel.Factory::class)
class SmartViewModel @AssistedInject constructor(
    private val getSmartHome: GetSmartHomeUseCase,
    private val switchDevice: SwitchSmartDeviceUseCase,
    @Assisted private val houseId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): SmartViewModel
    }


    private val _state = MutableStateFlow<SmartState>(SmartState.Loading)
    val state: StateFlow<SmartState> = _state.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    private var loading: Job? = null

    fun load() {
        loading?.cancel()
        val shown = _state.value as? SmartState.Ready
        _state.value = shown?.copy(refreshing = true) ?: SmartState.Loading
        loading = viewModelScope.launch { fetch() }
    }

    private suspend fun fetch() {
        try {
            _state.value = SmartState.Ready(getSmartHome(houseId))
        } catch (e: RepositoryException) {
            // Old states could mislead: better none than wrong ones.
            _state.value = SmartState.Error(e.message)
        }
    }

    fun switch(device: SmartDevice, on: Boolean) {
        val before = _state.value as? SmartState.Ready ?: return
        if (before.switching != null) return
        loading?.cancel()
        _state.value = before.copy(switching = device.entityId, refreshing = false)
        viewModelScope.launch {
            try {
                switchDevice(houseId, device, on)
            } catch (e: RepositoryException) {
                _notice.value = Notice(text = e.message)
            }
            // Read again, so that what is shown is what is true.
            fetch()
        }
    }

    fun noticeShown() {
        _notice.value = null
    }
}
