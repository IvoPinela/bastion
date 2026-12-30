package dev.bastion.app.property

import dev.bastion.app.domain.property.INE_AVERAGE
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.domain.property.choose
import dev.bastion.app.domain.property.flows
import dev.bastion.app.domain.property.history
import dev.bastion.app.domain.property.indexFactor
import dev.bastion.app.domain.property.loanYears
import dev.bastion.app.domain.property.payback
import dev.bastion.app.domain.property.projection
import dev.bastion.app.domain.property.rentalYears
import dev.bastion.app.domain.property.saleCosts
import dev.bastion.app.domain.property.yields
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hand-checked cases of client/tests/test_invest.py. */
class InvestTest {
    private val rental = Rental(
        purchaseDate = LocalDate.of(2020, 1, 1), rent = d("600"), emptyMonths = d("1"),
        condominium = d("40"), imi = d("200"), insurance = d("120"), maintenance = d("300"),
        managementRate = d("10"),
    )

    @Test fun oneYearOfRentingByHand() {
        val found = flows(rental, loan = d("3000"))
        assertAmount("6600", found.rent)
        assertAmount("480", found.condominium)
        assertAmount("660", found.management)
        assertAmount("1760", found.costs)
        assertAmount("1210", found.tax)
        assertAmount("3630", found.operating)
        assertAmount("630", found.cash)
    }

    @Test fun aLossPaysNoTaxAndTheRentGrows() {
        assertAmount("0", flows(Rental(rent = d("10"), maintenance = d("500"))).tax)
        assertAmount("1452.00", flows(Rental(rent = d("100"), rentGrowth = d("10")), year = 3).rent)
    }

    @Test fun yieldsAndPaybackByHand() {
        val found = yields(rental, d("120000"))!!
        assertAmount("6.00", found.gross)
        assertAmount("3.03", found.net)
        assertNull(yields(rental, d("0")))
        assertAmount("33.1", payback(d("120000"), d("3630")))
        assertNull(payback(d("120000"), d("-1")))
    }

    @Test fun ineAverageAndIndex() {
        assertAmount("10.2", INE_AVERAGE)
        val found = indexFactor(LocalDate.of(2024, 1, 1), LocalDate.of(2026, 1, 1))
        assertAmount("1.283016", found)
    }

    @Test fun historyAndProjection() {
        val start = LocalDate.of(2024, 1, 1)
        val today = LocalDate.of(2026, 1, 1)
        val past = history(d("100000"), start, today)
        assertAmount("100000.00", past.first().value)
        assertAmount("128301.60", past.last().value)
        assertAmount("0", past.last().x)
        val typed = history(d("100000"), start, today, d("150000"))
        assertAmount("150000.00", typed.last().value)
        assertTrue(typed[1].value > d("100000") && typed[1].value < d("150000"))
        val ahead = projection(d("100000"), d("10"), 2)
        assertAmount("110000", ahead[1])
        assertAmount("121000", ahead[2])
        assertAmount("90", projection(d("100"), d("-10"), 1)[1])
    }

    @Test fun gainTaxByHand() {
        val found = saleCosts(d("200000"), d("5"), d("150000"), d("5000"), d("15000"), d("35"))
        assertAmount("10000", found.fee)
        assertAmount("3500", found.tax)
        assertAmount("0", saleCosts(d("100"), d("0"), d("150"), d("0"), d("0"), d("35")).tax)
    }

    @Test fun loanPaymentsFollowTheSchedule() {
        val loan = Loan(d("1200"), RateType.FIXED, d("12"), d("0"), 2, insurance = d("10"))
        val found = loanYears(loan, 2)
        assertAmount("1238.03", found[0].first)
        assertAmount("0", found[0].second)
        assertAmount("0", found[1].first)
        assertAmount("0", loanYears(null, 1)[0].first)
    }

    @Test fun rentOrSellByHand() {
        val simple = Rental(rent = d("100"), taxRate = d("0"), saleTaxRate = d("0"),
            otherReturn = d("10"), years = 2)
        val years = rentalYears(simple)
        assertAmount("1200", years[0].cumulative)
        assertAmount("2400", years[1].cumulative)
        val values = listOf(d("1000"), d("1000"), d("1000"))
        val found = choose(simple, years, values, d("400"), d("0"), d("1000"), d("0"), d("0"))
        assertAmount("660", found[0].sellNow)
        assertAmount("2200", found[0].rentThenSell)
        assertAmount("726", found[1].sellNow)
        assertAmount("3400", found[1].rentThenSell)
    }

    @Test fun sameFiguresAsTheDesktopDemo() {
        val demo = Rental(
            purchaseDate = LocalDate.of(2021, 6, 1), rent = d("750.00"), emptyMonths = d("1"),
            condominium = d("35.00"), imi = d("240.00"), insurance = d("180.00"),
            maintenance = d("400.00"),
        )
        val loan = Loan(d("98500.00"), RateType.VARIABLE, d("2.150"), d("0.900"), 336, d("32.00"))
        val past = history(d("145000"), LocalDate.of(2021, 6, 1), LocalDate.of(2026, 12, 30))
        assertEquals(7, past.size)
        assertAmount("275015.64", past.last().value)
        val base = projection(past.last().value, d("2"), 10)
        assertAmount("335242.53", base.last())
        assertAmount("726395.82", projection(past.last().value, INE_AVERAGE, 10).last())
        val years = rentalYears(demo, loan)
        assertAmount("1752.50", years[0].flows.tax)
        assertAmount("-361.98", years[0].flows.cash)
        assertAmount("-3619.80", years.last().cumulative)
        assertAmount("72449.44", years.last().balance)
        val last = choose(demo, years, base, loan.capital, d("5"), d("145000"), d("6200"),
            d("8345")).last()
        assertAmount("176710.16", last.sellNow)
        assertAmount("214597.46", last.rentThenSell)
        val costs = saleCosts(past.last().value, d("5"), d("145000"), d("6200"), d("8345"), d("35"))
        assertAmount("13750.78", costs.fee)
        assertAmount("17800.98", costs.tax)
    }
}
