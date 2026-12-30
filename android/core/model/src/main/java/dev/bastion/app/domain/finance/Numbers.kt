package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The precision of Python's default Decimal context, used by the desktop app. */
internal val CONTEXT = MathContext(28, RoundingMode.HALF_EVEN)

val NIL: BigDecimal = BigDecimal("0.00")
internal val HUNDRED = BigDecimal(100)
internal val TWELVE = BigDecimal(12)

fun cents(value: BigDecimal): BigDecimal = value.setScale(2, RoundingMode.HALF_UP)

internal fun BigDecimal.over(other: BigDecimal): BigDecimal = divide(other, CONTEXT)

internal fun Iterable<BigDecimal>.total(): BigDecimal = fold(NIL, BigDecimal::add)

/** (1 + rate/100) to a whole power. */
internal fun growth(rate: BigDecimal, years: Int): BigDecimal =
    BigDecimal.ONE.add(rate.over(HUNDRED)).pow(years, CONTEXT)

private val RATE = Regex("""-?\d{1,3}([.,]\d{1,3})?""")

/** A percentage with up to 3 decimals. The Euribor can be negative. */
fun parseRate(text: String): BigDecimal? {
    val typed = text.trim().replace("%", "").replace(" ", "")
    return if (RATE.matches(typed)) BigDecimal(typed.replace(',', '.')) else null
}

fun isWebAddress(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
