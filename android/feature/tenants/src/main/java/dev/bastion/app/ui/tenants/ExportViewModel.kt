package dev.bastion.app.ui.tenants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.usecase.tenants.ExportTenantsUseCase
import dev.bastion.feature.tenants.R
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ExportState(val busy: Boolean = false, val message: Int? = null,
                                val missing: Int = 0)

@HiltViewModel
internal class ExportViewModel @Inject constructor(
    private val export: ExportTenantsUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = _state.asStateFlow()

    /** [write] puts the bytes where the owner chose and says whether it worked. */
    fun save(houseId: String, houseName: String, write: (ByteArray) -> Boolean) {
        if (_state.value.busy) return
        _state.value = ExportState(busy = true)
        viewModelScope.launch {
            _state.value = try {
                val made = export(houseId, houseName)
                val saved = withContext(Dispatchers.IO) { write(made.zip) }
                ExportState(message = when {
                    !saved -> R.string.tenants_export_failed
                    made.missing > 0 -> R.string.tenants_export_missing
                    else -> R.string.tenants_export_done
                }, missing = made.missing)
            } catch (e: RepositoryException) {
                ExportState(message = R.string.tenants_export_failed)
            }
        }
    }
}
