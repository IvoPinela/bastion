package dev.bastion.app.ui.property

import dev.bastion.app.data.savedThenFresh
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.Comparison
import dev.bastion.app.domain.property.Document
import dev.bastion.app.domain.property.DocumentKind
import dev.bastion.app.domain.property.Finance
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.property.Plan
import dev.bastion.app.domain.property.PostalInfo
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A failure or news to tell: the server's own [text], or else the resource [res]. */
data class Message(@StringRes val res: Int = 0, val text: String? = null)

sealed interface Dialog {
    data object EditProfile : Dialog
    data object EditFigures : Dialog
    data object AddCost : Dialog
    data object AddPayment : Dialog
    data object AddComparable : Dialog
    data object EditLoan : Dialog
    data object NewConditions : Dialog
    data object EditRental : Dialog

    /** Asked before anything is deleted or overwritten. */
    data class Confirm(
        @StringRes val title: Int,
        val text: String,
        @StringRes val button: Int,
        val action: () -> Unit,
    ) : Dialog
}

/** A file read from the phone, ready to be sent. */
class PickedFile(val name: String, val data: ByteArray)

/** The file is too large or of a kind the server refuses. */
class FileProblem(@StringRes val res: Int) : Exception()

data class PropertyState(
    val overview: PropertyOverview? = null,
    val loading: Boolean = true,
    val loadError: Message? = null,
    val busy: Boolean = false,
    val dialog: Dialog? = null,
    val dialogError: Message? = null,
    val message: Message? = null,
    val openUrl: String? = null,
    val postal: PostalInfo? = null,
    val postalError: Message? = null,
    val searchingPostal: Boolean = false,
    val comparison: Comparison? = null,
)

