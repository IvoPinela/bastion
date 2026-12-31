package dev.bastion.app.ui.security

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.security.SecurityRepository
import dev.bastion.app.domain.security.Alert
import dev.bastion.app.domain.security.Device
import dev.bastion.app.domain.security.DeviceChanges
import dev.bastion.app.domain.security.Hardening
import dev.bastion.app.domain.security.NetworkStatus
import dev.bastion.app.domain.security.NewScanner
import dev.bastion.app.domain.security.Scanner
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.assess
import dev.bastion.app.usecase.security.CreateScannerUseCase
import dev.bastion.app.usecase.security.GetHardeningUseCase
import dev.bastion.app.usecase.security.GetNetworkUseCase
import dev.bastion.app.usecase.security.RevokeScannerUseCase
import dev.bastion.app.usecase.security.SetAlertAcknowledgedUseCase
import dev.bastion.app.usecase.security.SetHardeningUseCase
import dev.bastion.app.usecase.security.UpdateDeviceUseCase
import dev.bastion.feature.security.R
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface NetworkState {
    data object Loading : NetworkState
    data class Error(val message: String?) : NetworkState
    data class Ready(
        val data: SecurityData,
        val status: NetworkStatus,
        val refreshing: Boolean = false,
        val busy: Boolean = false,
    ) : NetworkState
}

/** Told once: the repository's own [text], or else the resource [res]. */
data class Notice(
    @StringRes val res: Int = 0,
    val text: String? = null,
    val undo: (() -> Unit)? = null,
)

@HiltViewModel(assistedFactory = SecurityViewModel.Factory::class)
class SecurityViewModel @AssistedInject constructor(
    private val getNetwork: GetNetworkUseCase,
    private val updateDevice: UpdateDeviceUseCase,
    private val setAcknowledged: SetAlertAcknowledgedUseCase,
    private val createScannerUseCase: CreateScannerUseCase,
    private val revokeScannerUseCase: RevokeScannerUseCase,
    private val getHardening: GetHardeningUseCase,
    private val setHardening: SetHardeningUseCase,
    @Assisted private val houseId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): SecurityViewModel
    }


    private val _state = MutableStateFlow<NetworkState>(NetworkState.Loading)
    val state: StateFlow<NetworkState> = _state.asStateFlow()

    private val _hardening = MutableStateFlow(getHardening(houseId))
    val hardening: StateFlow<Set<Hardening>> = _hardening.asStateFlow()

    private val _newScanner = MutableStateFlow<NewScanner?>(null)
    val newScanner: StateFlow<NewScanner?> = _newScanner.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    private var loading: Job? = null

    /** Also refreshes: what is shown stays on screen meanwhile. */
    fun load() {
        loading?.cancel()
        val shown = _state.value as? NetworkState.Ready
        _state.value = shown?.copy(refreshing = true) ?: NetworkState.Loading
        loading = viewModelScope.launch { fetch() }
    }

    private suspend fun fetch() {
        try {
            val data = getNetwork(houseId)
            val busy = (_state.value as? NetworkState.Ready)?.busy == true
            _state.value = NetworkState.Ready(data, assess(data, Instant.now()), busy = busy)
        } catch (e: RepositoryException) {
            val shown = _state.value as? NetworkState.Ready
            if (shown == null) {
                _state.value = NetworkState.Error(e.message)
            } else {
                _state.value = shown.copy(refreshing = false)
                _notice.value = Notice(text = e.message)
            }
        }
    }

    /** One change at a time; [done] is told once the new data is on screen. */
    private fun change(done: Notice? = null, action: suspend () -> Unit) {
        val before = _state.value as? NetworkState.Ready ?: return
        if (before.busy) return
        _state.value = before.copy(busy = true)
        viewModelScope.launch {
            try {
                action()
                loading?.cancel()
                fetch()
                if (done != null) _notice.value = done
            } catch (e: RepositoryException) {
                _notice.value = Notice(text = e.message)
            } finally {
                val now = _state.value
                if (now is NetworkState.Ready) _state.value = now.copy(busy = false)
            }
        }
    }

    fun saveDevice(device: Device, changes: DeviceChanges) {
        if (changes.isEmpty) return
        val undo = {
            val back = changes.undoneOn(device)
            change { updateDevice(houseId, device, back) }
        }
        change(Notice(R.string.security_saved, undo = undo)) {
            updateDevice(houseId, device, changes)
        }
    }

    fun setAlert(alert: Alert, acknowledged: Boolean) {
        val undo = { change { setAcknowledged(houseId, alert, !acknowledged) } }
        val res = if (acknowledged) R.string.security_alert_closed
        else R.string.security_alert_reopened
        change(Notice(res, undo = undo)) { setAcknowledged(houseId, alert, acknowledged) }
    }

    fun createScanner(name: String) {
        if (name.isBlank()) return
        change { _newScanner.value = createScannerUseCase(houseId, name) }
    }

    /** Forgets the token: it cannot be shown again. */
    fun tokenSaved() {
        _newScanner.value = null
    }

    fun revokeScanner(scanner: Scanner) = change(Notice(R.string.security_revoked_done)) {
        revokeScannerUseCase(houseId, scanner.id)
    }

    fun tick(item: Hardening, done: Boolean) {
        setHardening(houseId, item, done)
        _hardening.value = getHardening(houseId)
    }

    fun notify(@StringRes res: Int) {
        _notice.value = Notice(res)
    }

    fun noticeShown() {
        _notice.value = null
    }
}
