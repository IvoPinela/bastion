package dev.bastion.app.finance

import dev.bastion.app.domain.finance.Account
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.addMovements
import dev.bastion.app.domain.finance.grow
import dev.bastion.app.domain.finance.billSpent
import dev.bastion.app.domain.finance.readStatement
import dev.bastion.app.domain.finance.recurring
import dev.bastion.app.domain.finance.subdivisions
import dev.bastion.app.domain.finance.snapshot
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WealthTest {
    private fun d(text: String) = BigDecimal(text)

    @Test fun statementWithADebitColumn() {
        val found = readStatement(
            "Data mov.;Data valor;Descrição;Débito;Crédito;Saldo\n" +
                "02-01-2027;02-01-2027;COMPRA CONTINENTE 123456789012;84,30;;1.200,00\n" +
                "03-01-2027;03-01-2027;ORDENADO;;1.450,00;2.650,00\n",
        )
        assertEquals(listOf(d("84.30") to "food"), found.map { it.amount to it.category })
        assertFalse("123456789012" in found[0].description)
    }

    @Test fun statementWithSignsAndCopiedText() {
        val found = readStatement("01/01/2027  Uber Eats  -12,50 €\n02/01/2027  Salario  900,00 €")
        assertEquals(listOf(d("12.50") to "leisure"), found.map { it.amount to it.category })
    }

    @Test fun pastingTwiceAddsNothing() {
        val rows = readStatement("2027-01-01;Cafe;1,00\n2027-01-01;Cafe;1,00")
        val (first, count) = addMovements(Budget(), rows)
        assertEquals(2, count)
        assertEquals(0, addMovements(first, rows).second)
    }

    @Test fun historyAndGrowth() {
        val budget = Budget(accounts = listOf(Account("main", d("100.00"))))
        val kept = snapshot(snapshot(budget, LocalDate.of(2027, 1, 1)), LocalDate.of(2027, 1, 20))
        assertEquals(1, kept.history.size)
        assertEquals(d("1126.83"), grow(d("1000"), d("0"), d("12"), 1).final)
        assertEquals(d("1091.32"), grow(d("1000"), d("0"), d("12"), 1).net)
    }

    @Test fun subdivisionsAndRepeats() {
        val rows = readStatement(
            "2027-01-02;Lidl;20,00\n2027-01-04;Netflix;11,99\n2026-12-04;Netflix;11,99")
        val budget = addMovements(Budget(), rows).first
        assertEquals(listOf("supermarket" to d("20.00")), subdivisions(budget, "2027-01", "food"))
        assertEquals(listOf("Netflix" to d("11.99")), recurring(budget))
    }

    @Test fun billsAreFoundByName() {
        val budget = addMovements(Budget(), readStatement(
            "2027-01-02;Ginasio Solinca;34,90\n2027-01-04;ChatGPT;20,00")).first
        assertEquals(d("34.90"), billSpent(budget, "2027-01", "gym"))
        assertEquals(d("20.00"), billSpent(budget, "2027-01", "ai"))
    }
}
