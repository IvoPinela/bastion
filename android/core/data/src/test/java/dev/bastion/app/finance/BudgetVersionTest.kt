package dev.bastion.app.finance

import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.finance.changeBudget
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.BudgetChangedException
import dev.bastion.app.domain.finance.Due
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** A server that another device can write to between the read and the save. */
private class Server(var saved: Budget = Budget(version = 1)) {
    /** Saves by the other device, one before each of our next writes. */
    var others = 0

    fun write(new: Budget): Budget {
        if (others > 0) {
            others--
            saved = saved.copy(payments = saved.payments + due("theirs"),
                version = saved.version + 1)
        }
        if (new.version != saved.version) throw BudgetChangedException()
        saved = new.copy(version = new.version + 1)
        return saved
    }

    fun change(base: Long?, change: (Budget) -> Budget) =
        runBlocking { changeBudget({ saved }, { write(it) }, base, change) }
}

private fun due(name: String) = Due(name, BigDecimal("1.00"), 1)

private fun names(budget: Budget) = budget.payments.map { it.name }

class BudgetVersionTest {
    @Test fun anAddedLineIsAppliedAgainOverTheNewerBudget() {
        val server = Server().apply { others = 1 }
        val result = server.change(null) { it.copy(payments = it.payments + due("mine")) }
        assertEquals(listOf("theirs", "mine"), names(result))
        assertEquals(3L, result.version)
    }

    @Test fun replacedFiguresAreRefused() {
        val server = Server().apply { others = 1 }
        assertThrows(BudgetChangedException::class.java) {
            server.change(1) { it.copy(payments = emptyList(), saveRate = 50) }
        }
        assertEquals(listOf("theirs"), names(server.saved))
        // Already newer before the save: refused without writing.
        assertThrows(BudgetChangedException::class.java) {
            server.change(1) { it.copy(saveRate = 50) }
        }
        assertEquals(2L, server.saved.version)
    }

    @Test fun addingGivesUpInsteadOfLoopingForever() {
        val server = Server().apply { others = 10 }
        assertThrows(BudgetChangedException::class.java) {
            server.change(null) { it.copy(payments = it.payments + due("mine")) }
        }
        assertEquals(7, server.others)
    }

    @Test fun theDemoKeepsVersionsTheSameWay() = runBlocking {
        val budgets = DemoBudgetRepository()
        val seen = budgets.budget()
        budgets.update(seen.version) { it.copy(saveRate = 30) }
        assertThrows(BudgetChangedException::class.java) {
            runBlocking { budgets.update(seen.version) { it.copy(saveRate = 40) } }
        }
        assertEquals(30, budgets.budget().saveRate)
        assertEquals(seen.version + 1, budgets.budget().version)
    }
}
