package dev.bastion.app.ui.works

import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.PostalInfo
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.usecase.property.AddCostUseCase
import dev.bastion.app.usecase.property.LookupPostalCodeUseCase
import dev.bastion.app.usecase.property.SaveProfileUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.savedThenFresh
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.works.BadFileException
import dev.bastion.app.domain.works.DuplicateRoomException
import dev.bastion.app.domain.works.Expense
import dev.bastion.app.domain.works.ExpenseForm
import dev.bastion.app.domain.works.FieldKey
import dev.bastion.app.domain.works.FilesNotSavedException
import dev.bastion.app.domain.works.LineKind
import dev.bastion.app.domain.works.PickedFile
import dev.bastion.app.domain.works.Room
import dev.bastion.app.domain.works.RoomInUseException
import dev.bastion.app.domain.works.editForm
import dev.bastion.app.domain.works.withInvoice
import dev.bastion.app.domain.works.newForm
import dev.bastion.app.domain.works.validate
import dev.bastion.app.usecase.works.AddExpenseUseCase
import dev.bastion.app.usecase.works.AddRoomUseCase
import dev.bastion.app.usecase.works.CreateHouseUseCase
import dev.bastion.app.usecase.works.DeleteExpenseUseCase
import dev.bastion.app.usecase.works.DeleteRoomUseCase
import dev.bastion.app.usecase.works.DiscardDraftUseCase
import dev.bastion.app.usecase.works.EditExpenseUseCase
import dev.bastion.app.usecase.works.EditRoomUseCase
import dev.bastion.app.usecase.works.FilterExpensesUseCase
import dev.bastion.app.usecase.works.GetAttachmentUrlUseCase
import dev.bastion.app.usecase.works.GetWorksUseCase
import dev.bastion.app.usecase.works.ReadInvoiceUseCase
import dev.bastion.app.usecase.works.SaveDraftUseCase
import dev.bastion.app.usecase.works.UpdateHouseUseCase
import dev.bastion.app.usecase.works.Works
import dev.bastion.feature.works.R
import android.os.SystemClock
import dev.bastion.app.ui.money
import kotlinx.coroutines.Job
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class Tab { OVERVIEW, ROOMS, EXPENSES }

internal sealed interface Dialog {
    data class HouseEdit(val create: Boolean) : Dialog
    data class RoomEdit(val room: Room?) : Dialog
    data class DeleteRoom(val room: Room) : Dialog
    data class DeleteExpense(val expense: Expense) : Dialog
    data class DiscardDraft(val form: ExpenseForm) : Dialog
    data object LeaveEdit : Dialog
}

/** A message to show, worded in the language of the device. */
internal data class Notice(@StringRes val text: Int, val arg: Any? = null)

internal data class WorksState(
    val loading: Boolean = true,
    val loadError: String? = null,
    val works: Works? = null,
    /** False while [works] is saved data: then nothing of it may be changed. */
    val current: Boolean = false,
    /** A write is in progress. */
    val busy: Boolean = false,
    val tab: Tab = Tab.OVERVIEW,
    val query: String = "",
    val roomFilter: String? = null,
    val kindFilter: LineKind? = null,
    val openExpense: String? = null,
    val form: ExpenseForm? = null,
    val errors: Set<FieldKey> = emptySet(),
    val fileError: Notice? = null,
    /** When the invoice being read was sent, in elapsed realtime; null when none is. */
    val readingSince: Long? = null,
    /** What to look at after an invoice was read, or why it was not. */
    val readNotes: List<Notice> = emptyList(),
    val dialog: Dialog? = null,
    val dialogError: Notice? = null,
    val notice: Notice? = null,
    val openUrl: String? = null,
    /** What the postal code of a new house says about it. */
    val postal: PostalInfo? = null,
    val postalError: String? = null,
    val searchingPostal: Boolean = false,
)

