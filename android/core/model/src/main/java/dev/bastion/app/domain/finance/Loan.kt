package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

// The same arithmetic as client/logic/loan.py: change both together.

private const val MAX_MONTHS = 600
const val VARIABLE = "variable"
const val FIXED = "fixed"
private val VARIABLE_FEE_ENDS: LocalDate = LocalDate.of(2027, 1, 1)
private val FEE_STAMP = BigDecimal("4")
private val TWELVE_HUNDRED = BigDecimal(1200)

data class Loan(
    /** Still owed. Zero means paid off. */
    val capital: BigDecimal,
    val rateType: String,
    /** Annual percentage: the Euribor if variable, the whole rate if fixed. */
    val rate: BigDecimal,
    val spread: BigDecimal,
    val months: Int,
    val insurance: BigDecimal = NIL,
    val borrowed: BigDecimal = NIL,
) {
    /** A very negative Euribor never turns into the bank paying interest. */
    val annualRate: BigDecimal get() = (rate + spread).max(BigDecimal.ZERO)
    val owes: Boolean get() = capital.signum() > 0
}

data class LoanMonth(val number: Int, val interest: BigDecimal, val principal: BigDecimal,
                     val balance: BigDecimal)

data class LoanPlan(val capital: BigDecimal, val instalment: BigDecimal,
                    val schedule: List<LoanMonth>) {
    val months: Int get() = schedule.size
    val interest: BigDecimal get() = schedule.map { it.interest }.total()

    /** Capital owed today and after each month. */
    fun balances(): List<BigDecimal> = listOf(capital) + schedule.map { it.balance }
}

/** Monthly instalment, capital and interest only. */
fun instalment(capital: BigDecimal, annualRate: BigDecimal, months: Int): BigDecimal {
    require(capital.signum() >= 0 && annualRate.signum() >= 0 && months in 0..MAX_MONTHS)
    if (capital.signum() == 0 || months == 0) return NIL
    val context = MathContext(34, RoundingMode.HALF_EVEN)
    val rate = annualRate.divide(TWELVE_HUNDRED, context)
    if (rate.signum() == 0) return cents(capital.divide(months.toBigDecimal(), context))
    val discount = BigDecimal.ONE.divide(BigDecimal.ONE.add(rate).pow(months, context), context)
    return cents(capital.multiply(rate, context)
        .divide(BigDecimal.ONE.subtract(discount, context), context))
}

/** Schedule over at most [months]; fewer if [payment] is above the usual one. */
fun loanPlan(capital: BigDecimal, annualRate: BigDecimal, months: Int,
             payment: BigDecimal = instalment(capital, annualRate, months)): LoanPlan {
    val rows = mutableListOf<LoanMonth>()
    var balance = capital
    for (number in 1..months) {
        if (balance.signum() == 0) break
        val interest = cents((balance * annualRate).over(TWELVE_HUNDRED))
        var principal = payment - interest
        if (principal >= balance || number == months) principal = balance
        require(principal.signum() >= 0) { "The instalment does not cover the interest." }
        balance -= principal
        rows += LoanMonth(number, interest, principal, balance)
    }
    return LoanPlan(capital, payment, rows)
}

/** The legal maximum early repayment fee on that day, percent. */
fun defaultFeeRate(rateType: String, on: LocalDate): BigDecimal = when {
    rateType != VARIABLE -> BigDecimal("2")
    on >= VARIABLE_FEE_ENDS -> BigDecimal.ZERO
    else -> BigDecimal("0.5")
}

/** Months the loan still lasts and interest saved, less the fee, keeping the instalment. */
data class Repayment(val currentMonths: Int, val netSaving: BigDecimal)

fun repayEarly(capital: BigDecimal, annualRate: BigDecimal, months: Int, amount: BigDecimal,
               feeRate: BigDecimal): Repayment {
    require(amount.signum() > 0 && amount <= capital)
    val current = loanPlan(capital, annualRate, months)
    val commission = cents((amount * feeRate).over(HUNDRED))
    val fee = cents(commission * (BigDecimal.ONE + FEE_STAMP.over(HUNDRED)))
    val shorter = loanPlan(capital - amount, annualRate, months, current.instalment)
    return Repayment(current.months, current.interest - shorter.interest - fee)
}

/** (month, year) that many months after [start]. */
fun addMonths(start: LocalDate, months: Int): Pair<Int, Int> {
    val total = start.year * 12 + start.monthValue - 1 + months
    return Math.floorMod(total, 12) + 1 to Math.floorDiv(total, 12)
}
