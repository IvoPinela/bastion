package dev.bastion.app.data.offline

import dev.bastion.app.data.FreshOnly
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.SignedOutException
import dev.bastion.app.data.UnreachableException
import dev.bastion.app.domain.finance.BudgetChangedException
import dev.bastion.app.domain.offline.PendingExpense
import dev.bastion.app.domain.works.FilesNotSavedException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Asks Android to send what is waiting, as soon as there is a network. */
fun interface SendScheduler {
    fun schedule()
}

/**
 * The queue of expenses. Each is written down before it is sent and removed only once
 * the server has it; one the server refuses stays, with the reason.
 */
@Singleton
class Outbox @Inject constructor(
    private val store: OfflineStore,
    private val scheduler: SendScheduler,
) {
    private val sending = Mutex() // one expense on the way at a time

    private val mutableChanges = MutableStateFlow(0)
    /** Moves every time the queue changes. */
    val changes: StateFlow<Int> = mutableChanges.asStateFlow()

    private fun changed() = mutableChanges.update { it + 1 }

    fun items(owner: String): List<PendingExpense> = store.pending(owner)

    /**
     * True when the server has it, false when it is kept to be sent later. Throws when
     * the server refuses it while the person is still looking: nothing is kept then.
     * Without an [owner] (the demo) it is only passed on.
     */
    suspend fun submit(owner: String?, item: PendingExpense, sender: ExpenseSender): Boolean {
        if (owner == null) {
            sender.send(item, allOrNothing = true)
            return true
        }
        return sending.withLock {
            try {
                store.add(owner, item)
            } catch (e: IOException) {
                // Not written down: sent directly, and an error keeps the form open.
                sender.send(item, allOrNothing = true)
                return@withLock true
            }
            changed()
            try {
                withContext(FreshOnly) { sender.send(item, allOrNothing = true) }
                remove(owner, item.id)
                true
            } catch (e: UnreachableException) {
                later()
            } catch (e: SignedOutException) {
                later()
            } catch (e: BudgetChangedException) {
                later()
            } catch (e: CancellationException) {
                scheduler.schedule()
                throw e
            } catch (e: Exception) {
                remove(owner, item.id)
                throw e
            }
        }
    }

    private fun later(): Boolean {
        scheduler.schedule()
        return false
    }

    private fun remove(owner: String, id: String) {
        store.delete(owner, id)
        changed()
    }

    /** Sends what is waiting, oldest first. False when something is still to be sent. */
    suspend fun flush(owner: String, sender: ExpenseSender): Boolean = sending.withLock {
        // A kind the server cannot take just now does not hold back the other.
        val waiting = mutableSetOf<Class<out PendingExpense>>()
        for (item in store.pending(owner).filter { it.refused == null }) {
            if (item.javaClass in waiting) continue
            try {
                withContext(FreshOnly) { sender.send(item, allOrNothing = false) }
                remove(owner, item.id)
            } catch (e: UnreachableException) {
                waiting.add(item.javaClass)
            } catch (e: SignedOutException) {
                return@withLock false
            } catch (e: BudgetChangedException) {
                waiting.add(item.javaClass)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FilesNotSavedException) {
                keepRefused(owner, item.refusedWith(e.reason, filesOnly = true))
            } catch (e: RepositoryException) {
                keepRefused(owner, item.refusedWith(e.message.orEmpty()))
            } catch (e: Exception) {
                keepRefused(owner, item.refusedWith(e.javaClass.simpleName))
            }
        }
        waiting.isEmpty()
    }

    private fun keepRefused(owner: String, item: PendingExpense) {
        store.change(owner, item)
        changed()
    }

    /** Tries a refused one again. */
    fun retry(owner: String, id: String) {
        val item = store.pending(owner).firstOrNull { it.id == id } ?: return
        store.change(owner, item.refusedWith(null))
        changed()
        scheduler.schedule()
    }

    fun discard(owner: String, id: String) = remove(owner, id)

    /** On sign-out: saved data and unsent expenses of [owner] are forgotten. */
    fun forget(owner: String) {
        store.clear(owner)
        changed()
    }
}
