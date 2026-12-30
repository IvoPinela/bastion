package dev.bastion.app.domain.property

import dev.bastion.app.domain.ZERO
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder

/* The same figures as client/core/finance.py and client/logic/search.py. */

enum class ValueSource { YOUR_ESTIMATE, SOLD, REFERENCE, ASKING }

/** Estimates: taxes on the sale (capital gains) are not included. */
data class Valuation(
    val paid: BigDecimal,
    val remaining: BigDecimal,
    /** Purchase price, purchase costs and works. */
    val invested: BigDecimal,
    val priceM2: BigDecimal?,
    val value: BigDecimal?,
    val source: ValueSource?,
    val appreciation: BigDecimal?,
    val saleFee: BigDecimal?,
    val profit: BigDecimal?,
)

internal fun total(amounts: Iterable<BigDecimal>): BigDecimal =
    amounts.fold(ZERO) { sum, amount -> sum + amount }

private fun median(values: List<BigDecimal>): BigDecimal? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle]
    else (sorted[middle - 1] + sorted[middle]).divide(BigDecimal(2), PRECISION)
}

fun pricePerM2(comparable: Comparable): BigDecimal? =
    if (comparable.areaM2.signum() > 0) comparable.price.divide(comparable.areaM2, PRECISION)
    else null

/**
 * The value is, in this order: your own figure; area times the median price per m² of
 * sold houses; area times the reference price; area times the median of asking prices.
 */
fun valuate(
    finance: Finance,
    payments: List<BigDecimal>,
    comparables: List<Comparable>,
    works: BigDecimal = ZERO,
): Valuation {
    val paid = total(payments)
    val sold = comparables.filter { it.sold }.mapNotNull(::pricePerM2)
    val asking = comparables.filter { !it.sold }.mapNotNull(::pricePerM2)

    var priceM2: BigDecimal? = null
    var source: ValueSource? = null
    var value: BigDecimal? = null
    if (finance.estimatedValue.signum() != 0) {
        value = finance.estimatedValue
        source = ValueSource.YOUR_ESTIMATE
    } else if (finance.areaM2.signum() != 0) {
        val candidates = listOf(
            median(sold) to ValueSource.SOLD,
            finance.referencePriceM2 to ValueSource.REFERENCE,
            median(asking) to ValueSource.ASKING,
        )
        for ((found, name) in candidates) {
            if (found != null && found.signum() != 0) {
                priceM2 = cents(found)
                source = name
                value = cents(found * finance.areaM2)
                break
            }
        }
    }

    val invested = finance.purchasePrice + finance.purchaseCosts + works
    var appreciation: BigDecimal? = null
    var saleFee: BigDecimal? = null
    var profit: BigDecimal? = null
    if (value != null) {
        val fee = cents((value * finance.saleFeeRate).divide(BigDecimal(100), PRECISION))
        saleFee = fee
        if (finance.purchasePrice.signum() != 0) {
            appreciation = value - finance.purchasePrice
            profit = value - fee - invested
        }
    }
    return Valuation(
        paid, (finance.purchasePrice - paid).max(ZERO), invested, priceM2, value, source,
        appreciation, saleFee, profit,
    )
}

fun yearlyCosts(costs: List<FixedCost>): BigDecimal = total(costs.map { it.yearly })

fun monthlyCosts(costs: List<FixedCost>): BigDecimal = perMonth(yearlyCosts(costs))

private val MARGIN = BigDecimal("0.15")
private val SIMILAR = BigDecimal("0.20")

fun priceRange(value: BigDecimal): Pair<BigDecimal, BigDecimal> =
    (value * (BigDecimal.ONE - MARGIN)).setScale(0, RoundingMode.HALF_EVEN) to
        (value * (BigDecimal.ONE + MARGIN)).setScale(0, RoundingMode.HALF_EVEN)

/** Price and area both within 20% of this house's. */
fun isSimilar(price: BigDecimal, area: BigDecimal, value: BigDecimal?, ownArea: BigDecimal):
    Boolean {
    if (value == null || value.signum() == 0 || ownArea.signum() == 0) return false
    return (price - value).abs() <= value * SIMILAR &&
        (area - ownArea).abs() <= ownArea * SIMILAR
}

private val PORTALS = listOf(
    "Idealista" to "idealista.pt",
    "RE/MAX" to "remax.pt",
    "ERA" to "era.pt",
    "Imovirtual" to "imovirtual.com",
    "SuperCasa" to "supercasa.pt",
    "Casa SAPO" to "casa.sapo.pt",
    "OLX" to "olx.pt",
    "CustoJusto" to "custojusto.pt",
)

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

/**
 * (label, address) of a search for houses like this one, on the map and each portal.
 * Empty without a place. Nothing is sent until the person opens one.
 */
fun searchLinks(type: PropertyType, typology: String, place: String): List<Pair<String, String>> {
    if (place.isEmpty()) return emptyList()
    val kind = when (type) {
        PropertyType.APARTMENT -> "apartamento"
        PropertyType.HOUSE -> "moradia"
        PropertyType.LAND -> "terreno"
        else -> "casa"
    }
    val what = listOf(kind, typology).filter { it.isNotEmpty() }.joinToString(" ")
    val maps = "Google Maps" to
        "https://www.google.com/maps/search/?api=1&query=" + encode("$what à venda $place")
    return listOf(maps) + PORTALS.map { (label, domain) ->
        label to "https://www.google.com/search?q=" + encode("site:$domain comprar $what $place")
    }
}
