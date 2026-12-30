package dev.bastion.app.domain.property

import dev.bastion.app.domain.ZERO
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/*
 * Value over time, renting and selling of a home in Portugal. The same figures as
 * client/logic/invest.py: change both together. Everything here is an estimate.
 *
 * Official figures (checked on 30 December 2026): INE House Price Index (IPHab), INE rent
 * update coefficient for 2027, IRS Code art. 72 and 41, Decree-Law 97/2026.
 */

private val ZERO_CENTS = BigDecimal("0.00")
private val HUNDRED = BigDecimal(100)
private val TWELVE = BigDecimal(12)
private val POWER = MathContext(34, RoundingMode.HALF_EVEN)
private val DAYS_A_YEAR = BigDecimal("365.25")

/** Annual average change of the INE House Price Index, percent. */
val INE_ANNUAL: Map<Int, BigDecimal> = listOf(
    "7.1", "9.2", "10.3", "9.6", "8.8", "9.4", "12.6", "8.2", "9.1", "17.6",
).mapIndexed { i, value -> (2016 + i) to BigDecimal(value) }.toMap()

/** 3rd quarter of 2026 against the 3rd quarter of 2025. */
val INE_LATEST = BigDecimal("15.2")

val INE_AVERAGE: BigDecimal = total(INE_ANNUAL.values)
    .divide(INE_ANNUAL.size.toBigDecimal(), PRECISION).setScale(1, RoundingMode.HALF_UP)

private val ECB_TARGET = BigDecimal(2)

/** Highest yearly update of a running contract in 2027, percent. */
val RENT_UPDATE_2027 = BigDecimal("2.56")

/** Monthly limit of the 10% rate. */
val MODERATE_RENT = BigDecimal(2300)

/** Contract type and its IRS autonomous rate, percent. */
enum class Contract(val wire: String, val rate: BigDecimal) {
    STANDARD("standard", BigDecimal(25)),
    YEARS_5("years5", BigDecimal(15)),
    YEARS_10("years10", BigDecimal(10)),
    YEARS_20("years20", BigDecimal(5)),
    MODERATE("moderate", BigDecimal(10)),
}

/** The renting scenario the person typed, with the assumptions. */
data class Rental(
    val purchaseDate: LocalDate? = null,
    val rent: BigDecimal = ZERO,
    /** Months a year without a tenant. */
    val emptyMonths: BigDecimal = ZERO,
    val rentGrowth: BigDecimal = ZERO,
    /** A month. The next three are a year. */
    val condominium: BigDecimal = ZERO,
    val imi: BigDecimal = ZERO,
    val insurance: BigDecimal = ZERO,
    val maintenance: BigDecimal = ZERO,
    /** Percent of the rent received. */
    val managementRate: BigDecimal = ZERO,
    val contract: Contract = Contract.STANDARD,
    val taxRate: BigDecimal = Contract.STANDARD.rate,
    /** Prices stop. */
    val appreciationLow: BigDecimal = ZERO,
    /** Prices follow the European Central Bank inflation target. */
    val appreciationBase: BigDecimal = ECB_TARGET,
    /** The past ten years repeat. */
    val appreciationHigh: BigDecimal = INE_AVERAGE,
    val years: Int = 10,
    /** The owner's marginal IRS rate, applied to half of the gain. */
    val saleTaxRate: BigDecimal = BigDecimal(35),
    /** What the money from a sale would earn a year elsewhere. */
    val otherReturn: BigDecimal = BigDecimal(2),
)

fun isValidRental(rental: Rental): Boolean = with(rental) {
    val money = listOf(rent, condominium, imi, insurance, maintenance)
    val percents = listOf(managementRate, taxRate, saleTaxRate)
    val changes = listOf(rentGrowth, appreciationLow, appreciationBase, appreciationHigh, otherReturn)
    money.all { it.signum() >= 0 && it <= MAX_AMOUNT } &&
        percents.all { it.signum() >= 0 && it <= HUNDRED } &&
        changes.all { it >= BigDecimal(-50) && it <= BigDecimal(50) } &&
        emptyMonths.signum() >= 0 && emptyMonths <= TWELVE &&
        years in 1..40
}

