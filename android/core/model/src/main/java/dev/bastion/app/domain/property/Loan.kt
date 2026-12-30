package dev.bastion.app.domain.property

import dev.bastion.app.domain.ZERO
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

/*
 * The same arithmetic as client/logic/loan.py and client/logic/stress.py: change both
 * together. Constant instalment (French method) with a monthly rate of one twelfth of the
 * annual rate. Interest is rounded half up to cents every month and the last instalment
 * absorbs the rounding. Everything here is an estimate.
 */

const val MAX_MONTHS = 600

private val INSTALMENT_PRECISION = MathContext(34, RoundingMode.HALF_EVEN)
private val ZERO_CENTS = BigDecimal("0.00")
private val TWELVE_HUNDRED = BigDecimal(1200)
private val HUNDRED = BigDecimal(100)

enum class RateType(val wire: String) { VARIABLE("variable"), FIXED("fixed") }

data class Loan(
    /** Still owed. Zero means paid off. */
    val capital: BigDecimal,
    val rateType: RateType,
    /** Annual percentage: the Euribor if variable, the whole rate if fixed. */
    val rate: BigDecimal,
    val spread: BigDecimal,
    val months: Int,
    /** Monthly premiums linked to the loan. Zero means not set. */
    val insurance: BigDecimal = ZERO,
    /** Amount first lent. Zero means not set. */
    val borrowed: BigDecimal = ZERO,
) {
    /** A very negative Euribor never turns into the bank paying interest. */
    val annualRate: BigDecimal get() = (rate + spread).max(ZERO)
}

/** New conditions agreed with the bank, with the rate they replaced. */
data class LoanChange(
    val id: String?,
    val onDate: LocalDate,
    val rateType: RateType,
    val rate: BigDecimal,
    val spread: BigDecimal,
    val capital: BigDecimal,
    val months: Int,
    /** Whole annual rate before the change. */
    val previousRate: BigDecimal,
) {
    val annualRate: BigDecimal get() = (rate + spread).max(ZERO)
}

/** The loan as it may be stored, or null when the figures do not make sense. */
fun checkedLoan(loan: Loan): Loan? {
    fun amount(value: BigDecimal) = value.signum() >= 0 && value <= MAX_AMOUNT
    val valid = amount(loan.capital) && amount(loan.insurance) && amount(loan.borrowed) &&
        loan.rate >= BigDecimal(-10) && loan.rate <= HUNDRED &&
        loan.spread.signum() >= 0 && loan.spread <= HUNDRED &&
        loan.months in 0..MAX_MONTHS &&
        (loan.months > 0) == (loan.capital.signum() > 0)
    if (!valid) return null
    return if (loan.rateType == RateType.FIXED) loan.copy(spread = ZERO) else loan
}

/** The loan under new conditions, and the record of the change. Null when invalid. */
fun applyChange(
    loan: Loan, onDate: LocalDate, rateType: RateType, rate: BigDecimal, spread: BigDecimal,
): Pair<Loan, LoanChange>? {
    val new = checkedLoan(loan.copy(rateType = rateType, rate = rate, spread = spread))
        ?: return null
    return new to LoanChange(
        null, onDate, new.rateType, new.rate, new.spread, new.capital, new.months, loan.annualRate,
    )
}

data class Month(
    val number: Int,
    val interest: BigDecimal,
    val principal: BigDecimal,
    val balance: BigDecimal,
) {
    val payment: BigDecimal get() = interest + principal
}

/** A loan from today until it is paid off. */
data class Plan(val capital: BigDecimal, val instalment: BigDecimal, val schedule: List<Month>) {
    val months: Int get() = schedule.size
    val interest: BigDecimal get() = schedule.fold(ZERO_CENTS) { sum, m -> sum + m.interest }

    /** Capital owed today and after each month. */
    fun balances(): List<BigDecimal> = listOf(capital) + schedule.map { it.balance }
}

/** Monthly instalment, capital and interest only. */
fun instalment(capital: BigDecimal, annualRate: BigDecimal, months: Int): BigDecimal {
    require(capital.signum() >= 0 && annualRate.signum() >= 0 && months in 0..MAX_MONTHS) {
        "capital, rate or months out of range"
    }
    if (capital.signum() == 0 || months == 0) return ZERO_CENTS
    val precision = INSTALMENT_PRECISION
    val rate = annualRate.divide(TWELVE_HUNDRED, precision)
    if (rate.signum() == 0) return cents(capital.divide(months.toBigDecimal(), precision))
    val discount = BigDecimal.ONE.divide((BigDecimal.ONE + rate).pow(months, precision), precision)
    return cents((capital * rate).divide(BigDecimal.ONE - discount, precision))
}

/** Schedule over at most [months]; fewer if [payment] is above the usual one. */
fun plan(
    capital: BigDecimal, annualRate: BigDecimal, months: Int, payment: BigDecimal? = null,
): Plan {
    val monthly = payment ?: instalment(capital, annualRate, months)
    val rows = mutableListOf<Month>()
    var balance = capital
    for (number in 1..months) {
        if (balance.signum() == 0) break
        val interest = cents((balance * annualRate).divide(TWELVE_HUNDRED, PRECISION))
        var principal = monthly - interest
        if (principal >= balance || number == months) principal = balance
        require(principal.signum() >= 0) { "the instalment does not cover the interest" }
        balance -= principal
        rows += Month(number, interest, principal, balance)
    }
    return Plan(capital, monthly, rows)
}

