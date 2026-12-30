package dev.bastion.app.property

import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.addMonths
import dev.bastion.app.domain.property.applyChange
import dev.bastion.app.domain.property.checkedLoan
import dev.bastion.app.domain.property.compareRepayment
import dev.bastion.app.domain.property.defaultFeeRate
import dev.bastion.app.domain.property.instalment
import dev.bastion.app.domain.property.plan
import dev.bastion.app.domain.property.progress
import dev.bastion.app.domain.property.stress
import dev.bastion.app.domain.property.timeline
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The hand-checked cases of client/tests/test_loan.py. */
class LoanTest {
    @Test fun publishedInstalments() {
        assertAmount("421.60", instalment(d("100000"), d("3"), 360))
        assertAmount("1199.10", instalment(d("200000"), d("6"), 360))
    }

    @Test fun twoMonthScheduleByHand() {
        val found = plan(d("1200"), d("12"), 2)
        assertAmount("609.01", found.instalment)
        assertAmount("12.00", found.schedule[0].interest)
        assertAmount("597.01", found.schedule[0].principal)
        assertAmount("602.99", found.schedule[0].balance)
        assertAmount("6.03", found.schedule[1].interest)
        assertAmount("602.99", found.schedule[1].principal)
        assertAmount("0", found.schedule[1].balance)
        assertAmount("18.03", found.interest)
    }

    @Test fun zeroRateAndTheLastMonthAbsorbsRounding() {
        val found = plan(d("1000"), d("0"), 3)
        assertEquals(listOf("333.33", "333.33", "333.34"),
            found.schedule.map { it.payment.toPlainString() })
        assertAmount("0", found.interest)
    }

    @Test fun aLongerLoan() {
        val found = plan(d("98500"), d("3.05"), 336)
        assertAmount("436.29", found.instalment)
        assertAmount("48091.38", found.interest)
        assertEquals(336, found.months)
    }

    @Test fun earlyRepaymentByHand() {
        val found = compareRepayment(d("1200"), d("12"), 2, d("600"), d("0.5"), d("10"))
        assertAmount("3.12", found.fee)
        val shorter = found.shorterTerm
        assertEquals(1, shorter.plan.months)
        assertAmount("606.00", shorter.plan.schedule[0].payment)
        assertAmount("12.03", shorter.interestSaved)
        assertAmount("8.91", shorter.netSaving)
        assertAmount("10", shorter.insuranceSaved)
        val lower = found.lowerInstalment
        assertEquals(2, lower.plan.months)
        assertAmount("304.51", lower.plan.instalment)
        assertAmount("9.02", lower.interestSaved)
        assertAmount("5.90", lower.netSaving)
        assertAmount("0", lower.insuranceSaved)
    }

    @Test fun sameFiguresAsTheDesktop() {
        val found = compareRepayment(d("98500"), d("3.05"), 336, d("10000"), d("0.5"), d("32"))
        assertAmount("52.00", found.fee)
        assertEquals(286, found.shorterTerm.plan.months)
        assertAmount("12021.13", found.shorterTerm.interestSaved)
        assertAmount("1600", found.shorterTerm.insuranceSaved)
        assertAmount("391.99", found.lowerInstalment.plan.instalment)
        assertAmount("4880.94", found.lowerInstalment.interestSaved)
    }

    @Test fun fullRepaymentAndBadAmounts() {
        val found = compareRepayment(d("1000"), d("3"), 12, d("1000"), d("2"))
        assertAmount("20.80", found.fee)
        assertEquals(0, found.shorterTerm.plan.months)
        assertEquals(0, found.lowerInstalment.plan.months)
        for (amount in listOf("0", "1000.01")) {
            assertThrows(IllegalArgumentException::class.java) {
                compareRepayment(d("1000"), d("3"), 12, d(amount), d("0"))
            }
        }
    }

    @Test fun defaultFeeFollowsTypeAndDate() {
        assertAmount("0.5", defaultFeeRate(RateType.VARIABLE, LocalDate.of(2026, 12, 31)))
        assertAmount("0", defaultFeeRate(RateType.VARIABLE, LocalDate.of(2027, 1, 1)))
        assertAmount("2", defaultFeeRate(RateType.FIXED, LocalDate.of(2027, 1, 1)))
    }

    @Test fun paidAndOwedAfterSomeMonths() {
        val found = progress(plan(d("1200"), d("12"), 2), 1)
        assertAmount("597.01", found.repaid)
        assertAmount("12.00", found.interest)
        assertAmount("602.99", found.owed)
    }

    @Test fun monthsAheadKeepTheCalendar() {
        assertEquals(1 to 2027, addMonths(LocalDate.of(2026, 12, 31), 1))
        assertEquals(2 to 2027, addMonths(LocalDate.of(2026, 12, 31), 2))
    }

    @Test fun checksAndChangesOfConditions() {
        val fixed = Loan(d("10"), RateType.FIXED, d("3"), d("1"), 12)
        assertAmount("3", checkedLoan(fixed)?.annualRate)
        assertNull(checkedLoan(fixed.copy(months = 0)))
        val variable = Loan(d("1000"), RateType.VARIABLE, d("2"), d("1"), 12)
        val (after, change) =
            applyChange(variable, LocalDate.of(2026, 1, 1), RateType.VARIABLE, d("-4"), d("1"))!!
        assertAmount("0", after.annualRate)
        assertAmount("3", change.previousRate)
    }

    @Test fun whatIfTheEuriborMoves() {
        val found = stress(d("98500"), d("2.150"), d("0.900"), 336, d("1"))
        assertAmount("490.58", found.instalment)
        assertAmount("54.29", found.monthDifference)
    }

    @Test fun valueAgainstDebt() {
        val balances = plan(d("1200"), d("0"), 24).balances()
        val found = timeline(d("1000"), d("10"), balances, 2)
        assertAmount("1100.00", found[1].value)
        assertAmount("600", found[1].debt)
        assertAmount("1210.00", found[2].value)
        assertAmount("0", found[2].debt)
    }
}