/** Starts from the fixed costs and payments already recorded. */
fun suggestedRental(property: Property): Rental {
    fun yearly(kind: CostKind) = yearlyCosts(property.costs.filter { it.kind == kind })
    return Rental(
        purchaseDate = property.payments.minByOrNull { it.paidOn }?.paidOn,
        condominium = perMonth(yearly(CostKind.CONDOMINIUM)),
        imi = yearly(CostKind.PROPERTY_TAX),
        insurance = yearly(CostKind.HOME_INSURANCE),
    )
}

/** One year of renting. */
data class Flows(
    val rent: BigDecimal,
    val condominium: BigDecimal,
    val imi: BigDecimal,
    val insurance: BigDecimal,
    val maintenance: BigDecimal,
    val management: BigDecimal,
    val tax: BigDecimal,
    val loan: BigDecimal = ZERO_CENTS,
) {
    /** Running costs, without tax and loan. */
    val costs: BigDecimal get() = condominium + imi + insurance + maintenance + management

    /** Profit after tax, before the loan. */
    val operating: BigDecimal get() = rent - costs - tax

    val cash: BigDecimal get() = operating - loan
}

data class RentYear(
    val number: Int,
    val flows: Flows,
    /** Cash flow added up to the end of this year. */
    val cumulative: BigDecimal,
    /** Loan capital owed at the end of this year. */
    val balance: BigDecimal,
)

/** Wealth after the same number of years, for one appreciation rate. */
data class Choice(val sellNow: BigDecimal, val rentThenSell: BigDecimal) {
    /** Above zero: renting comes out ahead. */
    val difference: BigDecimal get() = rentThenSell - sellNow
}

private fun factor(rate: BigDecimal): BigDecimal =
    BigDecimal.ONE + rate.divide(HUNDRED, PRECISION)

/** (1 + rate%) to a whole number of years. */
internal fun growth(rate: BigDecimal, years: Int): BigDecimal = factor(rate).pow(years, POWER)

/**
 * A part of a year has no exact decimal power. A double carries about 16 digits, far
 * more than the cents the result is rounded to.
 */
private fun power(base: BigDecimal, exponent: Double): BigDecimal =
    if (exponent == 1.0) base else BigDecimal.valueOf(Math.pow(base.toDouble(), exponent))

private fun rateOf(year: Int): BigDecimal =
    INE_ANNUAL[year] ?: if (year > INE_ANNUAL.keys.max()) INE_LATEST else INE_AVERAGE

/** How much prices moved between two days, following the INE yearly figures. */
fun indexFactor(start: LocalDate, end: LocalDate): BigDecimal {
    var found = BigDecimal.ONE
    for (year in start.year..end.year) {
        val first = LocalDate.of(year, 1, 1)
        val after = LocalDate.of(year + 1, 1, 1)
        val days = ChronoUnit.DAYS.between(maxOf(start, first), minOf(end, after))
        if (days > 0) {
            val share = days.toDouble() / ChronoUnit.DAYS.between(first, after)
            found = found.multiply(power(factor(rateOf(year)), share), PRECISION)
        }
    }
    return found
}

data class Point(val x: BigDecimal, val value: BigDecimal)

/**
 * (years from today, value) from the purchase to today, about one a year. With
 * [valueNow] the path is a steady rate from the price to that value; without it, the INE
 * index is applied to the price.
 */
fun history(
    price: BigDecimal, bought: LocalDate, today: LocalDate, valueNow: BigDecimal? = null,
): List<Point> {
    val known = valueNow?.takeIf { it.signum() != 0 }
    val days = ChronoUnit.DAYS.between(bought, today)
    if (days <= 0) return listOf(Point(BigDecimal.ZERO, known ?: price))
    val steps = maxOf(1, (days / 365.25).roundToInt())
    return (0..steps).map { step ->
        val whenDay = bought.plusDays(days * step / steps)
        val value = if (known != null) {
            val share = ChronoUnit.DAYS.between(bought, whenDay).toDouble() / days
            price * power(known.divide(price, PRECISION), share)
        } else {
            price * indexFactor(bought, whenDay)
        }
        val x = BigDecimal.valueOf(ChronoUnit.DAYS.between(today, whenDay))
            .divide(DAYS_A_YEAR, PRECISION)
        Point(x, cents(value))
    }
}

