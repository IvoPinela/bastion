package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.time.LocalDate

// The figures of a house that money screens read, and what it might be worth
// (client/core/finance.py). Zero means "not set".

data class Finance(
    val purchasePrice: BigDecimal = NIL,
    val purchaseCosts: BigDecimal = NIL,
    val areaM2: BigDecimal = NIL,
    val referencePriceM2: BigDecimal = NIL,
    val estimatedValue: BigDecimal = NIL,
    val saleFeeRate: BigDecimal = NIL,
)

data class Profile(
    val propertyType: String = "",
    val typology: String = "",
    val postalCode: String = "",
    val city: String = "",
    val municipality: String = "",
)

data class FixedCost(val kind: String, val amount: BigDecimal, val frequency: String) {
    val yearly: BigDecimal
        get() = amount * BigDecimal(
            when (frequency) {
                "monthly" -> 12
                "quarterly" -> 4
                else -> 1
            },
        )
}

data class Payment(val paidOn: LocalDate, val amount: BigDecimal)

data class Comparable(
    val id: String?,
    val description: String,
    val price: BigDecimal,
    val areaM2: BigDecimal,
    val sold: Boolean,
    val seenOn: LocalDate,
    val link: String = "",
    val location: String = "",
)

data class PropertyData(
    val finance: Finance = Finance(),
    val profile: Profile = Profile(),
    val costs: List<FixedCost> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val comparables: List<Comparable> = emptyList(),
)

data class ExpenseRow(val spentOn: LocalDate, val supplier: String, val net: BigDecimal,
                      val vat: BigDecimal) {
    val total: BigDecimal get() = net + vat
}

data class Valuation(
    /** Purchase price, purchase costs and works. */
    val invested: BigDecimal,
    val value: BigDecimal?,
)

private fun median(values: List<BigDecimal>): BigDecimal? {
    if (values.isEmpty()) return null
    val ordered = values.sorted()
    val middle = ordered.size / 2
    return if (ordered.size % 2 == 1) ordered[middle]
    else (ordered[middle - 1] + ordered[middle]).over(BigDecimal(2))
}

/**
 * The value is, in this order: the owner's own figure; area times the median price per m²
 * of sold houses; area times the reference price; area times the median asking price.
 */
fun valuate(data: PropertyData, works: BigDecimal = NIL): Valuation {
    val finance = data.finance
    val perM2 = data.comparables.filter { it.areaM2.signum() > 0 }
        .map { it.price.over(it.areaM2) to it.sold }
    var value: BigDecimal? = null
    if (finance.estimatedValue.signum() != 0) {
        value = finance.estimatedValue
    } else if (finance.areaM2.signum() != 0) {
        val found = listOf(
            median(perM2.filter { it.second }.map { it.first }),
            finance.referencePriceM2,
            median(perM2.filter { !it.second }.map { it.first }),
        ).firstOrNull { it != null && it.signum() != 0 }
        if (found != null) value = cents(cents(found) * finance.areaM2)
    }
    return Valuation(finance.purchasePrice + finance.purchaseCosts + works, value)
}
