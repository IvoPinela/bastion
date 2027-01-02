package dev.bastion.app.ui.finance

import dev.bastion.app.domain.localDecimals
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.domain.House
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.finance.Factors
import dev.bastion.app.domain.finance.Loan
import dev.bastion.app.domain.finance.NIL
import dev.bastion.app.domain.finance.STRESS_STEPS
import dev.bastion.app.domain.finance.VARIABLE
import dev.bastion.app.domain.finance.addMonths
import dev.bastion.app.domain.finance.balancesOf
import dev.bastion.app.domain.finance.instalment
import dev.bastion.app.domain.finance.loanPlan
import dev.bastion.app.domain.finance.parseRate
import dev.bastion.app.domain.finance.priceEstimate
import dev.bastion.app.domain.finance.stress
import dev.bastion.app.domain.finance.timeline
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.ForecastData
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.roundToInt

private const val INE_URL = "https://www.ine.pt"

@Composable
internal fun ForecastScreen(house: House) {
    val model = hiltViewModel<ForecastViewModel, ForecastViewModel.Factory>(
        key = "finance-forecast-${house.id}",
    ) { it.create(house.id) }
    var dialog by rememberSaveable { mutableStateOf("") }
    val edit = { name: String -> if (model.editable()) dialog = name }

    // Registered above the loading states, so that the chosen file is never lost.
    val context = LocalContext.current
    val resources = context.resources
    val files = context.applicationContext.contentResolver
    val csvFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            model.export(house.name, { files.openOutputStream(uri, "wt") }) { report, out ->
                writeCsv(resources, report, out)
            }
        }
    }
    val pdfFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) {
            model.export(house.name, { files.openOutputStream(uri, "wt") }) { report, out ->
                writePdf(resources, report, out)
            }
        }
    }
    val exported by model.exported.collectAsStateWithLifecycle()
    val fileName = "Bastion " +
        house.name.filter { it.isLetterOrDigit() || it in " -_" }.trim().ifEmpty { "house" }

    LoadPage(model) { found ->
        Summary(found, edit)
        Fold(stringResource(R.string.finance_scenarios), opened = true) {
            Note(stringResource(R.string.finance_scenarios_note))
            Growth(found)
            EuriborStress(found.loan)
        }
        Fold(stringResource(R.string.finance_rent_forecast)) { RentForecast(found, edit) }
        Fold(stringResource(R.string.finance_my_figures)) {
            PriceFactors(found, edit)
            Bank(found.loan)
        }
        Fold(stringResource(R.string.finance_condominium)) { Condominium(model, found, edit) }
        Fold(stringResource(R.string.finance_export)) {
            Section {
                Note(stringResource(R.string.finance_export_note))
                Action(R.string.finance_download_csv) { csvFile.launch("$fileName.csv") }
                Action(R.string.finance_download_pdf) { pdfFile.launch("$fileName.pdf") }
                exported?.let { Text(it.text()) }
            }
        }
        Fold(stringResource(R.string.finance_words)) {
            Section {
                listOf(
                    R.string.finance_word_scenario to R.string.finance_word_scenario_meaning,
                    R.string.finance_median_price to R.string.finance_word_median_meaning,
                    R.string.finance_word_permilage to R.string.finance_word_permilage_meaning,
                    R.string.finance_word_euribor to R.string.finance_word_euribor_meaning,
                    R.string.finance_word_cash to R.string.finance_word_cash_meaning,
                    R.string.finance_word_yield to R.string.finance_word_yield_meaning,
                ).forEach { (term, meaning) ->
                    Column {
                        Text(stringResource(term))
                        Note(stringResource(meaning))
                    }
                }
            }
        }
        val close = { dialog = "" }
        when (dialog) {
            "factors" -> FactorsDialog(found, close, model::factors)
            "work" -> WorkDialog(close) { model.add(it) }
            "rental" -> RentalDialog(found, close, model::rental)
        }
    }
}

