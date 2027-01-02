package dev.bastion.app.finance

import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.domain.finance.BudgetChangedException
import dev.bastion.app.domain.finance.Due
import dev.bastion.app.usecase.finance.AddPaymentUseCase
import dev.bastion.app.usecase.finance.DeletePaymentUseCase
import dev.bastion.app.usecase.finance.EditMonthUseCase
import dev.bastion.app.usecase.finance.UpdateBalancesUseCase
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetUseCasesTest {
    private val budgets = DemoBudgetRepository()
    private val rent = Due("Rent", BigDecimal("1.00"), 1)

    private fun refused(action: suspend () -> Unit) {
        assertThrows(BudgetChangedException::class.java) { runBlocking { action() } }
    }

    @Test fun figuresFromOldDataDoNotReplaceNewerOnes() = runBlocking {
        val seen = budgets.budget()
        AddPaymentUseCase(budgets)(rent) // meanwhile
        refused { EditMonthUseCase(budgets)(seen.copy(salary = BigDecimal("9.00"))) }
        refused { UpdateBalancesUseCase(budgets)(emptyMap(), seen.version) }
        assertEquals(seen.salary, budgets.budget().salary)
        assertEquals(seen.accounts, budgets.budget().accounts)
        assertTrue(rent in budgets.budget().payments)
    }

    @Test fun aLineThatIsNoLongerThereIsReported() = runBlocking {
        AddPaymentUseCase(budgets)(rent)
        DeletePaymentUseCase(budgets)(rent)
        refused { DeletePaymentUseCase(budgets)(rent) }
    }
}
