package dev.bastion.app.works

import dev.bastion.app.domain.works.ExpenseForm
import dev.bastion.app.domain.works.InvoiceSuggestion
import dev.bastion.app.domain.works.LineForm
import dev.bastion.app.domain.works.SuggestedLine
import dev.bastion.app.domain.works.validate
import dev.bastion.app.domain.works.withInvoice
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceTest {
    private val today = LocalDate.of(2027, 1, 2)
    private val found = InvoiceSuggestion(
        supplier = "Ribeiro",
        date = LocalDate.of(2026, 12, 14),
        lines = listOf(SuggestedLine("100.00", "23"), SuggestedLine("10.00", "6")),
    )

    @Test
    fun anEmptyFormIsFilledAndKeepsTheRoom() {
        val filled = ExpenseForm("h", today, lines = listOf(LineForm(roomId = "r"))).withInvoice(found)
        assertTrue(filled.complete)
        assertEquals("Ribeiro", filled.form.supplier)
        assertEquals(found.date, filled.form.spentOn)
        assertEquals(listOf("r", "r"), filled.form.lines.map { it.roomId })
        assertNotNull(validate(filled.form).expense)
    }

    @Test
    fun typedFieldsAreNeverReplaced() {
        for (typed in listOf(LineForm(amount = "5"), LineForm(rate = "6", rateChosen = true))) {
            val form = ExpenseForm(
                "h", today, supplier = "Mine", dateChosen = true, lines = listOf(typed),
            )
            val filled = form.withInvoice(found)
            assertFalse(filled.complete)
            assertEquals(form, filled.form)
        }
    }
}
