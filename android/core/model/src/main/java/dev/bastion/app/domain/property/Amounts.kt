package dev.bastion.app.domain.property

import dev.bastion.app.domain.localDecimals
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The precision of Python's default decimal context, used by the desktop app. */
internal val PRECISION = MathContext(28, RoundingMode.HALF_EVEN)

val MAX_AMOUNT = BigDecimal("9999999999.99")

private val PLAIN = Regex("""\d+([.,]\d{1,2})?""")
private val GROUPED_COMMA = Regex("""\d{1,3}(,\d{3})+(\.\d{1,2})?""")
private val GROUPED_DOT = Regex("""\d{1,3}(\.\d{3})+,\d{1,2}""")
private val RATE = Regex("""-?\d{1,3}([.,]\d{1,3})?""")
private val POSTAL_CODE = Regex("""[0-9]{4}-[0-9]{3}""")

/** Cents, rounded half up: the rule for interest, tax and values. */
fun cents(value: BigDecimal): BigDecimal = value.setScale(2, RoundingMode.HALF_UP)

/** Cents, rounded half even: what the desktop uses for figures that are only shown. */
fun shownCents(value: BigDecimal): BigDecimal = value.setScale(2, RoundingMode.HALF_EVEN)

/** A yearly figure as a monthly one. */
fun perMonth(yearly: BigDecimal): BigDecimal =
    shownCents(yearly.divide(BigDecimal(12), PRECISION))

/**
 * Reads "1234.5", "1,234.50", "12,50" or "1.234,50". Null when unclear or too large.
 * "1.234" is refused: it could be one thousand or a mistyped amount.
 */
fun parseMoney(text: String): BigDecimal? {
    var typed = text.trim().replace("€", "").replace("%", "").replace(" ", "")
    typed = when {
        GROUPED_COMMA.matches(typed) -> typed.replace(",", "")
        GROUPED_DOT.matches(typed) -> typed.replace(".", "").replace(',', '.')
        PLAIN.matches(typed) -> typed.replace(',', '.')
        else -> return null
    }
    return shownCents(BigDecimal(typed)).takeIf { it <= MAX_AMOUNT }
}

/** A percentage with up to 3 decimals. The Euribor can be negative. */
fun parseRate(text: String): BigDecimal? {
    val typed = text.trim().replace("%", "").replace(" ", "")
    return if (RATE.matches(typed)) BigDecimal(typed.replace(',', '.')) else null
}

fun isPostalCode(text: String): Boolean = POSTAL_CODE.matches(text)

/** A number without useless zeros, for a text field or a label. */
fun plain(value: BigDecimal): String =
    if (value.signum() == 0) "0" else value.stripTrailingZeros().toPlainString()

/** "3.05%", with at most [decimals] decimals. */
fun percent(value: BigDecimal, decimals: Int = 2): String =
    localDecimals(plain(value.setScale(decimals, RoundingMode.HALF_EVEN))) + "%"
