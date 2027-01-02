package dev.bastion.app

import dev.bastion.app.domain.Candidate
import dev.bastion.app.domain.DueAlert
import dev.bastion.app.domain.NearLimit
import dev.bastion.app.domain.NotifyKind
import dev.bastion.app.domain.decide
import dev.bastion.app.domain.dueSoon
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.Limit
import dev.bastion.app.domain.finance.Movement
import dev.bastion.app.domain.nearlySpent
import dev.bastion.app.domain.notifyKind
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyTest {
    private val today = LocalDate.of(2027, 1, 10)
    private val all = NotifyKind.entries.toSet()

    private fun reminder(title: String, days: Long) =
        DueAlert("reminder", today.plusDays(days), title)

    private fun spent(amount: String, category: String, description: String = "",
                      on: LocalDate = today) =
        Movement(on, BigDecimal(amount), category, description)

    @Test
    fun insuranceIsAReminderNamedAfterIt() {
        assertEquals(NotifyKind.INSURANCE, notifyKind(reminder("Home insurance", 1)))
        assertEquals(NotifyKind.INSURANCE, notifyKind(reminder("Seguro da casa", 1)))
        assertEquals(NotifyKind.DEADLINES, notifyKind(reminder("Boiler service", 1)))
        assertEquals(NotifyKind.RENT, notifyKind(DueAlert("rent", today)))
        assertEquals(NotifyKind.IMI, notifyKind(DueAlert("imi", today)))
        assertEquals(NotifyKind.DEADLINES, notifyKind(DueAlert("contract_end", today)))
    }

    @Test
    fun insuranceIsToldEarlierThanTheRest() {
        assertTrue(dueSoon(reminder("Insurance", 30), today))
        assertFalse(dueSoon(reminder("Insurance", 31), today))
        assertTrue(dueSoon(reminder("Boiler", 7), today))
        assertFalse(dueSoon(reminder("Boiler", 8), today))
        assertTrue(dueSoon(DueAlert("rent", today.minusDays(2)), today))
    }

    @Test
    fun aLimitIsNearlySpentFromEightyPercent() {
        val budget = Budget(
            limits = listOf(Limit("food", BigDecimal("100")), Limit("health", BigDecimal("100")),
                Limit("electricity", BigDecimal("50"))),
            movements = listOf(
                spent("80", "food"), spent("79.99", "health"),
                spent("60", "bills", "EDP"),
                spent("90", "health", on = today.minusMonths(1)),
            ),
        )
        assertEquals(
            listOf(NearLimit("food", 80), NearLimit("electricity", 120)),
            nearlySpent(budget, YearMonth.from(today)),
        )
    }

    @Test
    fun theSameNewsIsShownOnce() {
        val list = listOf(Candidate("a", NotifyKind.RENT))
        val first = decide(list, emptySet(), all)
        assertEquals(setOf("a"), first.show)
        assertEquals(emptySet<String>(), decide(list, first.remember, all).show)
    }

    @Test
    fun aKindThatIsOffIsNotCountedAsTold() {
        val list = listOf(Candidate("a", NotifyKind.RENT), Candidate("b", NotifyKind.IMI))
        val told = decide(list, emptySet(), setOf(NotifyKind.IMI))
        assertEquals(setOf("b"), told.show)
        assertEquals(setOf("b"), told.remember)
        assertEquals(setOf("a"), decide(list, told.remember, all).show)
        // Turned off after it was told, and on again: not repeated.
        assertEquals(setOf("b"), decide(list, setOf("b"), emptySet()).remember)
    }

    @Test
    fun whatCouldNotBeReadIsRemembered() {
        val told = decide(emptyList(), setOf("net|h|1", "due|h|old"), all, listOf("net|h|"))
        assertEquals(setOf("net|h|1"), told.remember)
    }
}
