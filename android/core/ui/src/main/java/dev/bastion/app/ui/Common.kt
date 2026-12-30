package dev.bastion.app.ui

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Currency
import java.util.Locale

private val DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu")
private val TYPED = DateTimeFormatter.ofPattern("d/M/uuuu")
private val AMOUNT = Regex("""\d{1,9}([.,]\d{1,2})?""")

fun money(value: BigDecimal): String =
    NumberFormat.getCurrencyInstance(Locale.getDefault())
        .apply { currency = Currency.getInstance("EUR") }.format(value)

fun dateText(value: LocalDate): String = value.format(DATE)

fun parseDate(text: String): LocalDate? =
    try { LocalDate.parse(text.trim(), TYPED) } catch (e: DateTimeParseException) { null }

/** Blank is zero; anything that is not a plain amount is null. */
fun parseAmount(text: String): BigDecimal? {
    val typed = text.trim()
    if (typed.isEmpty()) return BigDecimal.ZERO
    return if (AMOUNT.matches(typed)) typed.replace(',', '.').toBigDecimal() else null
}
