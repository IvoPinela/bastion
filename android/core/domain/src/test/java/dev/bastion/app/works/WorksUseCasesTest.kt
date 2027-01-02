package dev.bastion.app.works

import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.offline.ExpenseSender
import dev.bastion.app.data.offline.ExpenseSubmitter
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.works.ExpenseLine
import dev.bastion.app.domain.works.NewExpense
import dev.bastion.app.domain.works.RoomInUseException
import dev.bastion.app.usecase.works.AddExpenseUseCase
import dev.bastion.app.usecase.works.DeleteRoomUseCase
import dev.bastion.app.usecase.works.GetWorksUseCase
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WorksUseCasesTest {
    private val house = House("h", "Home")
    private val repository = DemoWorksRepository()
    private val get = GetWorksUseCase(repository)

    @Test
    fun aRoomWithExpensesIsKept() {
        val room = runBlocking { get(house) }.expenses.first().lines.first().roomId!!
        assertThrows(RoomInUseException::class.java) {
            runBlocking { DeleteRoomUseCase(repository)(house.id, room) }
        }
    }

    @Test
    fun aNewMaterialIsCreatedWithTheExpense() = runBlocking {
        val before = get(house)
        val line = ExpenseLine(
            BigDecimal("10.00"), BigDecimal("23.00"), BigDecimal("2.30"), newMaterial = "Grout",
        )
        val submit = ExpenseSubmitter(ExpenseSender(repository, DemoBudgetRepository()))
        AddExpenseUseCase(submit)(house.id, NewExpense(LocalDate.now(), "Shop", listOf(line)))
        val after = get(house)
        assertEquals(before.materials.size + 1, after.materials.size)
        assertEquals(before.summary.house.spent.total + BigDecimal("12.30"), after.summary.house.spent.total)
    }
}
