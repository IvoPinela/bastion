package dev.bastion.app.ui.detail

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.Person
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.usecase.tenants.AddEventUseCase
import dev.bastion.app.usecase.tenants.AddPersonUseCase
import dev.bastion.app.usecase.tenants.DeleteEventUseCase
import dev.bastion.app.usecase.tenants.DeletePersonUseCase
import dev.bastion.app.usecase.tenants.GetTenantRecordUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DetailState {
    data object Loading : DetailState

    /** A null message means that the tenant no longer exists. */
    data class Error(val message: String?) : DetailState

    data class Content(
        val tenant: Tenant,
        val people: List<Person>,
        /** Only this tenant's events, newest first. */
        val events: List<TenantEvent>,
        val busy: Boolean = false,
        val actionError: String? = null,
        /** Grows after each change that was accepted, so that an open form can close. */
        val completed: Int = 0,
    ) : DetailState
}

@HiltViewModel(assistedFactory = TenantDetailViewModel.Factory::class)
class TenantDetailViewModel @AssistedInject constructor(
    private val getRecord: GetTenantRecordUseCase,
    private val addPersonUseCase: AddPersonUseCase,
    private val deletePersonUseCase: DeletePersonUseCase,
    private val addEventUseCase: AddEventUseCase,
    private val deleteEventUseCase: DeleteEventUseCase,
    @Assisted("houseId") private val houseId: String,
    @Assisted("tenantId") private val tenantId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(@Assisted("houseId") houseId: String,
                   @Assisted("tenantId") tenantId: String): TenantDetailViewModel
    }

    private val mutable = MutableStateFlow<DetailState>(DetailState.Loading)
    val state: StateFlow<DetailState> = mutable.asStateFlow()

    init {
        load()
    }

    fun load() {
        mutable.value = DetailState.Loading
        viewModelScope.launch {
            mutable.value = try {
                fetch() ?: DetailState.Error(null)
            } catch (e: RepositoryException) {
                DetailState.Error(e.message)
            }
        }
    }

    fun addPerson(person: Person) = change { addPersonUseCase(houseId, person) }

    fun deletePerson(id: String) = change { deletePersonUseCase(houseId, id) }

    fun addEvent(event: TenantEvent) = change { addEventUseCase(houseId, event) }

    fun deleteEvent(id: String) = change { deleteEventUseCase(houseId, id) }

    fun clearError() = mutable.update {
        if (it is DetailState.Content) it.copy(actionError = null) else it
    }

    private suspend fun fetch(): DetailState.Content? {
        val record = getRecord(houseId, tenantId) ?: return null
        return DetailState.Content(record.tenant, record.people, record.events)
    }

    private fun change(action: suspend () -> Unit) {
        val before = mutable.value as? DetailState.Content ?: return
        if (before.busy) return
        mutable.value = before.copy(busy = true, actionError = null)
        viewModelScope.launch {
            try {
                action()
            } catch (e: RepositoryException) {
                mutable.value = before.copy(actionError = e.message)
                return@launch
            }
            // The change is saved: a failed reload must not invite saving it twice.
            val done = before.completed + 1
            mutable.value = try {
                fetch()?.copy(completed = done) ?: DetailState.Error(null)
            } catch (e: RepositoryException) {
                before.copy(actionError = e.message, completed = done)
            }
        }
    }
}