@Composable
private fun Summary(data: ForecastData, edit: (String) -> Unit) {
    val value = data.valuation.value?.takeIf { it.signum() != 0 }
    Section {
        if (value == null) {
            Note(stringResource(R.string.finance_estimated_value))
            Figure("-")
            Text(stringResource(R.string.finance_value_missing))
            Action(R.string.finance_add_figures) { edit("factors") }
            return@Section
        }
        val rate = data.rental?.appreciationLow ?: BigDecimal("2")
        val later = remember(data) { timeline(value, rate, balancesOf(data.loan))[10] }
        Note(stringResource(R.string.finance_yours_ten))
        Figure(money(later.yours))
        Text(stringResource(R.string.finance_yours_ten_says, percent(rate), money(later.value),
            money(later.debt)))
        Line(stringResource(R.string.finance_value_today), money(value))
        data.loan?.takeIf { it.owes }?.let {
            Line(stringResource(R.string.finance_instalment),
                money(instalment(it.capital, it.annualRate, it.months)))
        }
    }
}

@Composable
private fun Growth(data: ForecastData) {
    val value = data.valuation.value?.takeIf { it.signum() != 0 }
    var scenario by rememberSaveable { mutableStateOf("low") }
    Section(stringResource(R.string.finance_growth_question)) {
        if (value == null) {
            Note(stringResource(R.string.finance_value_missing))
            return@Section
        }
        val rental = data.scenario
        val rate = when (scenario) {
            "low" -> rental.appreciationLow
            "base" -> rental.appreciationBase
            else -> rental.appreciationHigh
        }
        Chips(
            listOf(
                "low" to stringResource(R.string.finance_cautious),
                "base" to stringResource(R.string.finance_middle),
                "high" to stringResource(R.string.finance_optimistic),
            ),
            scenario,
        ) { scenario = it }
        Note(stringResource(R.string.finance_growth_assumption, percent(rate)))
        if (scenario != "low") Note(stringResource(R.string.finance_growth_unlikely))
        val years = remember(data, rate) { timeline(value, rate, balancesOf(data.loan)) }
        val colors = MaterialTheme.colorScheme
        val now = LocalDate.now().year
        LineChart(
            listOf(
                Series(stringResource(R.string.finance_value),
                    yearly(years.map { it.value }), colors.onSurfaceVariant, listOf(2f, 4f)),
                Series(stringResource(R.string.finance_yours),
                    yearly(years.map { it.yours }), colors.primary),
                Series(stringResource(R.string.finance_owed),
                    yearly(years.map { it.debt }), colors.error, listOf(10f, 5f)),
            ),
            stringResource(R.string.finance_growth_chart),
            initial = 10,
        ) { year, values ->
            val worth = values[0] ?: NIL
            val yours = values[1] ?: NIL
            val debt = values[2] ?: NIL
            stringResource(R.string.finance_growth_says, "${now + year}", money(worth),
                money(debt), money(yours))
        }
    }
}

