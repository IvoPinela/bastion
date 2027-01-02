package dev.bastion.app.ui.property

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.property.Contract
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.domain.property.parseRate
import dev.bastion.app.domain.property.plain
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseDate
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.time.LocalDate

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
internal fun RentalForm(overview: PropertyOverview, state: PropertyState, model: PropertyViewModel) {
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
