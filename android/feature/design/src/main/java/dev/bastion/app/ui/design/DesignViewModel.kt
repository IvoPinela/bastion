package dev.bastion.app.ui.design

import javax.inject.Inject
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.design.DesignException
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.RoomSize
import dev.bastion.app.domain.design.SeenRoom
import dev.bastion.app.domain.design.Wall
import dev.bastion.app.usecase.design.AddPhotoUseCase
import dev.bastion.app.usecase.design.ConfirmFurnitureUseCase
import dev.bastion.app.usecase.design.ConfirmRoomsUseCase
import dev.bastion.app.usecase.design.DeleteFurnitureUseCase
import dev.bastion.app.usecase.design.DeleteItemUseCase
import dev.bastion.app.usecase.design.DeletePhotoUseCase
import dev.bastion.app.usecase.design.DeleteRoomUseCase
import dev.bastion.app.usecase.design.DeletedRoom
import dev.bastion.app.usecase.design.Design
import dev.bastion.app.usecase.design.ImportPlanUseCase
import dev.bastion.app.usecase.design.LoadDesignUseCase
import dev.bastion.app.usecase.design.LoadPhotoUseCase
import dev.bastion.app.usecase.design.LoadPlanImageUseCase
import dev.bastion.app.usecase.design.RestoreFurnitureUseCase
import dev.bastion.app.usecase.design.RestoreRoomUseCase
import dev.bastion.app.usecase.design.SaveFurnitureUseCase
import dev.bastion.app.usecase.design.SaveItemUseCase
import dev.bastion.app.usecase.design.SaveRoomStyleUseCase
import dev.bastion.app.usecase.design.SaveRoomUseCase
import dev.bastion.app.usecase.design.SuggestFurnitureUseCase
import dev.bastion.app.usecase.design.SuggestRoomsUseCase
import dev.bastion.feature.design.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One use case per action of the person. */
internal class DesignActions @Inject constructor(repository: DesignRepository) {
    val load = LoadDesignUseCase(repository)
    val loadImage = LoadPlanImageUseCase(repository)
    val loadPhoto = LoadPhotoUseCase(repository)
    val saveRoom = SaveRoomUseCase(repository)
    val deleteRoom = DeleteRoomUseCase(repository)
    val restoreRoom = RestoreRoomUseCase(repository)
    val saveStyle = SaveRoomStyleUseCase(repository)
    val saveItem = SaveItemUseCase(repository)
    val deleteItem = DeleteItemUseCase(repository)
    val saveFurniture = SaveFurnitureUseCase(repository)
    val deleteFurniture = DeleteFurnitureUseCase(repository)
    val restoreFurniture = RestoreFurnitureUseCase(repository)
    val importPlan = ImportPlanUseCase(repository)
    val addPhoto = AddPhotoUseCase(repository)
    val deletePhoto = DeletePhotoUseCase(repository)
    val suggestRooms = SuggestRoomsUseCase(repository)
    val confirmRooms = ConfirmRoomsUseCase(repository)
    val suggestFurniture = SuggestFurnitureUseCase(repository)
    val confirmFurniture = ConfirmFurnitureUseCase(repository)
}

internal sealed interface Undo {
    data class Room(val deleted: DeletedRoom) : Undo
    data class Furniture(val piece: Piece) : Undo
    data class Record(val item: PlanItem) : Undo
}

/** [text] is shown as it is; otherwise the resource [res], with [arg] when it has one. */
internal data class Notice(
    @StringRes val res: Int = 0,
    val text: String? = null,
    val arg: String? = null,
    val undo: Undo? = null,
)

/** The floor plan picture, decoded. */
internal data class Picture(val bitmap: ImageBitmap, val documentId: String?)

internal enum class Suggesting { ROOMS, FURNITURE }

internal data class DesignState(
    val loading: Boolean = true,
    val loadError: String? = null,
    val design: Design? = null,
    val picture: Picture? = null,
    val pictureLoading: Boolean = true,
    @StringRes val pictureProblem: Int = 0,
    val busy: Boolean = false,
    val ai: Suggesting? = null,
    val roomSuggestions: List<SeenRoom>? = null,
    val furnitureSuggestions: List<Piece>? = null,
    val notice: Notice? = null,
)

