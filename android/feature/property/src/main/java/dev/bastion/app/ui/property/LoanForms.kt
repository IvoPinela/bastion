package dev.bastion.app.ui.property

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.MAX_MONTHS
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.parseMoney
import dev.bastion.app.domain.property.parseRate
import dev.bastion.app.domain.property.plain
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseDate
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.time.LocalDate

/** The rate and spread of a loan form, checked. A fixed rate has no spread. */
private class Rates(val rate: BigDecimal?, val spread: BigDecimal?, val fixed: Boolean) {
    val rateOk = between(rate, if (fixed) 0 else -10, 100)
    val spreadOk = between(spread, 0, 100)
}

private fun rates(type: RateType, rate: String, spread: String): Rates {
    val fixed = type == RateType.FIXED
    return Rates(parseRate(rate), if (fixed) BigDecimal.ZERO else parseRate(spread), fixed)
}

@Composable
private fun RateEntries(
    type: RateType, onType: (RateType) -> Unit, rate: Input, spread: Input, found: Rates,
    pressed: Boolean,
) {
    val wrong = stringResource(R.string.property_error_rate)
    Choice(stringResource(R.string.property_rate_type), type, RateType.entries, { label(it) },
        onType)
    Entry(R.string.property_rate, rate, if (pressed && !found.rateOk) wrong else null,
        KeyboardType.Text, 10, R.string.property_rate_help)
    if (type == RateType.VARIABLE) {
        Entry(R.string.property_spread, spread, if (pressed && !found.spreadOk) wrong else null,
            KeyboardType.Decimal, 10, R.string.property_spread_help)
    }
}

@Composable
internal fun LoanForm(loan: Loan?, state: PropertyState, model: PropertyViewModel) {
    val capital = input(loan?.let { amountText(it.capital) }.orEmpty())
    var type by rememberSaveable { mutableStateOf(loan?.rateType ?: RateType.VARIABLE) }
    val rate = input(loan?.let { plain(it.rate) }.orEmpty())
    val spread = input(loan?.let { plain(it.spread) }.orEmpty())
    val months = input(loan?.months?.toString().orEmpty())
    val insurance = input(loan?.let { amountText(it.insurance) }.orEmpty())
    val borrowed = input(loan?.let { amountText(it.borrowed) }.orEmpty())
    var pressed by rememberSaveable { mutableStateOf(false) }

    val owed = parseMoney(capital.text)?.takeIf { it.signum() > 0 }
    val found = rates(type, rate.text, spread.text)
    val left = months.text.trim().toIntOrNull()?.takeIf { it in 1..MAX_MONTHS }
    val premium = amountOrZero(insurance.text)
    val first = amountOrZero(borrowed.text)

    FormDialog(
        stringResource(R.string.property_loan_title), state.busy, state.dialogError, model::dismiss,
        onSave = {
            pressed = true
            if (owed != null && found.rateOk && found.spreadOk && left != null &&
                premium != null && first != null
            ) {
                model.saveLoan(
                    Loan(owed, type, found.rate!!, found.spread!!, left, premium, first)
                )
            }
        },
    ) {
        Muted(stringResource(R.string.property_loan_form_note))
        MoneyEntry(R.string.property_capital_owed, capital,
            if (pressed && owed == null) stringResource(R.string.property_error_number) else null)
        RateEntries(type, { type = it }, rate, spread, found, pressed)
        Entry(R.string.property_months_left, months,
            if (pressed && left == null) {
                stringResource(R.string.property_error_months, MAX_MONTHS)
            } else null,
            KeyboardType.Number, 3)
        MoneyEntry(R.string.property_insurance_monthly, insurance,
            if (pressed && premium == null) stringResource(R.string.property_error_number) else null)
        MoneyEntry(R.string.property_borrowed_optional, borrowed,
            if (pressed && first == null) stringResource(R.string.property_error_number) else null)
    }
}

@Composable
internal fun ConditionsForm(loan: Loan, state: PropertyState, model: PropertyViewModel) {
    val date = input(dateText(LocalDate.now()))
    var type by rememberSaveable { mutableStateOf(loan.rateType) }
    val rate = input(plain(loan.rate))
    val spread = input(plain(loan.spread))
    var pressed by rememberSaveable { mutableStateOf(false) }
    val day = parseDate(date.text)
    val found = rates(type, rate.text, spread.text)

    FormDialog(
        stringResource(R.string.property_new_conditions), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (day != null && found.rateOk && found.spreadOk) {
                model.changeConditions(loan, day, type, found.rate!!, found.spread!!)
            }
        },
    ) {
        Entry(R.string.property_from_date, date,
            if (pressed && day == null) stringResource(R.string.property_error_date) else null,
            max = 10)
        RateEntries(type, { type = it }, rate, spread, found, pressed)
    }
}