@Composable
private fun EuriborStress(loan: Loan?) {
    var delta by rememberSaveable { mutableFloatStateOf(1f) }
    Section(stringResource(R.string.finance_stress_question)) {
        if (loan == null || !loan.owes) {
            Note(stringResource(R.string.finance_stress_no_loan))
            return@Section
        }
        if (loan.rateType != VARIABLE) {
            Note(stringResource(R.string.finance_fixed_no_change))
            return@Section
        }
        fun at(change: BigDecimal) =
            stress(loan.capital, loan.rate, loan.spread, loan.months, change)

        // Quarter points.
        val chosen = BigDecimal((delta * 4).roundToInt()).divide(BigDecimal(4))
        val found = remember(loan, chosen) { at(chosen) }
        Note(stringResource(R.string.finance_stress_note))
        Slider(value = delta, onValueChange = { delta = it }, valueRange = -2f..4f, steps = 23)
        val difference = found.monthDifference
        Text(
            when {
                difference.signum() > 0 -> stringResource(R.string.finance_stress_up,
                    localDecimals(typed(chosen)), money(difference))
                difference.signum() < 0 -> stringResource(R.string.finance_stress_down,
                    localDecimals(typed(chosen.abs())), money(difference.abs()))
                else -> stringResource(R.string.finance_stress_same, money(found.instalment))
            },
            style = MaterialTheme.typography.titleSmall,
        )
        fun signed(value: BigDecimal) = (if (value.signum() > 0) "+" else "") + money(value)
        Line(stringResource(R.string.finance_euribor_change),
            (if (chosen.signum() >= 0) "+" else "") + localDecimals(typed(chosen).ifEmpty { "0" }))
        Line(stringResource(R.string.finance_tan), percent(found.annualRate))
        Figure(money(found.instalment))
        Line(stringResource(R.string.finance_difference_month), signed(difference))
        Line(stringResource(R.string.finance_difference_year), signed(found.yearDifference))

        val steps = remember(loan) { STRESS_STEPS.map { at(it) } }
        val top = steps.maxOf { it.instalment }.toFloat().takeIf { it > 0f } ?: 1f
        steps.forEach {
            Line(
                if (it.delta.signum() == 0) stringResource(R.string.finance_today)
                else "Euribor " + (if (it.delta.signum() > 0) "+" else "") +
                    localDecimals(it.delta.toPlainString()),
                money(it.instalment),
            )
            val share = it.instalment.toFloat() / top
            LinearProgressIndicator(
                progress = { share },
                modifier = Modifier.fillMaxWidth(),
                color = if (it.delta.signum() <= 0) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error,
            )
        }
        Note(stringResource(R.string.finance_stress_review))
    }
}

@Composable
private fun Bank(loan: Loan?) {
    Section(stringResource(R.string.finance_bank_question)) {
        if (loan == null || !loan.owes) {
            Note(stringResource(if (loan != null) R.string.finance_paid_off
            else R.string.finance_add_loan))
            return@Section
        }
        val plan = remember(loan) { loanPlan(loan.capital, loan.annualRate, loan.months) }
        val (month, year) = addMonths(LocalDate.now(), plan.months)
        val until = "%02d/%d".format(month, year)
        val total = plan.instalment + loan.insurance
        Text(stringResource(R.string.finance_owe_pay, money(loan.capital), money(total), until))
        Line(stringResource(R.string.finance_capital_owed), money(loan.capital))
        Line(stringResource(R.string.finance_tan), percent(loan.annualRate))
        if (loan.rateType == VARIABLE) {
            Line("Euribor", percent(loan.rate))
            Line("Spread", percent(loan.spread))
            Note(stringResource(R.string.finance_tan_note))
        } else {
            Note(stringResource(R.string.finance_fixed_rate))
        }
        Line(stringResource(R.string.finance_instalment), money(plan.instalment))
        if (loan.insurance.signum() != 0) {
            Line(stringResource(R.string.finance_insurance_month), money(loan.insurance))
            Line(stringResource(R.string.finance_total_month), money(total))
        }
        Line(stringResource(R.string.finance_months_left), "${plan.months}")
        Line(stringResource(R.string.finance_last_instalment), until)
        Line(stringResource(R.string.finance_interest_to_pay), money(plan.interest))
        Note(stringResource(R.string.finance_bank_note))
    }
}

