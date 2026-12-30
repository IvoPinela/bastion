package dev.bastion.app.domain.finance

import java.math.BigDecimal

// Price per m² with land, value over time, Euribor scenarios and condominium works:
// client/logic/outlook.py and stress.py. Every result is an estimate.

data class Factors(
    val landM2: BigDecimal = NIL,
    val landPriceM2: BigDecimal = NIL,
    /** Typed by the owner, normally the INE median of the municipality. */
    val medianPriceM2: BigDecimal = NIL,
    val medianSource: String = "",
    val adjustment: BigDecimal = NIL,
    val atticM2: BigDecimal = NIL,
    val atticPriceM2: BigDecimal = NIL,
    val outdoorM2: BigDecimal = NIL,
    val outdoorPriceM2: BigDecimal = NIL,
)

data class CondoWork(
    val id: String?,
    val title: String,
    val year: Int,
    val done: Boolean,
    val totalCost: BigDecimal,
    /** The owner's permilage as a percentage. */
    val shareRate: BigDecimal,
    /** 1 to 12, or 0 when unknown. */
    val month: Int = 0,
    /** How many owners split the cost, or 0 when unknown. */
    val payers: Int = 0,
) {
    /** By the owner's share if it is known, else split evenly between the payers. */
    val myPart: BigDecimal
        get() = when {
            shareRate.signum() > 0 -> cents((totalCost * shareRate).over(HUNDRED))
            payers > 0 -> cents(totalCost.over(payers.toBigDecimal()))
            else -> NIL
        }
}

/**
 * (building, land). [adjustment] is a percentage for what the median misses. The attic is
 * part of the building and the outdoor area part of the land, each at its own price.
 */
fun estimate(area: BigDecimal, priceM2: BigDecimal, adjustment: BigDecimal, land: BigDecimal,
             landPriceM2: BigDecimal): Pair<BigDecimal, BigDecimal> =
    cents(area * priceM2 * (BigDecimal.ONE + adjustment.over(HUNDRED))) to
        cents(land * landPriceM2)

data class PriceEstimate(val medianPriceM2: BigDecimal, val building: BigDecimal,
                         val land: BigDecimal, val attic: BigDecimal, val outdoor: BigDecimal) {
    val total: BigDecimal get() = building + land + attic + outdoor
}

fun priceEstimate(finance: Finance, factors: Factors): PriceEstimate {
    val median = if (factors.medianPriceM2.signum() != 0) factors.medianPriceM2
    else finance.referencePriceM2
    val (building, land) = estimate(finance.areaM2, median, factors.adjustment,
        factors.landM2, factors.landPriceM2)
    return PriceEstimate(median, building, land,
        cents(factors.atticM2 * factors.atticPriceM2),
        cents(factors.outdoorM2 * factors.outdoorPriceM2))
}

data class OutlookYear(val number: Int, val value: BigDecimal, val debt: BigDecimal) {
    val yours: BigDecimal get() = value - debt
}

private val REPORT_YEARS = listOf(0, 1, 2, 5, 10, 20)
private const val HORIZON = 30

private fun yearAt(number: Int, valueNow: BigDecimal, rate: BigDecimal,
                   balances: List<BigDecimal>) = OutlookYear(
    number, cents(valueNow * growth(rate, number)), balances.getOrNull(number * 12) ?: NIL,
)

/** Value growing at [rate] percent a year against the loan's monthly balances. */
fun equity(valueNow: BigDecimal, rate: BigDecimal, balances: List<BigDecimal>): List<OutlookYear> =
    REPORT_YEARS.map { yearAt(it, valueNow, rate, balances) }

/** One entry for today and for each year. */
fun timeline(valueNow: BigDecimal, rate: BigDecimal, balances: List<BigDecimal>,
             years: Int = HORIZON): List<OutlookYear> =
    (0..years).map { yearAt(it, valueNow, rate, balances) }

fun balancesOf(loan: Loan?): List<BigDecimal> =
    if (loan == null || !loan.owes) listOf(NIL)
    else loanPlan(loan.capital, loan.annualRate, loan.months).balances()

val STRESS_STEPS = listOf("-1", "0", "0.5", "1", "2", "3").map(::BigDecimal)

data class Stress(
    /** Percentage points added to the Euribor. */
    val delta: BigDecimal,
    val annualRate: BigDecimal,
    val instalment: BigDecimal,
    val monthDifference: BigDecimal,
) {
    val yearDifference: BigDecimal get() = monthDifference * TWELVE
}

/** A new Euribor of rate + [delta] over the capital and months left. */
fun stress(capital: BigDecimal, rate: BigDecimal, spread: BigDecimal, months: Int,
           delta: BigDecimal): Stress {
    val new = (rate + delta + spread).max(BigDecimal.ZERO)
    val now = instalment(capital, (rate + spread).max(BigDecimal.ZERO), months)
    val paid = instalment(capital, new, months)
    return Stress(delta, new, paid, paid - now)
}
