package dev.bastion.app.finance

import dev.bastion.app.domain.finance.*
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun d(text: String) = BigDecimal(text)

class ForecastTest {
    @Test fun sumsByHand() {
        val (building, land) = estimate(d("100"), d("2000"), d("5"), d("50"), d("100"))
        same("210000", building)
        same("5000", land)
        same("5440", CondoWork(null, "Roof", 2027, false, d("64000"), d("8.5")).myPart)
        same("1500", CondoWork(null, "Roof", 2027, false, d("18000"), d("0"), payers = 12).myPart)
        val years = equity(d("100000"), d("10"), List(13) { d("60000") })
        same("110000", years[1].value)
        same("50000", years[1].yours)
        same("0", years.last().debt)
    }

    @Test fun euriborStress() {
        val found = stress(d("120000"), d("2"), d("1"), 120, d("1"))
        same("4", found.annualRate)
        assertEquals(
            instalment(d("120000"), d("4"), 120) - instalment(d("120000"), d("3"), 120),
            found.monthDifference)
        same("0", stress(d("1000"), d("0"), d("1"), 10, d("-2")).annualRate)
        same("0", stress(d("1000"), d("2"), d("1"), 10, d("0")).monthDifference)
    }

    @Test fun theLoanIsPaidOffExactly() {
        same("599.55", instalment(d("100000"), d("6"), 360))
        same("100", instalment(d("1200"), d("0"), 12))
        val plan = loanPlan(d("100000"), d("6"), 360)
        assertEquals(360, plan.months)
        same("0", plan.schedule.last().balance)
        same("100000", plan.schedule.fold(BigDecimal.ZERO) { sum, m -> sum + m.principal })
    }

    @Test fun valueFollowsTheOrderOfSources() {
        val day = LocalDate.of(2027, 1, 1)
        val data = PropertyData(
            finance = Finance(purchasePrice = d("145000"), areaM2 = d("100")),
            comparables = listOf(Comparable(null, "a", d("200000"), d("100"), false, day),
                Comparable(null, "b", d("150000"), d("100"), true, day)))
        same("150000", valuate(data).value)
        assertNull(valuate(PropertyData()).value)
        same("90000", valuate(PropertyData(Finance(estimatedValue = d("90000")))).value)
    }

    @Test fun rentingFlowsAndTax() {
        val rental = Rental(rent = d("750"), emptyMonths = d("1"), condominium = d("35"),
            imi = d("240"), insurance = d("180"), maintenance = d("400"))
        val first = flows(rental)
        same("8250", first.rent)
        same("420", first.condominium)
        same("1752.50", first.tax)
        same("5257.50", first.operating)
        same("10.2", INE_AVERAGE)
        assertEquals(rental.years, rentalYears(rental).size)
    }

    @Test fun saleTaxesHalfOfTheGain() {
        val (fee, tax) = saleCosts(d("200000"), d("5"), d("145000"), d("6200"), d("0"), d("35"))
        same("10000", fee)
        same("6790", tax)
    }

    @Test fun historyEndsAtTheValueOfToday() {
        val points = history(d("100000"), LocalDate.of(2021, 1, 1), LocalDate.of(2026, 1, 1),
            d("150000"))
        assertEquals(6, points.size)
        same("100000", points.first().second)
        same("150000", points.last().second)
        assertTrue(points.first().first.signum() < 0)
    }
}