@Composable
private fun PriceFactors(data: ForecastData, edit: (String) -> Unit) {
    val factors = data.factors
    val finance = data.property.finance
    val price = priceEstimate(finance, factors)
    Section(stringResource(R.string.finance_price_m2)) {
        Line(stringResource(R.string.finance_type), stringResource(
            when (data.property.profile.propertyType) {
                "house" -> R.string.finance_type_house
                "apartment" -> R.string.finance_type_apartment
                "land" -> R.string.finance_type_land
                else -> R.string.finance_type_unknown
            },
        ))
        Line(stringResource(R.string.finance_area),
            localDecimals(typed(finance.areaM2).ifEmpty { "-" }))
        Line(stringResource(R.string.finance_median_price),
            if (price.medianPriceM2.signum() != 0) money(price.medianPriceM2) else "-")
        if (factors.medianSource.isNotEmpty()) Note(factors.medianSource)
        if (factors.adjustment.signum() != 0) {
            Line(stringResource(R.string.finance_adjustment), percent(factors.adjustment))
        }
        Line(stringResource(R.string.finance_building), money(price.building))
        if (factors.landM2.signum() != 0) {
            Line(stringResource(R.string.finance_land), money(price.land))
        }
        if (factors.atticM2.signum() != 0) {
            Line("${stringResource(R.string.finance_attic)} (${localDecimals(typed(factors.atticM2))} m²)",
                money(price.attic))
        }
        if (factors.outdoorM2.signum() != 0) {
            Line("${stringResource(R.string.finance_outdoor)} (${localDecimals(typed(factors.outdoorM2))} m²)",
                money(price.outdoor))
        }
        Figure(money(price.total))
        Note(stringResource(R.string.finance_price_note))
        Action(R.string.finance_edit_factors) { edit("factors") }
        LinkButton(stringResource(R.string.finance_open_ine), INE_URL)
    }
}

@Composable
private fun Condominium(model: ForecastViewModel, data: ForecastData, edit: (String) -> Unit) {
    var removing by remember { mutableStateOf<CondoWork?>(null) }
    Section(stringResource(R.string.finance_condo_works)) {
        if (data.condo.isEmpty()) Note(stringResource(R.string.finance_condo_empty))
        data.condo.forEach { work ->
            val whenDone = if (work.month != 0) "%02d/%d".format(work.month, work.year)
            else "${work.year}"
            var line = "${money(work.totalCost)} · " +
                "${stringResource(R.string.finance_your_part)} ${money(work.myPart)}"
            if (work.payers != 0) {
                line += " · " + stringResource(R.string.finance_pay_count, work.payers)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("$whenDone · ${work.title}")
                    Note(stringResource(
                        if (work.done) R.string.finance_done else R.string.finance_planned,
                    ) + " · " + line)
                }
                IconButton(onClick = { removing = work }) {
                    Icon(Icons.Default.Delete, stringResource(R.string.finance_delete))
                }
            }
        }
        val planned = data.condo.filter { !it.done }.fold(NIL) { sum, w -> sum + w.myPart }
        if (planned.signum() != 0) {
            Line(stringResource(R.string.finance_still_to_pay), money(planned))
        }
        Button(onClick = { edit("work") }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.finance_add_work))
        }
    }
    removing?.let { work ->
        ConfirmDelete(work.title, { removing = null }) { model.delete(work) }
    }
}

