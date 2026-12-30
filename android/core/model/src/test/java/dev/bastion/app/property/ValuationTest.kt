package dev.bastion.app.property

import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.Finance
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.ValueSource
import dev.bastion.app.domain.property.isPostalCode
import dev.bastion.app.domain.property.isSimilar
import dev.bastion.app.domain.property.monthlyCosts
import dev.bastion.app.domain.property.parseMoney
import dev.bastion.app.domain.property.parseRate
import dev.bastion.app.domain.property.priceRange
import dev.bastion.app.domain.property.valuate
import dev.bastion.app.domain.property.yearlyCosts
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValuationTest {
    private fun house(price: String, area: String, sold: Boolean) =
        Comparable(null, "x", d(price), d(area), sold, LocalDate.of(2026, 1, 1))

    private val finance = Finance(
        purchasePrice = d("145000"), purchaseCosts = d("6200"), areaM2 = d("95"),
        saleFeeRate = d("5"),
    )

    @Test fun soldHousesComeFirstAndProfitTakesFeeAndCostsOff() {
        val comparables = listOf(house("100000", "100", true), house("300000", "100", true),
            house("500000", "100", false))
        val found = valuate(finance, listOf(d("14500"), d("101500")), comparables, d("1000"))
        assertEquals(ValueSource.SOLD, found.source)
        assertAmount("2000.00", found.priceM2)
        assertAmount("190000.00", found.value)
        assertAmount("116000", found.paid)
        assertAmount("29000", found.remaining)
        assertAmount("152200", found.invested)
        assertAmount("9500.00", found.saleFee)
        assertAmount("45000", found.appreciation)
        assertAmount("28300", found.profit)
    }

    @Test fun orderOfSources() {
        val asking = listOf(house("200000", "100", false))
        assertEquals(ValueSource.ASKING, valuate(finance, emptyList(), asking).source)
        val reference = finance.copy(referencePriceM2 = d("1500"))
        assertEquals(ValueSource.REFERENCE, valuate(reference, emptyList(), asking).source)
        val typed = reference.copy(estimatedValue = d("123456"))
        assertEquals(ValueSource.YOUR_ESTIMATE, valuate(typed, emptyList(), asking).source)
        assertNull(valuate(Finance(), emptyList(), asking).value)
    }

    @Test fun costsPerYearAndMonth() {
        val costs = listOf(
            FixedCost(null, CostKind.CONDOMINIUM, d("45"), Frequency.MONTHLY),
            FixedCost(null, CostKind.WATER, d("10"), Frequency.QUARTERLY),
            FixedCost(null, CostKind.PROPERTY_TAX, d("240"), Frequency.YEARLY),
        )
        assertAmount("820", yearlyCosts(costs))
        assertAmount("68.33", monthlyCosts(costs))
    }

    @Test fun similarHousesAndPriceRange() {
        assertTrue(isSimilar(d("110"), d("90"), d("100"), d("100")))
        assertFalse(isSimilar(d("130"), d("100"), d("100"), d("100")))
        assertFalse(isSimilar(d("100"), d("100"), null, d("100")))
        val (low, high) = priceRange(d("200000"))
        assertAmount("170000", low)
        assertAmount("230000", high)
    }

    @Test fun typedFigures() {
        assertAmount("1234.50", parseMoney("1,234.50"))
        assertAmount("1234.50", parseMoney("1.234,50"))
        assertAmount("12.50", parseMoney("€ 12,50"))
        assertNull(parseMoney("1.234"))
        assertNull(parseMoney("-1"))
        assertAmount("-0.488", parseRate("-0,488%"))
        assertNull(parseRate("1.2345"))
        assertTrue(isPostalCode("1000-001"))
        assertFalse(isPostalCode("1000001"))
    }
}
