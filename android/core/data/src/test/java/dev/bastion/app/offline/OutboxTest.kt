package dev.bastion.app.offline

import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.UnreachableException
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.offline.ExpenseSender
import dev.bastion.app.data.offline.MemoryAnswers
import dev.bastion.app.data.offline.OfflineStore
import dev.bastion.app.data.offline.Outbox
import dev.bastion.app.data.offline.SendScheduler
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.offline.PendingSpending
import dev.bastion.app.domain.offline.PendingWorks
import dev.bastion.app.domain.works.ExpenseLine
import dev.bastion.app.domain.works.NewExpense
import dev.bastion.app.domain.works.PickedFile
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val ME = "https://example.com|me"
private const val OTHER = "https://example.com|other"

/** A budget whose server can be down, or save and lose the answer. */
private class Budgets(private val real: DemoBudgetRepository = DemoBudgetRepository()) :
    BudgetRepository {
    var down = false
    var loseAnswer = false
    var refuse = false

    override suspend fun budget() = real.budget()

    override suspend fun update(base: Long?, change: (Budget) -> Budget): Budget {
        if (down) throw UnreachableException("down")
        if (refuse) throw RepositoryException("not accepted")
        val saved = real.update(base, change)
        if (loseAnswer) {
            loseAnswer = false
            throw UnreachableException("lost")
        }
        return saved
    }
}

/** Keeps expenses by the sender's id, as the server does. */
private class Works(private val real: DemoWorksRepository = DemoWorksRepository()) :
    WorksRepository by real {
    val expenses = mutableMapOf<String, NewExpense>()
    val files = mutableSetOf<String>()
    var fileProblem: RepositoryException? = null

    override suspend fun createExpense(houseId: String, expense: NewExpense, id: String?): String {
        expenses[id!!] = expense
        return id
    }

    override suspend fun deleteExpense(houseId: String, expenseId: String) {
        expenses.remove(expenseId)
    }

    override suspend fun uploadFile(
        houseId: String, expenseId: String, file: PickedFile, uploadId: String?,
    ) {
        fileProblem?.let { throw it }
        files.add(uploadId!!)
    }
}

class OutboxTest {
    @get:Rule val folder = TemporaryFolder()

    private val budgets = Budgets()
    private val works = Works()
    private val sender = ExpenseSender(works, budgets)
    private var scheduled = 0

    /** One database for all, as on a phone; the files are read again by each store. */
    private val answers = MemoryAnswers()
    private fun store() = OfflineStore(folder.root, answers)
    private fun outbox() = Outbox(store(), SendScheduler { scheduled++ })

    private fun spending(id: String = "a") = PendingSpending(
        id, 1, LocalDate.of(2027, 1, 2), BigDecimal("12.34"), "Bread", "food",
    )

    private fun job(id: String = "w") = PendingWorks(
        id, 2, "h",
        NewExpense(
            LocalDate.of(2027, 1, 2), "Shop",
            listOf(ExpenseLine(BigDecimal("10.00"), BigDecimal("23.00"), BigDecimal("2.30"))),
            "a note", listOf(PickedFile("invoice.pdf", byteArrayOf(1, 2, 3))),
        ),
    )

    private suspend fun added() = budgets.budget().movements.count { it.description == "Bread" }

    @Test fun keptWithoutAServerAndSentAfterARestart() = runBlocking {
        budgets.down = true
        assertFalse(outbox().submit(ME, spending(), sender))
        assertEquals(1, scheduled)
        assertEquals(listOf(spending()), outbox().items(ME))
        assertFalse(outbox().flush(ME, sender))

        budgets.down = false
        assertTrue(outbox().flush(ME, sender))
        assertEquals(1, added())
        assertTrue(outbox().items(ME).isEmpty())
        outbox().flush(ME, sender)
        assertEquals(1, added())
    }

    @Test fun aLostAnswerDoesNotAddTheExpenseTwice() = runBlocking {
        val queue = outbox()
        budgets.loseAnswer = true
        assertFalse(queue.submit(ME, spending(), sender))
        assertTrue(queue.flush(ME, sender))
        assertEquals(1, added())
    }

