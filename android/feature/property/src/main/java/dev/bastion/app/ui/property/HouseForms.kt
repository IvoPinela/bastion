package dev.bastion.app.ui.property

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.property.Condition
import dev.bastion.app.domain.property.ENERGY_CLASSES
import dev.bastion.app.domain.property.PropertyType
import dev.bastion.app.domain.property.isPostalCode
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseDate
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.time.LocalDate

@Composable
internal fun ProfileForm(overview: PropertyOverview, state: PropertyState, model: PropertyViewModel) {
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
internal fun FiguresForm(overview: PropertyOverview, state: PropertyState, model: PropertyViewModel) {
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
