package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow

// Value over time, renting and selling of a home in Portugal: client/logic/invest.py,
// with the official figures checked on 30 December 2026. Everything here is an estimate.

private val INE_ANNUAL: Map<Int, BigDecimal> = (2016..2025).zip(
    listOf("7.1", "9.2", "10.3", "9.6", "8.8", "9.4", "12.6", "8.2", "9.1", "17.6")
        .map(::BigDecimal),
).toMap()

/** 3rd quarter of 2026 against the 3rd quarter of 2025. */
private val INE_LATEST = BigDecimal("15.2")
val INE_AVERAGE: BigDecimal = INE_ANNUAL.values.total()
    .over(INE_ANNUAL.size.toBigDecimal()).setScale(1, RoundingMode.HALF_UP)
private val ECB_TARGET = BigDecimal("2")
val MODERATE_RENT = BigDecimal("2300")

/** Contract type to IRS autonomous rate, percent. */
val CONTRACT_RATES: Map<String, BigDecimal> = linkedMapOf(
    "standard" to BigDecimal("25"), "years5" to BigDecimal("15"), "years10" to BigDecimal("10"),
    "years20" to BigDecimal("5"), "moderate" to BigDecimal("10"),
)

/** The renting scenario the user typed, with the assumptions. */
data class Rental(
    val purchaseDate: LocalDate? = null,
    val rent: BigDecimal = NIL,
    /** Months a year without a tenant. */
    val emptyMonths: BigDecimal = NIL,
    val rentGrowth: BigDecimal = NIL,
    /** A month. The next three are a year. */
    val condominium: BigDecimal = NIL,
    val imi: BigDecimal = NIL,
    val insurance: BigDecimal = NIL,
    val maintenance: BigDecimal = NIL,
    /** Percent of the rent received. */
    val managementRate: BigDecimal = NIL,
    val contract: String = "standard",
    val taxRate: BigDecimal = BigDecimal("25"),
    /** Cautious on purpose: prices stop, follow the ECB target, or repeat ten years. */
    val appreciationLow: BigDecimal = NIL,
    val appreciationBase: BigDecimal = ECB_TARGET,
    val appreciationHigh: BigDecimal = INE_AVERAGE,
    val years: Int = 10,
    /** The owner's marginal IRS rate, applied to half of the gain. */
    val saleTaxRate: BigDecimal = BigDecimal("35"),
    /** What the money from a sale would earn a year elsewhere. */
    val otherReturn: BigDecimal = BigDecimal("2"),
)

/** A starting point from the fixed costs and payments already recorded for the house. */
fun suggestedRental(data: PropertyData): Rental {
    fun yearly(kind: String) = data.costs.filter { it.kind == kind }.map { it.yearly }.total()
    return Rental(
        purchaseDate = data.payments.minOfOrNull { it.paidOn },
        condominium = yearly("condominium").over(TWELVE).setScale(2, RoundingMode.HALF_EVEN),
        imi = yearly("property_tax"),
        insurance = yearly("home_insurance"),
    )
}

/** One year of renting. */
data class Flows(
    val rent: BigDecimal, val condominium: BigDecimal, val imi: BigDecimal,
    val insurance: BigDecimal, val maintenance: BigDecimal, val management: BigDecimal,
    val tax: BigDecimal, val loan: BigDecimal = NIL,
) {
    /** Running costs, without tax and loan. */
    val costs: BigDecimal get() = condominium + imi + insurance + maintenance + management
    /** Profit after tax, before the loan. */
    val operating: BigDecimal get() = rent - costs - tax
    val cash: BigDecimal get() = operating - loan
}

data class RentalYear(val number: Int, val flows: Flows, val cumulative: BigDecimal,
                      val balance: BigDecimal)

/** Wealth after the same number of years, for one appreciation rate. */
data class SellOrRent(val sellNow: BigDecimal, val rentThenSell: BigDecimal) {
    /** Above zero: renting comes out ahead. */
    val difference: BigDecimal get() = rentThenSell - sellNow
}

private fun rateOf(year: Int): BigDecimal =
    INE_ANNUAL[year] ?: if (year > 2025) INE_LATEST else INE_AVERAGE

private fun days(start: LocalDate, end: LocalDate) = ChronoUnit.DAYS.between(start, end)

/** How much prices moved between two days, following the INE yearly figures. */
fun indexFactor(start: LocalDate, end: LocalDate): Double {
    var factor = 1.0
    for (year in start.year..end.year) {
        val first = LocalDate.of(year, 1, 1)
        val after = LocalDate.of(year + 1, 1, 1)
        val inside = days(maxOf(start, first), minOf(end, after))
        if (inside > 0) {
            factor *= (1 + rateOf(year).toDouble() / 100)
                .pow(inside.toDouble() / days(first, after))
        }
    }
    return factor
}

/**
 * (years from today, value) from the purchase to today, about one a year. With [valueNow]
 * the path is a steady rate from the price to that value; without it, the INE index.
 */
