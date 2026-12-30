package dev.bastion.app.ui.property

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.Condition
import dev.bastion.app.domain.property.Contract
import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.ENERGY_CLASSES
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.MAX_MONTHS
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.property.PropertyType
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.domain.property.isPostalCode
import dev.bastion.app.domain.property.parseMoney
import dev.bastion.app.domain.property.parseRate
import dev.bastion.app.domain.property.plain
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseDate
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** An amount as a text field starts with it: empty when not set. */
private fun amountText(value: BigDecimal): String =
    if (value.signum() == 0) "" else value.setScale(2, RoundingMode.HALF_EVEN).toPlainString()

/** Empty means zero, "not set". */
private fun amountOrZero(text: String): BigDecimal? =
    if (text.isBlank()) BigDecimal.ZERO else parseMoney(text)

private fun between(value: BigDecimal?, low: Int, high: Int): Boolean =
    value != null && value >= BigDecimal(low) && value <= BigDecimal(high)

/** A text field whose content survives rotation. */
private class Input(val text: String, val set: (String) -> Unit)

@Composable
private fun input(initial: String): Input {
    var text by rememberSaveable { mutableStateOf(initial) }
    return Input(text) { text = it }
}

@Composable
private fun Entry(
    label: Int,
    field: Input,
    error: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    max: Int = 2000,
    help: Int? = null,
) {
    Field(stringResource(label), field.text, { field.set(it.take(max)) }, error, keyboard,
        help?.let { stringResource(it) })
}

@Composable
private fun MoneyEntry(label: Int, field: Input, error: String? = null) =
    Entry(label, field, error, KeyboardType.Decimal, 20)

@Composable
internal fun PropertyDialogs(state: PropertyState, model: PropertyViewModel) {
    val dialog = state.dialog ?: return
    if (dialog is Dialog.Confirm) {
        AlertDialog(
            onDismissRequest = model::dismiss,
            title = { Text(stringResource(dialog.title)) },
            text = { Text(dialog.text) },
            confirmButton = {
                TextButton(onClick = dialog.action, enabled = !state.busy) {
                    Text(stringResource(dialog.button))
                }
            },
            dismissButton = {
                TextButton(onClick = model::dismiss) {
                    Text(stringResource(R.string.property_cancel))
                }
            },
        )
        return
    }
    val overview = state.overview ?: return
    when (dialog) {
        Dialog.EditProfile -> ProfileForm(overview, state, model)
        Dialog.EditFigures -> FiguresForm(overview, state, model)
        Dialog.AddCost -> CostForm(state, model)
        Dialog.AddPayment -> PaymentForm(state, model)
        Dialog.AddComparable -> ComparableForm(state, model)
        Dialog.EditLoan -> LoanForm(overview.loan, state, model)
        Dialog.NewConditions -> overview.loan?.let { ConditionsForm(it, state, model) }
        Dialog.EditRental -> RentalForm(overview, state, model)
        is Dialog.Confirm -> Unit
    }
}