private val MAX_FEE = mapOf(RateType.VARIABLE to BigDecimal("0.5"), RateType.FIXED to BigDecimal(2))

/** The 2027 State Budget removes the fee on variable-rate periods from this day. */
private val VARIABLE_FEE_ENDS: LocalDate = LocalDate.of(2027, 1, 1)

/** Stamp duty on the bank's commission, percent of the commission. */
private val FEE_STAMP = BigDecimal(4)

/** The legal maximum on that day; the person can lower it to the contract's. */
fun defaultFeeRate(rateType: RateType, on: LocalDate): BigDecimal =
    if (rateType == RateType.VARIABLE && on >= VARIABLE_FEE_ENDS) BigDecimal.ZERO
    else MAX_FEE.getValue(rateType)

data class RepaymentOption(
    val plan: Plan,
    val interestSaved: BigDecimal,
    /** Interest saved minus the fee. */
    val netSaving: BigDecimal,
    /** Premiums not paid because the loan ends sooner, at today's premium. */
    val insuranceSaved: BigDecimal,
)

data class Comparison(
    val amount: BigDecimal,
    /** The commission plus its stamp duty. */
    val fee: BigDecimal,
    val current: Plan,
    val shorterTerm: RepaymentOption,
    val lowerInstalment: RepaymentOption,
)

/** Repaying [amount] today: keep the instalment, or keep the term. */
fun compareRepayment(
    capital: BigDecimal, annualRate: BigDecimal, months: Int, amount: BigDecimal,
    feeRate: BigDecimal, insurance: BigDecimal = ZERO_CENTS,
): Comparison {
    require(amount.signum() > 0 && amount <= capital) {
        "amount must be above zero and at most the capital"
    }
    require(feeRate.signum() >= 0 && feeRate <= HUNDRED) { "feeRate must be between 0 and 100" }
    val current = plan(capital, annualRate, months)
    val left = capital - amount
    val commission = cents((amount * feeRate).divide(HUNDRED, PRECISION))
    val fee = cents(commission * (BigDecimal.ONE + FEE_STAMP.divide(HUNDRED, PRECISION)))

    fun option(new: Plan): RepaymentOption {
        val saved = current.interest - new.interest
        val spared = insurance * (current.months - new.months).toBigDecimal()
        return RepaymentOption(new, saved, saved - fee, spared)
    }

    return Comparison(
        amount, fee, current,
        option(plan(left, annualRate, months, current.instalment)),
        option(plan(left, annualRate, months)),
    )
}

data class Progress(val repaid: BigDecimal, val interest: BigDecimal, val owed: BigDecimal)

/** Capital repaid, interest paid and capital still owed after [months]. */
fun progress(found: Plan, months: Int): Progress {
    val done = found.schedule.take(maxOf(0, months))
    val repaid = done.fold(ZERO_CENTS) { sum, m -> sum + m.principal }
    val interest = done.fold(ZERO_CENTS) { sum, m -> sum + m.interest }
    return Progress(repaid, interest, found.capital - repaid)
}

/** (month, year) that many months after [start]. */
fun addMonths(start: LocalDate, months: Int): Pair<Int, Int> {
    val later = start.withDayOfMonth(1).plusMonths(months.toLong())
    return later.monthValue to later.year
}

/** Percentage points added to the Euribor in the "what if" table. */
val STRESS_STEPS = listOf("-1", "0", "0.5", "1", "2", "3").map { BigDecimal(it) }

data class Stress(
    val delta: BigDecimal,
    val annualRate: BigDecimal,
    val instalment: BigDecimal,
    val monthDifference: BigDecimal,
) {
    val yearDifference: BigDecimal get() = monthDifference * BigDecimal(12)
}

/** A new Euribor of rate + [delta] over the capital and months left. */
fun stress(
    capital: BigDecimal, rate: BigDecimal, spread: BigDecimal, months: Int, delta: BigDecimal,
): Stress {
    val new = (rate + delta + spread).max(ZERO)
    val now = instalment(capital, (rate + spread).max(ZERO), months)
    val paid = instalment(capital, new, months)
    return Stress(delta, new, paid, paid - now)
}

/** Value and debt at the end of a year. */
data class ValueYear(val number: Int, val value: BigDecimal, val debt: BigDecimal) {
    val yours: BigDecimal get() = value - debt
}

const val HORIZON = 30

fun balancesOf(loan: Loan?): List<BigDecimal> =
    if (loan == null || loan.capital.signum() == 0) listOf(ZERO_CENTS)
    else plan(loan.capital, loan.annualRate, loan.months).balances()

/** One entry for today and for each year; [rate] is in percent a year. */
fun timeline(
    valueNow: BigDecimal, rate: BigDecimal, balances: List<BigDecimal>, years: Int = HORIZON,
): List<ValueYear> = (0..years).map { number ->
    ValueYear(
        number,
        cents(valueNow * growth(rate, number)),
        balances.getOrNull(number * 12) ?: ZERO_CENTS,
    )
}