    @Test fun theSameFiguresTypedTwiceAreTwoExpenses() = runBlocking {
        val queue = outbox()
        assertTrue(queue.submit(ME, spending("a"), sender))
        assertTrue(queue.submit(ME, spending("b"), sender))
        assertEquals(2, added())
    }

    @Test fun refusedOnTheSpotKeepsNothing() {
        budgets.refuse = true
        val queue = outbox()
        assertThrows(RepositoryException::class.java) {
            runBlocking { queue.submit(ME, spending(), sender) }
        }
        assertTrue(queue.items(ME).isEmpty())
    }

    @Test fun refusedLaterStaysWithTheReasonUntilRetried() = runBlocking {
        val queue = outbox()
        budgets.down = true
        queue.submit(ME, spending(), sender)
        budgets.down = false
        budgets.refuse = true
        assertTrue(queue.flush(ME, sender))
        assertEquals("not accepted", queue.items(ME).single().refused)

        budgets.refuse = false
        queue.flush(ME, sender) // refused ones wait for the person
        assertEquals(0, added())
        queue.retry(ME, "a")
        assertNull(queue.items(ME).single().refused)
        queue.flush(ME, sender)
        assertEquals(1, added())
        assertTrue(queue.items(ME).isEmpty())
    }

    @Test fun anExpenseWithItsFileSurvivesOnDiskAndIsSentOnce() = runBlocking {
        works.fileProblem = UnreachableException("down")
        assertFalse(outbox().submit(ME, job(), sender))
        val kept = outbox().items(ME).single() as PendingWorks
        assertEquals("a note", kept.expense.note)
        assertEquals(job().expense.lines, kept.expense.lines)
        assertArrayEquals(byteArrayOf(1, 2, 3), kept.expense.files.single().data)

        works.fileProblem = null
        assertTrue(outbox().flush(ME, sender))
        assertEquals(setOf("w"), works.expenses.keys)
        assertEquals(1, works.files.size)
    }

    @Test fun aFileRefusedLaterLeavesTheExpenseAndSaysSo() = runBlocking {
        val queue = outbox()
        works.fileProblem = UnreachableException("down")
        queue.submit(ME, job(), sender)
        works.fileProblem = RepositoryException("bad type")
        queue.flush(ME, sender)
        val kept = queue.items(ME).single()
        assertTrue(kept.filesOnly)
        assertEquals("bad type", kept.refused)
        assertEquals(setOf("w"), works.expenses.keys)
    }

    @Test fun aFileRefusedOnTheSpotRemovesTheExpense() {
        works.fileProblem = RepositoryException("bad type")
        val queue = outbox()
        assertThrows(RepositoryException::class.java) {
            runBlocking { queue.submit(ME, job(), sender) }
        }
        assertTrue(works.expenses.isEmpty())
        assertTrue(queue.items(ME).isEmpty())
    }

    @Test fun oneStaysApartFromAnotherAndSignOutForgetsIt() = runBlocking {
        val store = store()
        budgets.down = true
        outbox().submit(ME, spending(), sender)
        store.put(ME, "budget", "mine")
        store.signedIn("https://example.com", "me")
        assertTrue(outbox().items(OTHER).isEmpty())

        // Someone else signs in: my saved figures go, my unsent expense waits.
        store.signedIn("https://example.com", "other")
        assertNull(store.get(ME, "budget"))
        assertEquals(1, outbox().items(ME).size)

        store.signedIn("https://example.com", "me")
        store.put(ME, "budget", "mine")
        outbox().forget(ME)
        assertTrue(outbox().items(ME).isEmpty())
        assertNull(store.get(ME, "budget"))
        assertNull(store.userOf("https://example.com"))
    }

    @Test fun savedAnswersKeepTheirDate() {
        val store = OfflineStore(folder.root) { 42L }
        store.put(ME, "houses", "[]")
        assertEquals("[]", store.get(ME, "houses")!!.text)
        assertEquals(42L, store.get(ME, "houses")!!.savedAt)
        assertNull(store.get(OTHER, "houses"))
        store.remove(ME, "houses")
        assertNull(store.get(ME, "houses"))
    }
}