@Composable
private fun ProfileForm(overview: PropertyOverview, state: PropertyState, model: PropertyViewModel) {
    val profile = overview.property.profile
    val today = LocalDate.now()
    var type by rememberSaveable { mutableStateOf(profile.type) }
    var condition by rememberSaveable { mutableStateOf(profile.condition) }
    var energy by rememberSaveable { mutableStateOf(profile.energyClass) }
    val typology = input(profile.typology)
    val built = input(if (profile.buildYear == 0) "" else profile.buildYear.toString())
    val certified = input(if (profile.energyYear == 0) "" else profile.energyYear.toString())
    val postal = input(profile.postalCode)
    val address = input(profile.address)
    val city = input(profile.city)
    val municipality = input(profile.municipality)
    val district = input(profile.district)
    val appraisal = input(amountText(profile.appraisalValue))
    val appraised = input(profile.appraisalDate?.let { dateText(it) }.orEmpty())
    var pressed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.postal) {
        state.postal?.let {
            city.set(it.city)
            municipality.set(it.municipality)
            district.set(it.district)
        }
    }

    fun year(text: String, first: Int, last: Int): Int? =
        if (text.isBlank()) 0 else text.trim().toIntOrNull()?.takeIf { it in first..last }

    val buildYear = year(built.text, 1500, today.year + 5)
    val energyYear = year(certified.text, 2000, today.year)
    val code = postal.text.trim()
    val codeOk = code.isEmpty() || isPostalCode(code)
    val value = amountOrZero(appraisal.text)
    val day = parseDate(appraised.text)
    val dayOk = appraised.text.isBlank() || day != null

    FormDialog(
        stringResource(R.string.property_about), state.busy, state.dialogError, model::dismiss,
        onSave = {
            pressed = true
            if (buildYear != null && energyYear != null && codeOk && value != null && dayOk) {
                model.saveProfile(
                    profile.copy(
                        type = type, typology = typology.text.trim(), buildYear = buildYear,
                        condition = condition, energyClass = energy, energyYear = energyYear,
                        address = address.text.trim(), postalCode = code, city = city.text.trim(),
                        municipality = municipality.text.trim(), district = district.text.trim(),
                        appraisalValue = value, appraisalDate = day,
                    )
                )
            }
        },
    ) {
        Choice(stringResource(R.string.property_type), type, PropertyType.entries,
            { label(it) }) { type = it }
        Entry(R.string.property_typology, typology, max = 20)
        Entry(R.string.property_build_year, built,
            if (pressed && buildYear == null) {
                stringResource(R.string.property_error_year, 1500, today.year + 5)
            } else null,
            KeyboardType.Number, 4)
        Choice(stringResource(R.string.property_condition), condition, Condition.entries,
            { label(it) }) { condition = it }
        Choice(stringResource(R.string.property_energy_class), energy,
            listOf("") + ENERGY_CLASSES,
            { it.ifEmpty { stringResource(R.string.property_not_set) } }) { energy = it }
        Entry(R.string.property_certificate_year, certified,
            if (pressed && energyYear == null) {
                stringResource(R.string.property_error_year, 2000, today.year)
            } else null,
            KeyboardType.Number, 4)
        Entry(R.string.property_postal_code, postal,
            state.postalError?.let { it.text ?: stringResource(it.res) }
                ?: if (pressed && !codeOk) stringResource(R.string.property_error_postal) else null,
            max = 8)
        OutlinedButton(
            onClick = { model.lookupPostalCode(code) },
            Modifier.fillMaxWidth(),
            enabled = isPostalCode(code) && !state.searchingPostal,
        ) { Text(stringResource(R.string.property_find_postal)) }
        val streets = state.postal?.streets.orEmpty()
        if (streets.isNotEmpty()) {
            Choice(stringResource(R.string.property_streets),
                address.text.takeIf { it in streets }.orEmpty(), streets,
                { it.ifEmpty { stringResource(R.string.property_choose) } }) { address.set(it) }
        }
        Entry(R.string.property_street, address, max = 300)
        Entry(R.string.property_city, city, max = 200)
        Entry(R.string.property_municipality, municipality, max = 200)
        Entry(R.string.property_district, district, max = 200)
        MoneyEntry(R.string.property_appraisal_value, appraisal,
            if (pressed && value == null) stringResource(R.string.property_error_number) else null)
        Entry(R.string.property_appraisal_date, appraised,
            if (pressed && !dayOk) stringResource(R.string.property_error_date) else null, max = 10)
    }
}

@Composable
private fun FiguresForm(overview: PropertyOverview, state: PropertyState, model: PropertyViewModel) {
    val finance = overview.property.finance
    val price = input(amountText(finance.purchasePrice))
    val costs = input(amountText(finance.purchaseCosts))
    val area = input(amountText(finance.areaM2))
    val reference = input(amountText(finance.referencePriceM2))
    val estimate = input(amountText(finance.estimatedValue))
    val fee = input(amountText(finance.saleFeeRate))
    var pressed by rememberSaveable { mutableStateOf(false) }
    val values = listOf(price, costs, area, reference, estimate, fee).map { amountOrZero(it.text) }
    val feeOk = between(values[5], 0, 100)

    @Composable
    fun bad(i: Int) =
        if (pressed && values[i] == null) stringResource(R.string.property_error_number) else null

    FormDialog(
        stringResource(R.string.property_figures_title), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (values.all { it != null } && feeOk) {
                model.saveFinance(
                    finance.copy(
                        purchasePrice = values[0]!!, purchaseCosts = values[1]!!,
                        areaM2 = values[2]!!, referencePriceM2 = values[3]!!,
                        estimatedValue = values[4]!!, saleFeeRate = values[5]!!,
                    )
                )
            }
        },
    ) {
        MoneyEntry(R.string.property_purchase_price, price, bad(0))
        MoneyEntry(R.string.property_purchase_costs, costs, bad(1))
        MoneyEntry(R.string.property_area, area, bad(2))
        MoneyEntry(R.string.property_reference_price, reference, bad(3))
        MoneyEntry(R.string.property_own_estimate, estimate, bad(4))
        MoneyEntry(R.string.property_sale_fee_rate, fee,
            if (pressed && !feeOk) stringResource(R.string.property_error_range, "0", "100")
            else null)
    }
}