/** Value today and at the end of each year. */
fun projection(value: BigDecimal, rate: BigDecimal, years: Int): List<BigDecimal> =
    (0..years).map { cents(value * growth(rate, it)) }

private fun percentOf(value: BigDecimal, rate: BigDecimal): BigDecimal =
    (value * rate).divide(HUNDRED, PRECISION)

/** Year 1 is the first year of renting. [loan] is what is paid to the bank. */
fun flows(rental: Rental, year: Int = 1, loan: BigDecimal = ZERO_CENTS): Flows {
    val monthly = rental.rent * growth(rental.rentGrowth, year - 1)
    val rent = cents(monthly * (TWELVE - rental.emptyMonths))
    val condominium = cents(rental.condominium * TWELVE)
    val management = cents(percentOf(rent, rental.managementRate))
    val deductible = condominium + rental.imi + rental.insurance + rental.maintenance + management
    // A loss pays no tax; carrying it forward is not modelled.
    val tax = cents(percentOf((rent - deductible).max(ZERO), rental.taxRate))
    return Flows(rent, condominium, rental.imi, rental.insurance, rental.maintenance,
        management, tax, loan)
}

/** (paid during the year, capital owed at its end) at today's rate. */
fun loanYears(loan: Loan?, years: Int): List<Pair<BigDecimal, BigDecimal>> {
    if (loan == null || loan.capital.signum() == 0) return List(years) { ZERO_CENTS to ZERO_CENTS }
    val schedule = plan(loan.capital, loan.annualRate, loan.months).schedule
    var balance = loan.capital
    return (0 until years).map { n ->
        val months = schedule.drop(12 * n).take(12)
        if (months.isNotEmpty()) balance = months.last().balance
        val paid = months.fold(ZERO_CENTS) { sum, m -> sum + m.payment + loan.insurance }
        paid to balance
    }
}

fun rentalYears(rental: Rental, loan: Loan? = null): List<RentYear> {
    var sum = ZERO_CENTS
    return loanYears(loan, rental.years).mapIndexed { i, (paid, balance) ->
        val year = flows(rental, i + 1, paid)
        sum += year.cash
        RentYear(i + 1, year, sum, balance)
    }
}

data class SaleCosts(val fee: BigDecimal, val tax: BigDecimal)

/**
 * Agency fee and IRS on the gain; half of the gain is taxed. [feeRate] includes VAT.
 * [coefficient] is the official inflation coefficient on the price paid. [works] counts
 * invoiced works of the last 12 years. [reinvested] is what goes into another permanent
 * home: the gain is excluded in proportion to the sale value left after [loanRepaid].
 */
fun saleCosts(
    sale: BigDecimal, feeRate: BigDecimal, price: BigDecimal, costs: BigDecimal,
    works: BigDecimal, taxRate: BigDecimal, coefficient: BigDecimal = BigDecimal.ONE,
    reinvested: BigDecimal = ZERO_CENTS, loanRepaid: BigDecimal = ZERO_CENTS,
): SaleCosts {
    val fee = cents(percentOf(sale, feeRate))
    var gain = (sale - fee - cents(price * coefficient) - costs - works).max(ZERO)
    val free = sale - loanRepaid
    if (reinvested.signum() > 0 && free.signum() > 0) {
        val share = reinvested.divide(free, PRECISION).min(BigDecimal.ONE)
        gain = gain * (BigDecimal.ONE - share)
    }
    val half = gain.divide(BigDecimal(2), PRECISION)
    return SaleCosts(fee, cents(percentOf(half, taxRate)))
}

/** What is left of a sale after the fee and the tax, before the loan. */
fun netSale(
    sale: BigDecimal, feeRate: BigDecimal, price: BigDecimal, costs: BigDecimal,
    works: BigDecimal, taxRate: BigDecimal,
): BigDecimal {
    val found = saleCosts(sale, feeRate, price, costs, works, taxRate)
    return sale - found.fee - found.tax
}

fun updatedRent(rent: BigDecimal, rate: BigDecimal = RENT_UPDATE_2027): BigDecimal =
    cents(rent * factor(rate))

/** What a future amount is worth in today's prices. */
fun todaysMoney(value: BigDecimal, inflation: BigDecimal, years: Int): BigDecimal =
    cents(value.divide(growth(inflation, years), PRECISION))