fun history(price: BigDecimal, bought: LocalDate, today: LocalDate,
            valueNow: BigDecimal? = null): List<Pair<BigDecimal, BigDecimal>> {
    val total = days(bought, today)
    val known = valueNow?.takeIf { it.signum() != 0 }
    if (total <= 0) return listOf(BigDecimal.ZERO to (known ?: price))
    val steps = maxOf(1, Math.rint(total / 365.25).toInt())
    return (0..steps).map { step ->
        val on = bought.plusDays(total * step / steps)
        val factor = if (known != null) {
            (known.toDouble() / price.toDouble()).pow(days(bought, on).toDouble() / total)
        } else {
            indexFactor(bought, on)
        }
        days(today, on).toBigDecimal().over(BigDecimal("365.25")) to
            cents(price * BigDecimal.valueOf(factor))
    }
}

/** Value today and at the end of each year. */
fun projection(value: BigDecimal, rate: BigDecimal, years: Int): List<BigDecimal> =
    (0..years).map { cents(value * growth(rate, it)) }

/** Year 1 is the first year of renting. [loan] is what is paid to the bank. */
fun flows(rental: Rental, year: Int = 1, loan: BigDecimal = NIL): Flows {
    val monthly = rental.rent * growth(rental.rentGrowth, year - 1)
    val rent = cents(monthly * (TWELVE - rental.emptyMonths))
    val condominium = cents(rental.condominium * TWELVE)
    val management = cents((rent * rental.managementRate).over(HUNDRED))
    val deductible = condominium + rental.imi + rental.insurance + rental.maintenance + management
    // A loss pays no tax; carrying it forward is not modelled.
    val tax = cents(((rent - deductible).max(NIL) * rental.taxRate).over(HUNDRED))
    return Flows(rent, condominium, rental.imi, rental.insurance, rental.maintenance,
        management, tax, loan)
}

/** (paid during the year, capital owed at its end) at today's rate. */
fun loanYears(loan: Loan?, years: Int): List<Pair<BigDecimal, BigDecimal>> {
    if (loan == null || !loan.owes) return List(years) { NIL to NIL }
    val schedule = loanPlan(loan.capital, loan.annualRate, loan.months).schedule
    var balance = loan.capital
    return (0 until years).map { n ->
        val months = schedule.drop(12 * n).take(12)
        if (months.isNotEmpty()) balance = months.last().balance
        months.map { it.interest + it.principal + loan.insurance }.total() to balance
    }
}

fun rentalYears(rental: Rental, loan: Loan? = null): List<RentalYear> {
    var total = NIL
    return loanYears(loan, rental.years).mapIndexed { i, (paid, balance) ->
        val year = flows(rental, i + 1, paid)
        total += year.cash
        RentalYear(i + 1, year, total, balance)
    }
}

/** (agency fee, IRS on the gain). Half of the gain is taxed; the fee rate includes VAT. */
fun saleCosts(sale: BigDecimal, feeRate: BigDecimal, price: BigDecimal, costs: BigDecimal,
              works: BigDecimal, taxRate: BigDecimal): Pair<BigDecimal, BigDecimal> {
    val fee = cents((sale * feeRate).over(HUNDRED))
    val gain = (sale - fee - cents(price) - costs - works).max(NIL)
    return fee to cents((gain.over(BigDecimal(2)) * taxRate).over(HUNDRED))
}

/** Sell today against rent and sell after each year. values[0] is today. */
fun chooseSellOrRent(rental: Rental, years: List<RentalYear>, values: List<BigDecimal>,
                     capital: BigDecimal, feeRate: BigDecimal, price: BigDecimal,
                     costs: BigDecimal, works: BigDecimal): List<SellOrRent> {
    fun net(sale: BigDecimal): BigDecimal {
        val (fee, tax) = saleCosts(sale, feeRate, price, costs, works, rental.saleTaxRate)
        return sale - fee - tax
    }
    val today = net(values[0]) - capital
    return years.map { year ->
        // Only money left over after the loan can earn something elsewhere.
        val kept = if (today.signum() > 0) {
            cents(today * growth(rental.otherReturn, year.number))
        } else today
        SellOrRent(kept, year.cumulative + net(values[year.number]) - year.balance)
    }
}

/** (gross, net after costs and IRS) a year, percent of the value today. */
fun yields(rental: Rental, value: BigDecimal): Pair<BigDecimal, BigDecimal>? {
    if (value.signum() == 0) return null
    return cents((rental.rent * TWELVE * HUNDRED).over(value)) to
        cents((flows(rental).operating * HUNDRED).over(value))
}

/** Years of after-tax profit (before the loan) to earn back what was put in. */
fun payback(invested: BigDecimal, operating: BigDecimal): BigDecimal? =
    if (invested.signum() <= 0 || operating.signum() <= 0) null
    else invested.over(operating).setScale(1, RoundingMode.HALF_UP)

fun isValid(rental: Rental): Boolean {
    fun within(v: BigDecimal, low: Int, high: Int) =
        v >= low.toBigDecimal() && v <= high.toBigDecimal()
    return listOf(rental.rent, rental.condominium, rental.imi, rental.insurance,
        rental.maintenance).all { it.signum() >= 0 } &&
        within(rental.emptyMonths, 0, 12) && within(rental.managementRate, 0, 100) &&
        within(rental.taxRate, 0, 100) && within(rental.saleTaxRate, 0, 100) &&
        listOf(rental.rentGrowth, rental.appreciationLow, rental.appreciationBase,
            rental.appreciationHigh, rental.otherReturn).all { within(it, -50, 50) } &&
        rental.years in 1..40 && rental.contract in CONTRACT_RATES
}
