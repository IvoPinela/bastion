package dev.bastion.app.ui.tenants

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.House
import dev.bastion.app.domain.Person
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.usecase.GetHousesUseCase
import dev.bastion.app.usecase.tenants.DeleteTenantUseCase
import dev.bastion.app.usecase.tenants.GetEventsUseCase
import dev.bastion.app.usecase.tenants.GetPeopleUseCase
import dev.bastion.app.usecase.tenants.GetTenantsUseCase
import dev.bastion.app.usecase.tenants.SaveTenantUseCase
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TenantsState {
    data object Loading : TenantsState

    /** A null message means there is nothing readable to show from the failure. */
    data class Error(val message: String?) : TenantsState

    data class Content(
        val houses: List<House>,
        val house: House?,
        val tenants: List<Tenant> = emptyList(),
        val people: List<Person> = emptyList(),
        val events: List<TenantEvent> = emptyList(),
        val refreshing: Boolean = false,
    ) : TenantsState
}

/** The open add/edit form. A null tenant means a new one. */
data class TenantForm(
    val tenant: Tenant?,
    val houseId: String,
    val saving: Boolean = false,
    val failed: Boolean = false,
    val error: String? = null,
)

/** A failure to tell once, while the content stays on screen. */
data class Notice(val message: String?)

@HiltViewModel
class TenantsViewModel @Inject constructor(
    private val getHouses: GetHousesUseCase,
    private val getTenants: GetTenantsUseCase,
    private val getPeople: GetPeopleUseCase,
    private val getEvents: GetEventsUseCase,
    private val saveTenant: SaveTenantUseCase,
    private val deleteTenant: DeleteTenantUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow<TenantsState>(TenantsState.Loading)
    val state: StateFlow<TenantsState> = _state.asStateFlow()

    private val _form = MutableStateFlow<TenantForm?>(null)
    val form: StateFlow<TenantForm?> = _form.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    private var loading: Job? = null

    /** Loads the given house, or the first one when there is none yet. */
    fun load(houseId: String?) {
        loading?.cancel()
        val previous = (_state.value as? TenantsState.Content)
            ?.takeIf { houseId == null || it.house?.id == houseId }
        _state.value = previous?.copy(refreshing = true) ?: TenantsState.Loading
        loading = viewModelScope.launch {
            try {
                val houses = getHouses()
                val house = houses.firstOrNull { it.id == houseId } ?: houses.firstOrNull()
                _state.value = if (house == null) {
                    TenantsState.Content(houses, null)
                } else {
                    TenantsState.Content(
                        houses = houses,
                        house = house,
                        tenants = getTenants(house.id),
                        people = getPeople(house.id),
                        events = getEvents(house.id),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? RepositoryException)?.message
                if (previous == null) {
                    _state.value = TenantsState.Error(message)
                } else {
                    _state.value = previous.copy(refreshing = false)
                    _notice.value = Notice(message)
                }
            }
        }
    }

    fun openForm(tenant: Tenant?) {
        val house = (_state.value as? TenantsState.Content)?.house ?: return
        _form.value = TenantForm(tenant, house.id)
    }

    fun closeForm() {
        if (_form.value?.saving != true) _form.value = null
    }

    fun save(tenant: Tenant) {
        val open = _form.value ?: return
        if (open.saving) return
        _form.value = open.copy(saving = true, failed = false, error = null)
        viewModelScope.launch {
            try {
                saveTenant(open.houseId, tenant)
                _form.value = null
                load(open.houseId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update {
                    it?.copy(saving = false, failed = true,
                        error = (e as? RepositoryException)?.message)
                }
            }
        }
    }

    fun delete(tenantId: String) {
        val houseId = (_state.value as? TenantsState.Content)?.house?.id ?: return
        viewModelScope.launch {
            try {
                deleteTenant(houseId, tenantId)
                load(houseId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = Notice((e as? RepositoryException)?.message)
            }
        }
    }

    fun noticeShown() {
        _notice.value = null
    }
}