@Composable
private fun CostForm(state: PropertyState, model: PropertyViewModel) {
    var kind by rememberSaveable { mutableStateOf(CostKind.CONDOMINIUM) }
    var frequency by rememberSaveable { mutableStateOf(Frequency.MONTHLY) }
    val amount = input("")
    val note = input("")
    var pressed by rememberSaveable { mutableStateOf(false) }
    val value = parseMoney(amount.text)?.takeIf { it.signum() > 0 }

    FormDialog(
        stringResource(R.string.property_add_cost), state.busy, state.dialogError, model::dismiss,
        onSave = {
            pressed = true
            if (value != null) {
                model.addCost(FixedCost(null, kind, value, frequency, note.text.trim()))
            }
        },
    ) {
        Choice(stringResource(R.string.property_what), kind, CostKind.entries,
            { label(it) }) { kind = it }
        MoneyEntry(R.string.property_amount, amount,
            if (pressed && value == null) stringResource(R.string.property_error_number) else null)
        Choice(stringResource(R.string.property_how_often), frequency, Frequency.entries,
            { label(it) }) { frequency = it }
        Entry(R.string.property_note, note, max = 200)
    }
}

@Composable
private fun PaymentForm(state: PropertyState, model: PropertyViewModel) {
    val amount = input("")
    val what = input("")
    val date = input(dateText(LocalDate.now()))
    var pressed by rememberSaveable { mutableStateOf(false) }
    val value = parseMoney(amount.text)?.takeIf { it.signum() > 0 }
    val day = parseDate(date.text)

    FormDialog(
        stringResource(R.string.property_add_payment), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (value != null && day != null) {
                model.addPayment(Payment(null, day, what.text.trim(), value))
            }
        },
    ) {
        MoneyEntry(R.string.property_amount, amount,
            if (pressed && value == null) stringResource(R.string.property_error_number) else null)
        Entry(R.string.property_what_for, what, max = 200)
        Entry(R.string.property_date, date,
            if (pressed && day == null) stringResource(R.string.property_error_date) else null,
            max = 10)
    }
}

