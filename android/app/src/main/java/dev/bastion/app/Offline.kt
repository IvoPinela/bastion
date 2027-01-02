package dev.bastion.app

import java.time.ZoneId
import java.time.LocalDateTime
import java.time.Instant
import dev.bastion.app.domain.dayTimeText
import dev.bastion.app.domain.dayText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.offline.Outbox
import dev.bastion.app.data.offline.SendScheduler
import dev.bastion.app.data.offline.expenseSender
import dev.bastion.app.domain.offline.PendingExpense
import dev.bastion.app.domain.offline.PendingSpending
import dev.bastion.app.domain.offline.PendingWorks
import dev.bastion.app.ui.money
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RETRY_MILLIS = 30_000L

/** What waits to be sent, for the signed-in person. */
@HiltViewModel
class OfflineViewModel @Inject constructor(
    private val outbox: Outbox,
    private val scheduler: SendScheduler,
) : ViewModel() {
    private val mutable = MutableStateFlow<List<PendingExpense>>(emptyList())
    val pending = mutable.asStateFlow()
    private var owner: String? = null

    /** Follows the queue of [session]; runs until the screen stops asking. */
    suspend fun follow(session: AppSession) {
        owner = session.client?.owner
        val mine = owner ?: run {
            mutable.value = emptyList()
            return
        }
        outbox.changes.collect {
            mutable.value = withContext(Dispatchers.IO) { outbox.items(mine) }
        }
    }

    fun send(session: AppSession) {
        val mine = session.client?.owner ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (outbox.items(mine).none { it.refused == null }) return@launch
            scheduler.schedule()
            outbox.flush(mine, session.expenseSender())
        }
    }

    /** Read at the moment of signing out, not from what was last shown. */
    fun unsent(session: AppSession): Int =
        session.client?.owner?.let { outbox.items(it).size } ?: 0

    fun retry(session: AppSession, id: String) {
        val mine = session.client?.owner ?: return
        viewModelScope.launch(Dispatchers.IO) {
            outbox.retry(mine, id)
            outbox.flush(mine, session.expenseSender())
        }
    }

    fun discard(id: String) {
        val mine = owner ?: return
        viewModelScope.launch(Dispatchers.IO) { outbox.discard(mine, id) }
    }

    fun forget(session: AppSession) {
        session.client?.owner?.let { outbox.forget(it) }
    }
}

/** Sends on opening the app and while it stays open, as long as something waits. */
@Composable
internal fun SendWhileOpen(model: OfflineViewModel, session: AppSession) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(session) { model.follow(session) }
    LaunchedEffect(session) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                model.send(session)
                delay(RETRY_MILLIS)
            }
        }
    }
}

/** Back to the sign-in screen when the session is refused; the queue is kept. */
@Composable
internal fun LeaveWhenEnded(session: AppSession, leave: () -> Unit) {
    val client = session.client ?: return
    val ended by client.ended.collectAsStateWithLifecycle()
    LaunchedEffect(ended) { if (ended) leave() }
}

/** True when there is something to say above the screens. */
@Composable
internal fun hasOfflineNotice(model: OfflineViewModel, session: AppSession): Boolean =
    savedSince(session) != null || model.pending.collectAsStateWithLifecycle().value.isNotEmpty()

@Composable
private fun savedSince(session: AppSession): Long? {
    val client = session.client ?: return null
    val reads by client.savedReads.collectAsStateWithLifecycle()
    return reads.values.minOrNull()
}

private fun moment(millis: Long): String =
    dayTimeText(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()))

/** Says that figures are saved ones, and how many expenses have not been sent. */
@Composable
internal fun OfflineNotice(model: OfflineViewModel, session: AppSession) {
    val saved = savedSince(session)
    val pending by model.pending.collectAsStateWithLifecycle()
    var listing by remember { mutableStateOf(false) }
    val refused = pending.count { it.refused != null }
    if (saved == null && pending.isEmpty()) return
    Surface(
        color = if (refused > 0) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (saved != null) Text(stringResource(R.string.offline_saved_data, moment(saved)))
            if (pending.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().clickable { listing = true }.padding(vertical = 4.dp)) {
                    val waiting = pending.size - refused
                    Text(
                        listOfNotNull(
                            if (waiting > 0) {
                                pluralStringResource(R.plurals.offline_waiting, waiting, waiting)
                            } else null,
                            if (refused > 0) {
                                pluralStringResource(R.plurals.offline_refused, refused, refused)
                            } else null,
                        ).joinToString(" · "),
                        Modifier.weight(1f),
                    )
                    Text(stringResource(R.string.offline_show))
                }
            }
        }
    }
    if (listing && pending.isNotEmpty()) PendingDialog(model, session, pending) { listing = false }
}

@Composable
private fun PendingDialog(
    model: OfflineViewModel, session: AppSession, pending: List<PendingExpense>,
    close: () -> Unit,
) {
    var discarding by remember { mutableStateOf<PendingExpense?>(null) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.offline_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                pending.forEach { item ->
                    Text(describe(item), style = MaterialTheme.typography.titleSmall)
                    val reason = item.refused
                    Text(
                        when {
                            reason == null -> stringResource(R.string.offline_pending)
                            item.filesOnly -> stringResource(R.string.offline_files_refused, reason)
                            else -> stringResource(R.string.offline_refused_because, reason)
                        },
                    )
                    Row {
                        if (reason != null) {
                            TextButton(onClick = { model.retry(session, item.id) }) {
                                Text(stringResource(R.string.offline_retry))
                            }
                        }
                        TextButton(onClick = { discarding = item }) {
                            Text(stringResource(R.string.offline_discard))
                        }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { model.send(session) }) {
                Text(stringResource(R.string.offline_send_now))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.offline_close)) }
        },
    )
    discarding?.let { item ->
        AlertDialog(
            onDismissRequest = { discarding = null },
            title = { Text(stringResource(R.string.offline_discard_title)) },
            text = { Text(describe(item)) },
            confirmButton = {
                TextButton(onClick = {
                    model.discard(item.id)
                    discarding = null
                }) { Text(stringResource(R.string.offline_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { discarding = null }) {
                    Text(stringResource(R.string.offline_keep))
                }
            },
        )
    }
}

@Composable
private fun describe(item: PendingExpense): String {
    val (what, amount, on) = when (item) {
        is PendingSpending -> Triple(
            item.description.ifBlank { stringResource(R.string.offline_expense) },
            item.amount, item.on,
        )
        is PendingWorks -> Triple(
            item.expense.supplier,
            item.expense.lines.sumOf { it.net + it.vat }, item.expense.spentOn,
        )
    }
    return "$what · ${money(amount)} · ${dayText(on)}"
}

@Composable
internal fun DiscardOnSignOut(unsent: Int, signOut: () -> Unit, stay: () -> Unit) {
    AlertDialog(
        onDismissRequest = stay,
        title = { Text(stringResource(R.string.offline_sign_out_title)) },
        text = { Text(pluralStringResource(R.plurals.offline_sign_out_text, unsent, unsent)) },
        confirmButton = {
            TextButton(onClick = signOut) { Text(stringResource(R.string.offline_sign_out_discard)) }
        },
        dismissButton = {
            TextButton(onClick = stay) { Text(stringResource(R.string.offline_keep)) }
        },
    )
}
