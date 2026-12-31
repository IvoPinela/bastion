package dev.bastion.app.ui.files

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.feature.files.R
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.TenantFile
import dev.bastion.app.usecase.tenants.AddTenantFileUseCase
import dev.bastion.app.usecase.tenants.DeleteTenantFileUseCase
import dev.bastion.app.usecase.tenants.GetTenantFileUrlUseCase
import dev.bastion.app.usecase.tenants.GetTenantFilesUseCase
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A message for the person: the repository's own [text], or else the resource [res]. */
data class Notice(@StringRes val res: Int = 0, val text: String? = null)

/** File [current] of [total]; [sending] is false while it is still being prepared. */
data class Progress(val phase: Phase, val current: Int, val total: Int, val sending: Boolean)

data class FilesState(
    val files: List<TenantFile> = emptyList(),
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val progress: Progress? = null,
    val notice: Notice? = null,
    val openUrl: String? = null,
)

private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

@HiltViewModel(assistedFactory = FilesViewModel.Factory::class)
class FilesViewModel @AssistedInject constructor(
    @ApplicationContext private val context: Context,
    private val getFiles: GetTenantFilesUseCase,
    private val addFile: AddTenantFileUseCase,
    private val getFileUrl: GetTenantFileUrlUseCase,
    private val deleteFile: DeleteTenantFileUseCase,
    @Assisted("houseId") private val houseId: String,
    @Assisted("tenantId") private val tenantId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(@Assisted("houseId") houseId: String,
                   @Assisted("tenantId") tenantId: String): FilesViewModel
    }

    private val _state = MutableStateFlow(FilesState())
    val state: StateFlow<FilesState> = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) { clearStaleCameraFiles(context) }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadFailed = false) }
            val done = attempt { refresh() }
            _state.update { it.copy(loading = false, loadFailed = !done) }
        }
    }

    private suspend fun refresh() {
        val files = getFiles(houseId, tenantId)
        _state.update { it.copy(files = files) }
    }

    /** The temporary file is deleted whatever happens to the upload. */
    fun addCameraPhoto(phase: Phase, file: File) {
        upload(phase, listOf(file), cleanUp = { file.delete() }) {
            val name = "photo-" + LocalDateTime.now().format(STAMP) + ".jpg"
            readPhoto(context, Uri.fromFile(it), name)
        }
    }

    fun addPhotos(phase: Phase, uris: List<Uri>) {
        upload(phase, uris) {
            readPhoto(context, it, displayName(context, it) ?: "photo.jpg")
        }
    }

    fun addPdf(phase: Phase, uri: Uri) {
        upload(phase, listOf(uri)) { readPdf(context, it) }
    }

    /** One file at a time, to keep a single picture in memory. Stops at the first failure. */
    private fun <T> upload(phase: Phase, sources: List<T>, cleanUp: () -> Unit = {},
                           read: (T) -> Upload) {
        if (sources.isEmpty() || _state.value.progress != null) {
            cleanUp()
            return
        }
        _state.update { it.copy(progress = Progress(phase, 1, sources.size, false)) }
        viewModelScope.launch {
            try {
                attempt {
                    sources.forEachIndexed { i, source ->
                        val progress = Progress(phase, i + 1, sources.size, false)
                        _state.update { it.copy(progress = progress) }
                        val upload = withContext(Dispatchers.IO) { read(source) }
                        _state.update { it.copy(progress = progress.copy(sending = true)) }
                        addFile(houseId, tenantId, phase, upload.name, upload.data)
                    }
                }
                attempt { refresh() }
            } finally {
                cleanUp()
                _state.update { it.copy(progress = null) }
            }
        }
    }

    fun open(file: TenantFile) {
        viewModelScope.launch {
            attempt {
                val url = getFileUrl(houseId, file.id)
                _state.update {
                    if (url == null) it.copy(notice = Notice(R.string.files_demo_no_open))
                    else it.copy(openUrl = url)
                }
            }
        }
    }

    fun delete(fileId: String) {
        viewModelScope.launch {
            attempt {
                deleteFile(houseId, fileId)
                refresh()
            }
        }
    }

    fun notify(@StringRes res: Int) = _state.update { it.copy(notice = Notice(res)) }
    fun noticeShown() = _state.update { it.copy(notice = null) }
    fun urlOpened() = _state.update { it.copy(openUrl = null) }

    /** Runs [block] and turns a failure into a notice. False when it failed. */
    private suspend fun attempt(block: suspend () -> Unit): Boolean {
        val notice = try {
            block()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: RepositoryException) {
            Notice(text = e.message)
        } catch (e: TooLargeException) {
            Notice(R.string.files_too_large)
        } catch (e: BadTypeException) {
            Notice(R.string.files_bad_type)
        } catch (e: OutOfMemoryError) {
            Notice(R.string.files_too_large)
        } catch (e: Exception) {
            Notice(R.string.files_failed)
        }
        _state.update { it.copy(notice = notice) }
        return false
    }
}