@Composable
private fun ComparableForm(state: PropertyState, model: PropertyViewModel) {
    val what = input("")
    val price = input("")
    val area = input("")
    val where = input("")
    val link = input("")
    var sold by rememberSaveable { mutableStateOf(false) }
    var pressed by rememberSaveable { mutableStateOf(false) }
    val cost = parseMoney(price.text)?.takeIf { it.signum() > 0 }
    val size = parseMoney(area.text)?.takeIf { it.signum() > 0 }
    val description = what.text.trim()

    FormDialog(
        stringResource(R.string.property_add_comparable), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (cost != null && size != null && description.isNotEmpty()) {
                model.addComparable(
                    Comparable(null, description, cost, size, sold, LocalDate.now(),
                        link.text.trim(), where.text.trim())
                )
            }
        },
    ) {
        Entry(R.string.property_which_house, what,
            if (pressed && description.isEmpty()) {
                stringResource(R.string.property_error_description)
            } else null,
            max = 200)
        MoneyEntry(R.string.property_price, price,
            if (pressed && cost == null) stringResource(R.string.property_error_number) else null)
        MoneyEntry(R.string.property_area, area,
            if (pressed && size == null) stringResource(R.string.property_error_number) else null)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.property_was_sold), Modifier.weight(1f))
            Switch(checked = sold, onCheckedChange = { sold = it })
        }
        Entry(R.string.property_where, where, max = 300)
        Entry(R.string.property_link, link, keyboard = KeyboardType.Uri)
    }
}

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
private fun LoanForm(loan: Loan?, state: PropertyState, model: PropertyViewModel) {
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
private fun ConditionsForm(loan: Loan, state: PropertyState, model: PropertyViewModel) {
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

/** A rate, a count or a change of the renting form, with its limits. */
private class Ranged(val label: Int, val field: Input, val low: Int, val high: Int) {
    val value: BigDecimal? = parseRate(field.text.ifBlank { "0" })
    val ok = between(value, low, high)
}

@Composable
private fun RangedEntry(entry: Ranged, pressed: Boolean, help: Int? = null) {
    val wrong = stringResource(
        R.string.property_error_range, entry.low.toString(), entry.high.toString())
    // Text keyboard: a yearly change can be negative.
    Entry(entry.label, entry.field, if (pressed && !entry.ok) wrong else null,
        if (entry.low < 0) KeyboardType.Text else KeyboardType.Decimal, 10, help)
}

@Composable
private fun RentalForm(overview: PropertyOverview, state: PropertyState, model: PropertyViewModel) {
    val rental = overview.rental
    val finance = overview.property.finance
    val price = input(amountText(finance.purchasePrice))
    val bought = input(rental.purchaseDate?.let { dateText(it) }.orEmpty())
    val rent = input(amountText(rental.rent))
    val condominium = input(amountText(rental.condominium))
    val imi = input(amountText(rental.imi))
    val insurance = input(amountText(rental.insurance))
    val maintenance = input(amountText(rental.maintenance))
    var contract by rememberSaveable { mutableStateOf(rental.contract) }
    val empty = Ranged(R.string.property_empty_months, input(plain(rental.emptyMonths)), 0, 12)
    val management =
        Ranged(R.string.property_management_rate, input(plain(rental.managementRate)), 0, 100)
    val taxField = input(plain(rental.taxRate))
    val tax = Ranged(R.string.property_tax_rate, taxField, 0, 100)
    val saleTax = Ranged(R.string.property_sale_tax_rate, input(plain(rental.saleTaxRate)), 0, 100)
    val growth = Ranged(R.string.property_rent_growth, input(plain(rental.rentGrowth)), -50, 50)
    val low =
        Ranged(R.string.property_appreciation_low, input(plain(rental.appreciationLow)), -50, 50)
    val base =
        Ranged(R.string.property_appreciation_base, input(plain(rental.appreciationBase)), -50, 50)
    val high =
        Ranged(R.string.property_appreciation_high, input(plain(rental.appreciationHigh)), -50, 50)
    val other = Ranged(R.string.property_other_return, input(plain(rental.otherReturn)), -50, 50)
    val years = input(rental.years.toString())
    var pressed by rememberSaveable { mutableStateOf(false) }

    val money = listOf(price, rent, condominium, imi, insurance, maintenance)
        .map { amountOrZero(it.text) }
    val ranged = listOf(empty, management, tax, saleTax, growth, low, base, high, other)
    val ahead = years.text.trim().toIntOrNull()?.takeIf { it in 1..40 }
    val day = parseDate(bought.text)
    val dayError = when {
        bought.text.isBlank() -> null
        day == null -> stringResource(R.string.property_error_date)
        day > LocalDate.now() -> stringResource(R.string.property_error_future)
        else -> null
    }

    @Composable
    fun bad(i: Int) =
        if (pressed && money[i] == null) stringResource(R.string.property_error_number) else null

    FormDialog(
        stringResource(R.string.property_rental_title), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (money.all { it != null } && ranged.all { it.ok } && ahead != null &&
                dayError == null
            ) {
                model.saveRental(
                    Rental(
                        purchaseDate = day, rent = money[1]!!, emptyMonths = empty.value!!,
                        rentGrowth = growth.value!!, condominium = money[2]!!, imi = money[3]!!,
                        insurance = money[4]!!, maintenance = money[5]!!,
                        managementRate = management.value!!, contract = contract,
                        taxRate = tax.value!!, appreciationLow = low.value!!,
                        appreciationBase = base.value!!, appreciationHigh = high.value!!,
                        years = ahead, saleTaxRate = saleTax.value!!, otherReturn = other.value!!,
                    ),
                    money[0]!!,
                    finance,
                )
            }
        },
    ) {
        Muted(stringResource(R.string.property_rental_form_note))
        MoneyEntry(R.string.property_price_paid, price, bad(0))
        Entry(R.string.property_bought_on, bought, if (pressed) dayError else null, max = 10)
        MoneyEntry(R.string.property_monthly_rent, rent, bad(1))
        RangedEntry(empty, pressed, R.string.property_empty_months_help)
        MoneyEntry(R.string.property_condominium_month, condominium, bad(2))
        MoneyEntry(R.string.property_imi_year, imi, bad(3))
        MoneyEntry(R.string.property_insurance_year, insurance, bad(4))
        MoneyEntry(R.string.property_maintenance_year, maintenance, bad(5))
        RangedEntry(management, pressed, R.string.property_management_help)
        Choice(stringResource(R.string.property_contract), contract, Contract.entries,
            { label(it) }) {
            contract = it
            taxField.set(plain(it.rate))
        }
        RangedEntry(tax, pressed)
        RangedEntry(saleTax, pressed, R.string.property_sale_tax_help)
        RangedEntry(growth, pressed)
        RangedEntry(low, pressed)
        RangedEntry(base, pressed)
        RangedEntry(high, pressed)
        RangedEntry(other, pressed, R.string.property_other_return_help)
        Entry(R.string.property_years_ahead, years,
            if (pressed && ahead == null) {
                stringResource(R.string.property_error_range, "1", "40")
            } else null,
            KeyboardType.Number, 2)
    }
}