/** Sell today against rent and sell after each year. values[0] is today. */
fun choose(
    rental: Rental, years: List<RentYear>, values: List<BigDecimal>, capital: BigDecimal,
    feeRate: BigDecimal, price: BigDecimal, costs: BigDecimal, works: BigDecimal,
): List<Choice> {
    fun net(sale: BigDecimal) =
        netSale(sale, feeRate, price, costs, works, rental.saleTaxRate)

    val today = net(values[0]) - capital
    return years.map { year ->
        // Only money left over after the loan can earn something elsewhere.
        val kept = if (today.signum() > 0) cents(today * growth(rental.otherReturn, year.number))
        else today
        Choice(kept, year.cumulative + net(values[year.number]) - year.balance)
    }
}

data class Yields(val gross: BigDecimal, val net: BigDecimal)

/** Gross, and net after costs and IRS, a year: percent of the value today. */
fun yields(rental: Rental, value: BigDecimal): Yields? {
    if (value.signum() == 0) return null
    val first = flows(rental)
    return Yields(
        cents((rental.rent * TWELVE * HUNDRED).divide(value, PRECISION)),
        cents((first.operating * HUNDRED).divide(value, PRECISION)),
    )
}

/** Years of after-tax profit (before the loan) to earn back what was put in. */
fun payback(invested: BigDecimal, operating: BigDecimal): BigDecimal? {
    if (invested.signum() <= 0 || operating.signum() <= 0) return null
    return invested.divide(operating, PRECISION).setScale(1, RoundingMode.HALF_UP)
}

/** The figures that need a monthly rent. The three lists and paths are low, base, high. */
data class RentEstimate(
    val years: List<RentYear>,
    val first: Flows,
    /** Instalment plus insurance; zero without a loan. */
    val monthlyLoan: BigDecimal,
    val yields: Yields?,
    val payback: BigDecimal?,
    val choices: List<List<Choice>>,
    val saleNow: SaleCosts,
    val capital: BigDecimal,
)

data class InvestmentEstimate(
    val price: BigDecimal,
    /** True when the past follows the person's own value rather than the INE index. */
    val typedValue: Boolean,
    val past: List<Point>,
    val valueNow: BigDecimal,
    /** Value today and after each year: low, base, high. */
    val paths: List<List<BigDecimal>>,
    val invested: BigDecimal,
    /** Value against debt, in the base case. */
    val equity: List<ValueYear>,
    val rented: RentEstimate?,
)

/** Null until the price paid and the purchase date are known. */
fun estimateInvestment(
    property: Property, works: BigDecimal, loan: Loan?, rental: Rental, today: LocalDate,
): InvestmentEstimate? {
    val finance = property.finance
    val price = finance.purchasePrice
    val bought = rental.purchaseDate
    if (price.signum() == 0 || bought == null) return null

    val valuation = valuate(finance, property.payments.map { it.amount }, property.comparables, works)
    val past = history(price, bought, today, valuation.value)
    val valueNow = past.last().value
    val paths = listOf(rental.appreciationLow, rental.appreciationBase, rental.appreciationHigh)
        .map { projection(valueNow, it, rental.years) }

    val rented = if (rental.rent.signum() == 0) null else {
        val capital = loan?.capital ?: ZERO_CENTS
        val monthlyLoan = if (loan == null || capital.signum() == 0) ZERO_CENTS
        else instalment(capital, loan.annualRate, loan.months) + loan.insurance
        val years = rentalYears(rental, loan)
        val first = years.first().flows
        RentEstimate(
            years, first, monthlyLoan,
            yields(rental, valueNow),
            payback(valuation.invested, first.operating),
            paths.map {
                choose(rental, years, it, capital, finance.saleFeeRate, price,
                    finance.purchaseCosts, works)
            },
            saleCosts(valueNow, finance.saleFeeRate, price, finance.purchaseCosts, works,
                rental.saleTaxRate),
            capital,
        )
    }
    return InvestmentEstimate(
        price, valuation.value != null, past, valueNow, paths, valuation.invested,
        timeline(valueNow, rental.appreciationBase, balancesOf(loan)), rented,
    )
}
