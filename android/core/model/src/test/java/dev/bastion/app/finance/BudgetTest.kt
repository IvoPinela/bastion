package dev.bastion.app.finance

import dev.bastion.app.domain.finance.*
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun d(text: String) = BigDecimal(text)

internal fun same(expected: String, actual: BigDecimal?) {
    assertTrue("expected $expected, got $actual",
        actual != null && BigDecimal(expected).compareTo(actual) == 0)
}

class BudgetTest {
    private val housing = Housing(loan = d("500"), condominium = d("40"))
    private val base = Budget(salary = d("1500"), mealDay = d("10"), mealDays = 20,
        flex = d("100"), food = d("250"), flexSpending = d("60"), other = d("100"),
        holiday = d("1200"), christmas = d("1200"))

    @Test fun cardPaysOnlyFoodAndFlexOnlyItsThings() {
        val plan = monthPlan(base, housing, 1)
        same("1500", plan.moneyIn)
        same("690", plan.moneyOut)
        same("810", plan.left)
        same("0", plan.cardLeft)
        same("40", plan.flexLeft)
        val cash = monthPlan(base.copy(mealMode = "cash"), housing, 6)
        same("2900", cash.moneyIn)
        same("250", cash.foodFromMoney)
        same("1010", averageLeft(base, housing))
    }

    @Test fun aSalaryIsConfirmedOnce() {
        val plan = monthPlan(base, housing, 1)
        val split = proposeSplit(plan, 25)
        same("202.50", split.savings)
        same("607.50", split.free)
        val done = confirmSalary(base, plan, split, LocalDate.of(2027, 1, 25))
        same("1297.50", balanceOf(done, "main"))
        same("200", balanceOf(done, "meal"))
        assertEquals(done, confirmSalary(done, plan, split, LocalDate.of(2027, 1, 31)))
    }

    @Test fun certificatesEmergencyAndSimulations() {
        val new = Certificate("aforro", "F", d("1000"), LocalDate.of(2027, 1, 1), d("2.5"))
        same("18", netInterest(new))
        val money = base.copy(certificates = listOf(new),
            accounts = listOf(Account("savings", d("500")), Account("meal", d("90"))))
        same("500", emergencyMoney(money, LocalDate.of(2027, 1, 2)))
        same("1500", emergencyMoney(money, LocalDate.of(2027, 6, 1)))
        same("2.0", monthsCovered(d("1780"), monthlyNeeds(base, housing)))
        assertEquals(3, monthsToGoal(d("1000"), d("100"), d("400")))
        assertNull(monthsToGoal(d("1000"), d("100"), d("0")))
        assertTrue(euriborUp(d("100000"), d("3"), 360, d("1")).signum() > 0)
        same("280", roomRent(d("400"), d("25"), d("20")))
        val found = amortiseOrSave(d("100000"), d("4"), 240, FIXED, d("5000"), d("2"),
            LocalDate.of(2027, 1, 1))
        assertTrue(found.amortise > found.save && found.save.signum() > 0)
    }

    @Test fun paymentsFollowTheMonths() {
        val due = listOf(Due("Rent", d("1"), 31), Due("Insurance", d("2"), 5, 2))
        val found = upcoming(due, LocalDate.of(2027, 1, 30), 40)
        assertEquals(
            listOf(Triple(LocalDate.of(2027, 1, 31), "Rent", true),
                Triple(LocalDate.of(2027, 2, 5), "Insurance", true),
                Triple(LocalDate.of(2027, 2, 28), "Rent", false)),
            found.map { Triple(it.on, it.name, it.soon) })
    }

    @Test fun accountNumbersAreRefused() {
        assertTrue(isValid(base))
        assertFalse(isValid(base.copy(payments = listOf(Due("1234 5678 9012", d("1"), 1)))))
    }

    @Test fun housingFromCostsAndLoan() {
        val costs = listOf(FixedCost("condominium", d("45"), "monthly"),
            FixedCost("property_tax", d("240"), "yearly"),
            FixedCost("water", d("30"), "quarterly"),
            FixedCost("mortgage", d("400"), "monthly"))
        val without = housingOf(costs, null)
        same("400", without.loan)
        same("45", without.condominium)
        same("20", without.imi)
        same("10", without.other)
        val loan = Loan(d("1200"), FIXED, d("0"), d("0"), 12, insurance = d("32"))
        val with = housingOf(costs, loan)
        same("100", with.loan)
        same("32", with.insurance)
    }
}
