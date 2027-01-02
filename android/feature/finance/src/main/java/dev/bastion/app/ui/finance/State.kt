package dev.bastion.app.ui.finance

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.savedThenFresh
import dev.bastion.app.domain.finance.BudgetChangedException
import dev.bastion.app.usecase.finance.InvalidFiguresException
import dev.bastion.feature.finance.R
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A message to show: a text of the app, or one that came ready from the data layer. */
internal sealed interface Message {
    data class Res(val id: Int) : Message
    data class Raw(val text: String) : Message
}

@Composable
internal fun Message.text(): String = when (this) {
    is Message.Res -> stringResource(id)
    is Message.Raw -> text
}

internal fun messageOf(error: Exception): Message = when (error) {
    is BudgetChangedException -> Message.Res(R.string.finance_error_changed)
    is RepositoryException -> Message.Raw(error.message.orEmpty())
    is InvalidFiguresException -> Message.Res(R.string.finance_error_figures)
    is IOException, is SecurityException -> Message.Res(R.string.finance_error_file)
    else -> Message.Res(R.string.finance_error_unexpected)
}

internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val message: Message) : Load<Nothing>
    data class Ready<T>(val data: T) : Load<T>
}

/** Loads one thing, runs the actions on it and reads it again after each. */
internal abstract class LoadViewModel<T>(private val load: suspend () -> T) : ViewModel() {
    private val mutableState = MutableStateFlow<Load<T>>(Load.Loading)
    val state: StateFlow<Load<T>> = mutableState.asStateFlow()

    private val mutableNotice = MutableStateFlow<Message?>(null)
    /** The result of the last action. */
    val notice: StateFlow<Message?> = mutableNotice.asStateFlow()

    private val mutableBusy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = mutableBusy.asStateFlow()

    private var loading: Job? = null

    /** False while what is shown is saved figures, not the server's. */
    private var current = false

    /**
     * For forms that replace figures without a version: false, with a notice, while
     * the figures shown are saved ones. Asks the server again.
     */
    fun editable(): Boolean {
        if (!current) {
            mutableNotice.value = Message.Res(R.string.finance_saved_only)
            reload()
        }
        return current
    }

    fun reload() {
        loading?.cancel()
        if (mutableState.value !is Load.Ready) mutableState.value = Load.Loading
        loading = viewModelScope.launch {
            try {
                savedThenFresh(mutableState.value !is Load.Ready, load) { data, fresh ->
                    current = fresh
                    mutableState.value = Load.Ready(data)
                }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.value = Load.Failed(messageOf(e))
            }
        }
    }

    protected fun act(done: Int = R.string.finance_saved, block: suspend () -> Unit) {
        if (mutableBusy.value) return
        mutableBusy.value = true
        mutableNotice.value = null
        viewModelScope.launch {
            try {
                block()
                mutableNotice.value = Message.Res(done)
                reload()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableNotice.value = messageOf(e)
                // Show what the other device saved.
                if (e is BudgetChangedException) reload()
            } finally {
                mutableBusy.value = false
            }
        }
    }

    fun dismissNotice() {
        mutableNotice.value = null
    }
}
