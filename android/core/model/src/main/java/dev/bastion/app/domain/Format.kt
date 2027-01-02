package dev.bastion.app.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * How dates and money are written, the same on every screen and the same as on the computer.
 * Portuguese is written as in Portugal (1 234,56 €); every other language as in English.
 * The patterns are fixed rather than taken from the phone, whose tables differ by version
 * and, in Portugal, leave a four-figure amount without a thousands separator.
 */

private val DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT)
private val DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm", Locale.ROOT)
private val MONTH = DateTimeFormatter.ofPattern("MM/uuuu", Locale.ROOT)
private const val GAP = '\u00A0'

fun isPortuguese(locale: Locale = Locale.getDefault()): Boolean = locale.language == "pt"

/** A number with grouped thousands and exactly [decimals] decimals. */
fun numberText(value: BigDecimal, decimals: Int = 2, locale: Locale = Locale.getDefault()): String {
    val symbols = DecimalFormatSymbols(Locale.ROOT)
    if (isPortuguese(locale)) {
        symbols.groupingSeparator = GAP
        symbols.decimalSeparator = ','
    }
    val pattern = if (decimals > 0) "#,##0." + "0".repeat(decimals) else "#,##0"
    return DecimalFormat(pattern, symbols).apply { roundingMode = RoundingMode.HALF_UP }
        .format(value)
}

/** An already written number with the euro sign on the right side of it. */
fun withEuro(amount: String, locale: Locale = Locale.getDefault()): String =
    if (isPortuguese(locale)) "$amount$GAP€" else "€$amount"

fun euroText(value: BigDecimal, locale: Locale = Locale.getDefault()): String {
    val sign = if (value.signum() < 0) "-" else ""
    return sign + withEuro(numberText(value.abs(), 2, locale), locale)
}

/** A figure written as plain digits ("3.5"), with the decimal mark of the language. */
fun localDecimals(plain: String, locale: Locale = Locale.getDefault()): String =
    if (isPortuguese(locale)) plain.replace('.', ',') else plain

fun dayText(value: LocalDate): String = value.format(DATE)

fun dayTimeText(value: LocalDateTime): String = value.format(DATE_TIME)

fun monthText(value: YearMonth): String = value.format(MONTH)

fun monthText(value: LocalDate): String = value.format(MONTH)