@HiltViewModel(assistedFactory = PropertyViewModel.Factory::class)
class PropertyViewModel @AssistedInject constructor(
    private val useCases: PropertyUseCases,
    @Assisted private val houseId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): PropertyViewModel
    }

    private val _state = MutableStateFlow(PropertyState())
    val state: StateFlow<PropertyState> = _state.asStateFlow()

    private var loading: Job? = null

    /** False while what is shown is a saved copy, which must not be edited. */
    private var current = false

    private fun blocked(): Boolean {
        if (current) return false
        _state.update { it.copy(dialog = null, message = Message(R.string.property_saved_copy)) }
        load()
        return true
    }

    init {
        load()
    }

    /** Where a postal code is, for the map; null when it cannot be known now. */
    suspend fun locate(code: String): Pair<Double, Double>? = try {
        val found = useCases.lookupPostalCode(code)
        val latitude = found.latitude
        val longitude = found.longitude
        if (latitude == null || longitude == null) null else latitude to longitude
    } catch (e: RepositoryException) {
        null
    }

    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            reload()
            _state.update { it.copy(loading = false) }
        }
    }

    /** What is already on screen stays there when a refresh fails. */
    private suspend fun reload() {
        try {
            savedThenFresh(_state.value.overview == null, { useCases.get(houseId) }) { overview, fresh ->
                current = fresh
                _state.update {
                    it.copy(overview = overview, loadError = null, comparison = null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = failure(e)
            _state.update {
                if (it.overview == null) it.copy(loadError = failure) else it.copy(message = failure)
            }
        }
    }

    private fun failure(e: Throwable): Message = when (e) {
        is RepositoryException -> Message(text = e.message)
        is FileProblem -> Message(e.res)
        else -> Message(R.string.property_failed)
    }

    /** Runs a change, then loads again: even a failed write may have changed something. */
    private fun act(@StringRes done: Int = R.string.property_saved, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, dialogError = null) }
        viewModelScope.launch {
            var failed: Message? = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = failure(e)
            } catch (e: OutOfMemoryError) {
                failed = Message(R.string.property_file_too_large)
            }
            reload()
            _state.update {
                when {
                    failed == null -> it.copy(busy = false, dialog = null, message = Message(done))
                    it.dialog != null && it.dialog !is Dialog.Confirm ->
                        it.copy(busy = false, dialogError = failed)
                    else -> it.copy(busy = false, dialog = null, message = failed)
                }
            }
        }
    }

    fun show(dialog: Dialog) {
        if (blocked()) return
        _state.update {
            it.copy(dialog = dialog, dialogError = null, postal = null, postalError = null)
        }
    }

    fun dismiss() = _state.update { it.copy(dialog = null, dialogError = null) }
    fun messageShown() = _state.update { it.copy(message = null) }
    fun urlOpened() = _state.update { it.copy(openUrl = null) }
    fun notify(@StringRes res: Int) = _state.update { it.copy(message = Message(res)) }

    fun saveProfile(profile: Profile) = act { useCases.saveProfile(houseId, profile) }

    fun lookupPostalCode(code: String) {
        if (_state.value.searchingPostal) return
        _state.update { it.copy(searchingPostal = true, postal = null, postalError = null) }
        viewModelScope.launch {
            try {
                val found = useCases.lookupPostalCode(code)
                _state.update { it.copy(postal = found) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(postalError = failure(e)) }
            } finally {
                _state.update { it.copy(searchingPostal = false) }
            }
        }
    }

    fun saveFinance(finance: Finance) = act { useCases.saveFinance(houseId, finance) }
    fun addCost(cost: FixedCost) = act { useCases.addCost(houseId, cost) }
    fun addPayment(payment: Payment) = act { useCases.addPayment(houseId, payment) }
    fun addComparable(comparable: Comparable) = act { useCases.addComparable(houseId, comparable) }

    private fun confirm(
        @StringRes title: Int, text: String, @StringRes button: Int, action: () -> Unit,
    ) = show(Dialog.Confirm(title, text, button, action))

    private fun confirmDelete(text: String, action: suspend () -> Unit) =
        confirm(R.string.property_delete_title, text, R.string.property_delete) {
            act(R.string.property_deleted, action)
        }

    fun deleteCost(id: String, label: String) =
        confirmDelete(label) { useCases.deleteCost(houseId, id) }

    fun deletePayment(id: String, label: String) =
        confirmDelete(label) { useCases.deletePayment(houseId, id) }

    fun deleteComparable(id: String, label: String) =
        confirmDelete(label) { useCases.deleteComparable(houseId, id) }

    fun deleteDocument(document: Document, label: String) =
        confirmDelete(label) { useCases.deleteDocument(houseId, document.id) }

    fun deleteLoan(text: String) = confirmDelete(text) { useCases.deleteLoan(houseId) }

    fun deleteChange(id: String, text: String) =
        confirmDelete(text) { useCases.deleteChange(houseId, id) }

    fun upload(kind: DocumentKind, read: () -> PickedFile) {
        if (blocked()) return
        act(R.string.property_uploaded) {
            val file = withContext(Dispatchers.IO) { read() }
            useCases.uploadDocument(houseId, kind, file.name, file.data)
        }
    }

    fun openDocument(document: Document) {
        viewModelScope.launch {
            try {
                val url = useCases.openDocument(houseId, document.id)
                _state.update {
                    if (url == null) it.copy(message = Message(R.string.property_demo_no_open))
                    else it.copy(openUrl = url)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = failure(e)) }
            }
        }
    }

    fun saveLoan(loan: Loan) = act { useCases.saveLoan(houseId, loan) }

    fun changeConditions(
        loan: Loan, onDate: LocalDate, rateType: RateType, rate: BigDecimal, spread: BigDecimal,
    ) = act { useCases.changeConditions(houseId, loan, onDate, rateType, rate, spread) }

    fun simulate(loan: Loan, amount: BigDecimal, feeRate: BigDecimal) {
        val comparison = try {
            useCases.simulateRepayment(loan, amount, feeRate)
        } catch (e: IllegalArgumentException) {
            notify(R.string.property_failed)
            return
        }
        _state.update { it.copy(comparison = comparison) }
    }

    fun clearComparison() = _state.update { it.copy(comparison = null) }

    fun applyRepayment(loan: Loan, chosen: Plan, text: String, @StringRes button: Int) =
        confirm(button, text, button) {
            act(R.string.property_loan_updated) {
                useCases.applyRepayment(houseId, loan, chosen)
            }
        }

    fun saveRental(rental: Rental, price: BigDecimal, finance: Finance) =
        act { useCases.saveRental(houseId, rental, price, finance) }
}
