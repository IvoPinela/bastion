package dev.bastion.app.works

import dev.bastion.app.domain.works.ExpenseForm
import dev.bastion.app.domain.works.Field
import dev.bastion.app.domain.works.FieldKey
import dev.bastion.app.domain.works.LineForm
import dev.bastion.app.domain.works.computeVat
import dev.bastion.app.domain.works.parseEuros
import dev.bastion.app.domain.works.validate
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorksRulesTest {
    @Test
    fun amountsAreReadAsTheDesktopDoes() {
        assertEquals(BigDecimal("1234.50"), parseEuros("1.234,50"))
        assertEquals(BigDecimal("1234.50"), parseEuros("1,234.50"))
        assertEquals(BigDecimal("12.50"), parseEuros(" 12,5 € "))
        assertNull(parseEuros("1.234"))
        assertNull(parseEuros("-3"))
    }

    @Test
    fun vatRoundsHalfUp() {
        assertEquals(BigDecimal("0.12"), computeVat(BigDecimal("0.50"), BigDecimal("23.00")))
    }

    @Test
    fun formKeepsTheVatOfTheInvoiceAndReportsBadFields() {
        val day = LocalDate.of(2026, 1, 1)
        val good = ExpenseForm("h", day, "Shop", lines = listOf(LineForm("100", vat = "22,99")))
        assertEquals(BigDecimal("22.99"), validate(good).expense?.lines?.single()?.vat)
        val bad = validate(ExpenseForm("h", day))
        assertNull(bad.expense)
        assertEquals(setOf(FieldKey(Field.SUPPLIER), FieldKey(Field.AMOUNT, 0)), bad.errors)
    }
}