@HiltViewModel(assistedFactory = WorksViewModel.Factory::class)
internal class WorksViewModel @AssistedInject constructor(
    repository: WorksRepository,
    private val getWorks: GetWorksUseCase,
    private val createHouse: CreateHouseUseCase,
    private val saveProfile: SaveProfileUseCase,
    private val addCost: AddCostUseCase,
    private val lookupPostalCode: LookupPostalCodeUseCase,
    private val updateHouse: UpdateHouseUseCase,
    private val addRoom: AddRoomUseCase,
    private val editRoom: EditRoomUseCase,
    private val deleteRoom: DeleteRoomUseCase,
    private val filterExpenses: FilterExpensesUseCase,
    private val addExpense: AddExpenseUseCase,
    private val editExpense: EditExpenseUseCase,
    private val deleteExpense: DeleteExpenseUseCase,
    private val attachmentUrl: GetAttachmentUrlUseCase,
    private val saveDraft: SaveDraftUseCase,
    private val discardDraft: DiscardDraftUseCase,
    private val invoice: ReadInvoiceUseCase,
    @Assisted private val house: House,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(house: House): WorksViewModel
    }

    val isDemo = repository.isDemo


    private val _state = MutableStateFlow(WorksState())
    val state: StateFlow<WorksState> = _state.asStateFlow()

    /** The form as it was opened, to tell whether an edit changed anything. */
    private var opened: ExpenseForm? = null

    init {
        load()
    }

    fun load() {
        viewModelScope.launch { reload() }
    }

    private suspend fun reload() {
        _state.update { it.copy(loading = true, loadError = null) }
        try {
            savedThenFresh(_state.value.works == null, { getWorks(house) }) { works, current ->
                // Still loading while a saved copy waits for the server's answer.
                _state.update { it.copy(works = works, current = current) }
            }
            _state.update { it.copy(loading = false) }
        } catch (e: RepositoryException) {
            _state.update { it.copy(loading = false, loadError = e.message) }
        }
    }

    fun shown(state: WorksState): List<Expense> {
        val works = state.works ?: return emptyList()
        return filterExpenses(works, state.query, state.roomFilter, state.kindFilter)
    }

    fun show(tab: Tab) = _state.update { it.copy(tab = tab, openExpense = null) }

    fun showRoom(roomId: String) = _state.update {
        it.copy(tab = Tab.EXPENSES, roomFilter = roomId, query = "", kindFilter = null)
    }

    fun search(query: String) = _state.update { it.copy(query = query) }

    fun filterRoom(roomId: String?) = _state.update { it.copy(roomFilter = roomId) }

    fun filterKind(kind: LineKind?) = _state.update { it.copy(kindFilter = kind) }

    fun open(expenseId: String?) = _state.update { it.copy(openExpense = expenseId) }

    /** False, with a notice, while what is shown is saved data. Asks the server again. */
    private fun editable(): Boolean {
        val state = _state.value
        if (state.current) return true
        notify(Notice(R.string.works_saved_only))
        if (!state.loading) load()
        return false
    }

    fun ask(dialog: Dialog) {
        val changes = when (dialog) {
            is Dialog.HouseEdit -> !dialog.create
            is Dialog.RoomEdit -> dialog.room != null
            is Dialog.DeleteRoom, is Dialog.DeleteExpense -> true
            is Dialog.DiscardDraft, Dialog.LeaveEdit -> false
        }
        if (changes && !editable()) return
        _state.update {
            it.copy(dialog = dialog, dialogError = null, postal = null, postalError = null)
        }
    }

    fun dismiss() {
        if (!_state.value.busy) _state.update { it.copy(dialog = null, dialogError = null) }
    }

    fun noticeShown() = _state.update { it.copy(notice = null) }

    fun urlOpened() = _state.update { it.copy(openUrl = null) }

    fun notify(notice: Notice) = _state.update { it.copy(notice = notice) }

    private fun failure(error: RepositoryException): Notice = when (error) {
        is RoomInUseException -> Notice(R.string.works_room_in_use, error.expenses)
        is DuplicateRoomException -> Notice(R.string.works_room_exists)
        is FilesNotSavedException -> Notice(R.string.works_files_not_saved, error.reason)
        is BadFileException -> Notice(R.string.works_file_refused, error.fileName)
        else -> Notice(R.string.works_error_text, error.message.orEmpty())
    }

    /** One write at a time, followed by a reload. A dialog stays open when it fails. */
    private fun write(done: Notice? = null, after: () -> Unit = {}, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, dialogError = null) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(dialog = null, notice = done) }
                after()
            } catch (e: RepositoryException) {
                val notice = failure(e)
                _state.update {
                    if (it.dialog != null) it.copy(dialogError = notice) else it.copy(notice = notice)
                }
            }
            reload()
            _state.update { it.copy(busy = false) }
        }
    }

    fun saveHouse(create: Boolean, name: String, budget: BigDecimal) {
        val id = house.id
        if (create) {
            write(Notice(R.string.works_house_created)) { createHouse(name, budget) }
        } else {
            write { updateHouse(id, name, budget) }
        }
    }

    fun findPostalCode(code: String) {
        if (_state.value.searchingPostal) return
        _state.update { it.copy(searchingPostal = true, postalError = null) }
        viewModelScope.launch {
            try {
                val found = lookupPostalCode(code)
                _state.update { it.copy(postal = found, searchingPostal = false) }
            } catch (e: RepositoryException) {
                _state.update { it.copy(postalError = e.message, searchingPostal = false) }
            }
        }
    }

    /** A new house with where it is and what its condominium costs. */
    fun saveNewHouse(name: String, budget: BigDecimal, place: Profile, condominium: BigDecimal) {
        var detailsFailed: String? = null
        write(
            done = Notice(R.string.works_house_created),
            after = {
                detailsFailed?.let { reason ->
                    notify(Notice(R.string.works_house_details_failed, reason))
                }
            },
        ) {
            val id = createHouse(name, budget)
            if (id.isEmpty()) return@write
            // The house exists from here on: a failure below must not create it twice.
            try {
                if (place != Profile()) saveProfile(id, place)
                if (condominium.signum() > 0) {
                    addCost(id, FixedCost(null, CostKind.CONDOMINIUM, condominium, Frequency.MONTHLY))
                }
            } catch (e: RepositoryException) {
                detailsFailed = e.message.orEmpty()
            }
        }
    }

    fun saveRoom(room: Room?, name: String, budget: BigDecimal) = write {
        if (room == null) addRoom(house.id, name, budget)
        else editRoom(house.id, room.copy(name = name, budget = budget))
    }

    fun removeRoom(room: Room) = write(
        done = Notice(R.string.works_room_deleted),
        after = { _state.update { if (it.roomFilter == room.id) it.copy(roomFilter = null) else it } },
    ) { deleteRoom(house.id, room.id) }

    fun removeExpense(expense: Expense) = write(
        done = Notice(R.string.works_expense_deleted),
        after = { _state.update { it.copy(openExpense = null) } },
    ) { deleteExpense(house.id, expense.id) }

    fun openFile(expenseId: String, attachmentId: String) {
        viewModelScope.launch {
            try {
                val url = attachmentUrl(house.id, expenseId, attachmentId)
                _state.update {
                    if (url == null) it.copy(notice = Notice(R.string.works_demo_file))
                    else it.copy(openUrl = url)
                }
            } catch (e: RepositoryException) {
                _state.update { it.copy(notice = failure(e)) }
            }
        }
    }

    private var reading: Job? = null

    /** Attaches [file] and fills what is still empty with what the AI reads on [picture]. */
    fun readInvoice(file: PickedFile, picture: ByteArray) {
        val formId = _state.value.form?.id ?: return
        cancelReading()
        addFiles(listOf(file), null)
        if (!invoice.available) {
            _state.update { it.copy(readNotes = listOf(Notice(R.string.works_read_demo))) }
            return
        }
        _state.update { it.copy(readingSince = SystemClock.elapsedRealtime()) }
        reading = viewModelScope.launch {
            try {
                val found = invoice(house.id, picture)
                _state.update { state ->
                    val form = state.form?.takeIf { it.id == formId } ?: return@update state
                    val filled = form.withInvoice(found)
                    val notes = if (found.isEmpty) {
                        listOf(Notice(R.string.works_read_nothing))
                    } else listOfNotNull(
                        Notice(R.string.works_read_check),
                        Notice(R.string.works_read_kept).takeIf { !filled.complete },
                        found.total?.let { Notice(R.string.works_read_total, money(it)) },
                        Notice(R.string.works_read_unmatched).takeIf { !found.checked },
                    )
                    state.copy(
                        form = filled.form, errors = emptySet(), readingSince = null,
                        readNotes = notes,
                    )
                }
            } catch (e: RepositoryException) {
                val why = Notice(R.string.works_read_failed, e.message.orEmpty())
                _state.update { it.copy(readingSince = null, readNotes = listOf(why)) }
            }
        }
    }

    /** The server may finish the reading anyway; its answer is not used. */
    fun cancelReading() {
        reading?.cancel()
        _state.update { it.copy(readingSince = null, readNotes = emptyList()) }
    }

    private fun showForm(form: ExpenseForm) {
        cancelReading()
        opened = form
        _state.update { it.copy(form = form, errors = emptySet(), fileError = null) }
    }

    fun addNew() {
        val works = _state.value.works ?: return
        showForm(newForm(house.id, works.expenses, works.rooms, LocalDate.now()))
    }

    fun edit(expense: Expense) {
        if (editable()) showForm(editForm(house.id, expense))
    }

    /** A room or material may have been deleted since the draft was saved. */
    fun resume(draft: ExpenseForm) {
        val works = _state.value.works ?: return
        if (draft.expenseId != null && !editable()) return
        val rooms = works.rooms.map { it.id }.toSet()
        val materials = works.materials.map { it.id }.toSet()
        showForm(
            draft.copy(
                lines = draft.lines.map {
                    it.copy(
                        roomId = it.roomId?.takeIf(rooms::contains),
                        materialId = it.materialId?.takeIf(materials::contains),
                    )
                },
            ),
        )
    }

    fun discard(form: ExpenseForm) {
        discardDraft(form.id)
        _state.update { it.copy(dialog = null) }
        load()
    }

    /** [fixed] is the fields just typed in, whose errors no longer apply. */
    fun change(form: ExpenseForm, vararg fixed: FieldKey) = _state.update {
        it.copy(form = form, errors = it.errors - fixed.toSet())
    }

    fun removeLine(index: Int) = _state.update { state ->
        val form = state.form ?: return@update state
        // Errors are tied to positions.
        state.copy(
            form = form.copy(lines = form.lines.filterIndexed { i, _ -> i != index }),
            errors = emptySet(),
        )
    }

    fun addFiles(files: List<PickedFile>, error: Notice?) = _state.update { state ->
        val form = state.form ?: return@update state
        state.copy(form = form.copy(files = form.files + files), fileError = error)
    }

    /** Back from the form: a new expense is kept as a draft, a changed one asks first. */
    fun leaveForm() {
        val state = _state.value
        val form = state.form ?: return
        if (state.busy) return
        if (form.expenseId != null) {
            if (form == opened) closeForm() else ask(Dialog.LeaveEdit)
            return
        }
        if (form.hasContent) {
            saveDraft(form)
            _state.update { it.copy(notice = Notice(R.string.works_draft_saved)) }
        } else {
            discardDraft(form.id)
        }
        closeForm()
        load()
    }

    fun closeForm() {
        cancelReading()
        _state.update {
            it.copy(form = null, errors = emptySet(), fileError = null, dialog = null)
        }
    }

    fun save() {
        val state = _state.value
        val form = state.form ?: return
        if (state.busy) return
        val checked = validate(form)
        val expense = checked.expense
        if (expense == null) {
            _state.update {
                it.copy(errors = checked.errors, notice = Notice(R.string.works_check_fields))
            }
            return
        }
        _state.update { it.copy(busy = true, errors = emptySet()) }
        viewModelScope.launch {
            try {
                val id = form.expenseId
                var sent = true
                if (id == null) {
                    sent = addExpense(house.id, expense)
                } else {
                    val kept = form.stored.map { it.id }.toSet()
                    val removed = opened?.stored.orEmpty().filterNot { it.id in kept }
                    editExpense(house.id, id, expense, removed)
                }
                finishForm(
                    form,
                    Notice(if (sent) R.string.works_expense_saved else R.string.works_expense_pending),
                )
            } catch (e: FilesNotSavedException) {
                // The expense exists: saving the form again would repeat it.
                finishForm(form, failure(e))
            } catch (e: RepositoryException) {
                _state.update { it.copy(notice = failure(e)) }
            }
            reload()
            _state.update { it.copy(busy = false) }
        }
    }

    private fun finishForm(form: ExpenseForm, notice: Notice) {
        discardDraft(form.id)
        closeForm()
        _state.update { it.copy(notice = notice) }
    }
}