@Composable
private fun FactorsDialog(data: ForecastData, onDismiss: () -> Unit, onSave: (Factors) -> Unit) {
    val factors = data.factors
    val isHouse = data.property.profile.propertyType in listOf("house", "land")
    val land = if (isHouse || factors.landM2.signum() != 0) listOf(
        Field("land", R.string.finance_land_m2, typed(factors.landM2)),
        Field("landPrice", R.string.finance_land_price, typed(factors.landPriceM2)),
    ) else emptyList()
    val fields = listOf(
        Field("median", R.string.finance_median_area, typed(factors.medianPriceM2),
            help = R.string.finance_median_help),
        Field("source", R.string.finance_median_source, factors.medianSource, KeyboardType.Text),
        Field("adjustment", R.string.finance_adjustment_home, typed(factors.adjustment),
            KeyboardType.Text, R.string.finance_adjustment_help),
    ) + land + listOf(
        Field("attic", R.string.finance_attic_m2, typed(factors.atticM2),
            help = R.string.finance_attic_help),
        Field("atticPrice", R.string.finance_attic_price, typed(factors.atticPriceM2)),
        Field("outdoor", R.string.finance_outdoor_m2, typed(factors.outdoorM2),
            help = R.string.finance_outdoor_help),
        Field("outdoorPrice", R.string.finance_outdoor_price, typed(factors.outdoorPriceM2)),
    )
    FormDialog(R.string.finance_price_factors, fields, onDismiss) { values ->
        val errors = mutableMapOf<String, Int>()
        fun amount(key: String, old: BigDecimal): BigDecimal {
            val text = values[key] ?: return old
            return parseAmount(text) ?: NIL.also { errors[key] = R.string.finance_error_number }
        }
        val typedAdjustment = values["adjustment"].orEmpty()
        val adjustment = if (typedAdjustment.isBlank()) NIL else parseRate(typedAdjustment)
        if (adjustment == null || adjustment < BigDecimal(-90) || adjustment > BigDecimal(200) ||
            adjustment.stripTrailingZeros().scale() > 2
        ) errors["adjustment"] = R.string.finance_error_adjustment
        val new = Factors(
            landM2 = amount("land", factors.landM2),
            landPriceM2 = amount("landPrice", factors.landPriceM2),
            medianPriceM2 = amount("median", factors.medianPriceM2),
            medianSource = values["source"].orEmpty().trim().take(200),
            adjustment = adjustment ?: NIL,
            atticM2 = amount("attic", factors.atticM2),
            atticPriceM2 = amount("atticPrice", factors.atticPriceM2),
            outdoorM2 = amount("outdoor", factors.outdoorM2),
            outdoorPriceM2 = amount("outdoorPrice", factors.outdoorPriceM2),
        )
        if (errors.isEmpty()) onSave(new)
        errors
    }
}

@Composable
private fun WorkDialog(onDismiss: () -> Unit, onSave: (CondoWork) -> Unit) {
    val fields = listOf(
        Field("title", R.string.finance_work_name, keyboard = KeyboardType.Text),
        Field("state", R.string.finance_state, "done",
            choices = listOf("done" to R.string.finance_done,
                "planned" to R.string.finance_planned)),
        Field("month", R.string.finance_work_month, keyboard = KeyboardType.Number,
            help = R.string.finance_work_month_help),
        Field("year", R.string.finance_year, "${LocalDate.now().year}", KeyboardType.Number),
        Field("total", R.string.finance_work_total),
        Field("payers", R.string.finance_payers, keyboard = KeyboardType.Number,
            help = R.string.finance_payers_help),
        Field("share", R.string.finance_share_field, help = R.string.finance_share_help),
    )
    FormDialog(R.string.finance_condo_work, fields, onDismiss) { values ->
        val errors = mutableMapOf<String, Int>()
        val title = values["title"].orEmpty().trim().take(120)
        val typedMonth = values["month"].orEmpty().trim()
        val month = if (typedMonth.isEmpty()) 0 else typedMonth.toIntOrNull()?.takeIf { it in 0..12 }
        val year = values["year"].orEmpty().trim().toIntOrNull()?.takeIf { it in 1900..2200 }
        val total = parseAmount(values["total"].orEmpty())
        val typedPayers = values["payers"].orEmpty().trim()
        val payers = if (typedPayers.isEmpty()) 0
        else typedPayers.toIntOrNull()?.takeIf { it in 0..10000 }
        val typedShare = values["share"].orEmpty()
        val share = (if (typedShare.isBlank()) NIL else parseRate(typedShare))
            ?.takeIf { it.signum() >= 0 && it <= BigDecimal(100) }
        if (title.isEmpty()) errors["title"] = R.string.finance_error_name
        if (month == null) errors["month"] = R.string.finance_error_number
        if (year == null) errors["year"] = R.string.finance_error_number
        if (total == null) errors["total"] = R.string.finance_error_number
        if (payers == null) errors["payers"] = R.string.finance_error_number
        if (share == null) errors["share"] = R.string.finance_error_number
        if (payers == 0 && share != null && share.signum() == 0) {
            errors["payers"] = R.string.finance_error_share
        }
        if (errors.isEmpty()) {
            onSave(CondoWork(null, title, year!!, values["state"] != "planned", total!!, share!!,
                month!!, payers!!))
        }
        errors
    }
}