@HiltViewModel(assistedFactory = DesignViewModel.Factory::class)
internal class DesignViewModel @AssistedInject constructor(
    @ApplicationContext private val context: Context,
    private val actions: DesignActions,
    @Assisted private val houseId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): DesignViewModel
    }

    private val _state = MutableStateFlow(DesignState())
    val state: StateFlow<DesignState> = _state.asStateFlow()

    // Changes go one at a time, so that they reach the server in the order made.
    private val writing = Mutex()
    private val photos = mutableMapOf<String, ImageBitmap>()
    private var suggestion: Job? = null

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            writing.withLock { reload() }
        }
        loadPicture()
    }

    private suspend fun reload() {
        _state.update { it.copy(loading = true, loadError = null) }
        try {
            val design = actions.load(houseId)
            _state.update {
                it.copy(
                    design = design,
                    notice = if (design.partial) Notice(R.string.design_partial) else it.notice,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = (e as? RepositoryException)?.message
            _state.update {
                it.copy(
                    loadError = message,
                    notice = if (it.design == null) it.notice else noticeFor(e),
                )
            }
        }
        _state.update { it.copy(loading = false) }
    }

    private fun loadPicture() {
        viewModelScope.launch {
            _state.update { it.copy(pictureLoading = true, pictureProblem = 0) }
            var picture: Picture? = null
            var problem = 0
            try {
                val image = actions.loadImage(houseId)
                if (image != null) {
                    val bitmap = withContext(Dispatchers.Default) {
                        if (image.isPdf) renderPdf(context, image.data)
                        else decodePicture(image.data, MAX_PLAN_SIDE)
                    }
                    if (bitmap == null) problem = R.string.design_plan_unreadable
                    else picture = Picture(bitmap.asImageBitmap(), image.documentId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = R.string.design_plan_download_failed
            } catch (e: OutOfMemoryError) {
                problem = R.string.design_plan_unreadable
            }
            _state.update {
                it.copy(picture = picture, pictureProblem = problem, pictureLoading = false)
            }
        }
    }

    private fun noticeFor(e: Throwable): Notice = when (e) {
        is DesignException -> Notice(problemText(e.problem))
        is RepositoryException -> Notice(text = e.message)
        is BadFileException -> Notice(R.string.design_bad_file)
        else -> Notice(R.string.design_failed)
    }

    /** Runs a change. After a failure what is on screen is read again. */
    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            writing.withLock {
                _state.update { it.copy(busy = true) }
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(notice = noticeFor(e)) }
                    reload()
                } catch (e: OutOfMemoryError) {
                    _state.update { it.copy(notice = Notice(R.string.design_too_large)) }
                } finally {
                    _state.update { it.copy(busy = false) }
                }
            }
        }
    }

    private fun edit(transform: (Design) -> Design) =
        _state.update { state -> state.copy(design = state.design?.let(transform)) }

    private fun <T> List<T>.upsert(value: T, same: (T) -> Boolean): List<T> =
        if (any(same)) map { if (same(it)) value else it } else this + value

    private fun putRoom(design: Design, room: PlanRoom) = design.copy(
        plan = design.plan.copy(rooms = design.plan.rooms.upsert(room) { it.id == room.id }))

    fun saveRoom(room: PlanRoom) {
        // Shown at once, so a dragged room does not jump back while it is saved.
        if (room.id != null) edit { putRoom(it, room) }
        change {
            val saved = actions.saveRoom(houseId, room)
            edit { putRoom(it, saved) }
        }
    }

    fun saveStyle(room: PlanRoom) {
        edit { putRoom(it, room) }
        change {
            val saved = actions.saveStyle(houseId, room)
            edit { putRoom(it, saved) }
        }
    }

    fun deleteRoom(room: PlanRoom) = change {
        val deleted = actions.deleteRoom(houseId, room)
        edit { design ->
            design.copy(
                plan = design.plan.copy(
                    rooms = design.plan.rooms.filter { it.id != room.id },
                    items = design.plan.items.filter { it.roomId != room.id },
                ),
                pieces = design.pieces.filter { it.roomId != room.id },
            )
        }
        _state.update {
            it.copy(notice = Notice(
                R.string.design_deleted, arg = room.name, undo = Undo.Room(deleted)))
        }
    }

    fun undo(undo: Undo) = change {
        when (undo) {
            is Undo.Room -> {
                actions.restoreRoom(houseId, undo.deleted)
                reload()
            }
            is Undo.Furniture -> {
                val saved = actions.restoreFurniture(houseId, undo.piece)
                edit { it.copy(pieces = it.pieces + saved) }
            }
            is Undo.Record -> {
                val saved = actions.saveItem(houseId, undo.item.copy(id = null))
                edit { it.copy(plan = it.plan.copy(items = it.plan.items + saved)) }
            }
        }
    }

    fun saveItem(item: PlanItem) = change {
        val saved = actions.saveItem(houseId, item)
        edit { design ->
            design.copy(plan = design.plan.copy(
                items = design.plan.items.upsert(saved) { it.id == saved.id }))
        }
    }

    fun deleteItem(item: PlanItem, name: String) = change {
        actions.deleteItem(houseId, requireNotNull(item.id))
        edit { design ->
            design.copy(plan = design.plan.copy(
                items = design.plan.items.filter { it.id != item.id }))
        }
        _state.update {
            it.copy(notice = Notice(R.string.design_deleted, arg = name, undo = Undo.Record(item)))
        }
    }

    /** [done] receives the saved piece, to select a new one. */
    fun savePiece(piece: Piece, size: RoomSize, done: (Piece) -> Unit = {}) {
        if (piece.id != null) {
            edit { design ->
                design.copy(pieces = design.pieces.map { if (it.id == piece.id) piece else it })
            }
        }
        change {
            val saved = actions.saveFurniture(houseId, piece, size)
            edit { design ->
                design.copy(pieces = design.pieces.upsert(saved) { it.id == saved.id })
            }
            done(saved)
        }
    }

    fun deletePiece(piece: Piece, name: String) = change {
        actions.deleteFurniture(houseId, requireNotNull(piece.id))
        edit { design -> design.copy(pieces = design.pieces.filter { it.id != piece.id }) }
        _state.update {
            it.copy(notice = Notice(
                R.string.design_deleted, arg = name, undo = Undo.Furniture(piece)))
        }
    }

    fun importPlan(uri: Uri) = change {
        val file = withContext(Dispatchers.IO) { readPlanFile(context, uri) }
        actions.importPlan(houseId, file)
        _state.update { it.copy(notice = Notice(R.string.design_saved)) }
        loadPicture()
    }

    fun addPhoto(roomId: String, wall: Wall, uri: Uri) = change {
        val file = withContext(Dispatchers.IO) { readPhotoFile(context, uri) }
        actions.addPhoto(houseId, roomId, wall, file)
        reload()
    }

    fun deletePhoto(photoId: String) = change {
        actions.deletePhoto(houseId, photoId)
        photos.remove(photoId)
        edit { design -> design.copy(photos = design.photos.filter { it.id != photoId }) }
        _state.update { it.copy(notice = Notice(R.string.design_photo_deleted)) }
    }

    /** Null when the photo cannot be read or shown. */
    suspend fun photo(photoId: String): ImageBitmap? = photos[photoId] ?: try {
        val data = actions.loadPhoto(houseId, photoId)
        val bitmap = data?.let {
            withContext(Dispatchers.Default) { decodePicture(it, MAX_PHOTO_VIEW_SIDE) }
        }
        bitmap?.asImageBitmap()?.also { photos[photoId] = it }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    fun suggestRooms(documentId: String) = suggest(Suggesting.ROOMS) {
        val rooms = actions.suggestRooms(houseId, documentId)
        _state.update {
            if (rooms.isEmpty()) it.copy(notice = Notice(R.string.design_ai_nothing))
            else it.copy(roomSuggestions = rooms)
        }
    }

    fun suggestFurniture(roomId: String) = suggest(Suggesting.FURNITURE) {
        val pieces = actions.suggestFurniture(houseId, roomId)
        _state.update {
            if (pieces.isEmpty()) it.copy(notice = Notice(R.string.design_ai_nothing))
            else it.copy(furnitureSuggestions = pieces)
        }
    }

    /** The model is slow and may be off: it never blocks the rest of the screen. */
    private fun suggest(kind: Suggesting, block: suspend () -> Unit) {
        if (suggestion?.isActive == true) return
        _state.update { it.copy(ai = kind) }
        val job = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                val reason = e.message.orEmpty()
                _state.update {
                    it.copy(notice = Notice(R.string.design_ai_unavailable, arg = reason))
                }
            } catch (e: Exception) {
                _state.update { it.copy(notice = Notice(R.string.design_failed)) }
            }
            _state.update { it.copy(ai = null) }
        }
        suggestion = job
    }

    fun cancelSuggestion() {
        suggestion?.cancel()
        suggestion = null
        _state.update { it.copy(ai = null) }
    }

    fun confirmRooms(rooms: List<SeenRoom>) {
        dismissSuggestions()
        change {
            actions.confirmRooms(houseId, rooms)
            reload()
        }
    }

    fun confirmFurniture(pieces: List<Piece>) {
        dismissSuggestions()
        change {
            actions.confirmFurniture(houseId, pieces)
            reload()
        }
    }

    fun dismissSuggestions() =
        _state.update { it.copy(roomSuggestions = null, furnitureSuggestions = null) }

    fun noticeShown(notice: Notice) =
        _state.update { if (it.notice === notice) it.copy(notice = null) else it }
}
