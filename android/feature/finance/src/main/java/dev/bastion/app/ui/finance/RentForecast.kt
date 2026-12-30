package dev.bastion.app.ui.finance

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.finance.CONTRACT_RATES
import dev.bastion.app.domain.finance.INE_AVERAGE
import dev.bastion.app.domain.finance.MODERATE_RENT
import dev.bastion.app.domain.finance.NIL
import dev.bastion.app.domain.finance.RentalYear
import dev.bastion.app.domain.finance.Rental
import dev.bastion.app.domain.finance.chooseSellOrRent
import dev.bastion.app.domain.finance.history
import dev.bastion.app.domain.finance.instalment
import dev.bastion.app.domain.finance.isValid
import dev.bastion.app.domain.finance.parseRate
import dev.bastion.app.domain.finance.payback
import dev.bastion.app.domain.finance.projection
import dev.bastion.app.domain.finance.rentalYears
import dev.bastion.app.domain.finance.saleCosts
import dev.bastion.app.domain.finance.yields
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.ui.parseDate
import dev.bastion.app.usecase.finance.ForecastData
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.ceil

private const val IRS_URL = "https://info.portaldasfinancas.gov.pt/pt/informacao_fiscal/" +
    "codigos_tributarios/cirs_rep/Pages/irs72.aspx"

private fun monthly(value: BigDecimal) =
    value.divide(BigDecimal(12), 2, RoundingMode.HALF_EVEN)

/** At most about six year numbers out of [count], ending with the last. */
private fun sample(count: Int): List<Int> {
    val step = maxOf(1, ceil(count / 6.0).toInt())
    return (count downTo 1 step step).sorted()
}

/** Value over time, renting and renting against selling. For homes in Portugal only. */
@Composable
internal fun RentForecast(data: ForecastData, edit: (String) -> Unit) {
    val rental = data.scenario
    val finance = data.property.finance
    val price = finance.purchasePrice
    val bought = rental.purchaseDate
    Note(stringResource(R.string.finance_portugal_only))
    if (price.signum() == 0 || bought == null) {
        Section(stringResource(R.string.finance_start_here)) {
            Note(stringResource(R.string.finance_rent_start))
            Action(R.string.finance_add_figures) { edit("rental") }
        }
        return
    }
    val typedValue = data.valuation.value
    val past = remember(data) { history(price, bought, LocalDate.now(), typedValue) }
    val valueNow = past.last().second
    val paths = remember(data) {
        listOf(rental.appreciationLow, rental.appreciationBase, rental.appreciationHigh)
            .map { projection(valueNow, it, rental.years) }
    }
    ValueCard(data, rental, past.map { it.first.toDouble() to it.second }, paths)

    if (rental.rent.signum() == 0) {
        Section(stringResource(R.string.finance_if_rent)) {
            Note(stringResource(R.string.finance_rent_missing))
            Action(R.string.finance_add_figures) { edit("rental") }
        }
        return
    }
    val loan = data.loan?.takeIf { it.owes }
    val capital = loan?.capital ?: NIL
    val years = remember(data) { rentalYears(rental, loan) }
    val choices = remember(data) {
        paths.map {
            chooseSellOrRent(rental, years, it, capital, finance.saleFeeRate, price,
                finance.purchaseCosts, data.works)
        }
    }
    CashCard(data, rental, years, valueNow, loan?.let {
        instalment(it.capital, it.annualRate, it.months) + it.insurance
    }, edit)
    CostsCard(years.first())
    YearsCard(years)

    val (fee, tax) = saleCosts(valueNow, finance.saleFeeRate, price, finance.purchaseCosts,
        data.works, rental.saleTaxRate)
    val base = choices[1]
    val last = base.last()
    val colors = MaterialTheme.colorScheme
    Section(stringResource(R.string.finance_rent_or_sell)) {
        Line(stringResource(R.string.finance_sale_today), money(valueNow))
        Line(stringResource(R.string.finance_agency_fee), money(fee.negate()))
        Line(stringResource(R.string.finance_gain_tax), money(tax.negate()))
        Line(stringResource(R.string.finance_loan_repay), money(capital.negate()))
        Line(stringResource(R.string.finance_left_if_sell), money(valueNow - fee - tax - capital))
        Text(
            stringResource(
                if (last.difference.signum() > 0) R.string.finance_rent_ahead
                else R.string.finance_sell_ahead,
                money(last.difference.abs()), rental.years,
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        Note(stringResource(R.string.finance_difference_note))
        val names = scenarioNames()
        val now = LocalDate.now().year
        LineChart(
            listOf(colors.error, colors.primary, colors.tertiary).mapIndexed { i, color ->
                Series(names[i], yearly(choices[i].map { it.difference }, first = 1), color,
                    listOf(listOf(2f, 4f), null, listOf(10f, 5f))[i])
            },
            stringResource(R.string.finance_choice_chart),
        ) { year, values ->
            val ahead = values[1] ?: NIL
            stringResource(
                if (ahead.signum() >= 0) R.string.finance_year_rent_ahead
                else R.string.finance_year_sell_ahead,
                "${now + year}", money(ahead.abs()),
            )
        }
        Cells("", stringResource(R.string.finance_sell_now),
            stringResource(R.string.finance_rent_then_sell))
        sample(rental.years).forEach {
            Cells(stringResource(R.string.finance_year_n, it), money(base[it - 1].sellNow),
                money(base[it - 1].rentThenSell))
        }
        Note(stringResource(R.string.finance_choice_note, percent(rental.otherReturn)))
    }

    Section(stringResource(R.string.finance_tax_rules)) {
        Note(stringResource(R.string.finance_rule_rates))
        Note(stringResource(R.string.finance_rule_costs))
        Note(stringResource(R.string.finance_rule_moderate))
        Note(stringResource(R.string.finance_rule_excluded))
        LinkButton(stringResource(R.string.finance_irs_official), IRS_URL)
    }
}

@Composable
private fun scenarioNames() = listOf(
    stringResource(R.string.finance_cautious), stringResource(R.string.finance_middle),
    stringResource(R.string.finance_optimistic),
)

@Composable
private fun ValueCard(data: ForecastData, rental: Rental,
                      past: List<Pair<Double, BigDecimal>>, paths: List<List<BigDecimal>>) {
    val valueNow = past.last().second
    val price = data.property.finance.purchasePrice
    val colors = MaterialTheme.colorScheme
    val names = scenarioNames()
    val rates = listOf(rental.appreciationLow, rental.appreciationBase, rental.appreciationHigh)
    val pastName = stringResource(R.string.finance_past)
    val year = LocalDate.now().year
    Section(stringResource(R.string.finance_worth_question)) {
        Note(stringResource(R.string.finance_value_today))
        Figure(money(valueNow))
        Note(stringResource(
            if ((data.valuation.value?.signum() ?: 0) != 0) R.string.finance_source_typed
            else R.string.finance_source_index,
        ))
        Line(stringResource(R.string.finance_purchase_price), money(price))
        Line(stringResource(R.string.finance_change_since), money(valueNow - price))
        val ahead = listOf(colors.error, colors.primary, colors.tertiary).mapIndexed { i, color ->
            Series("${names[i]}: ${percent(rates[i])}", yearly(paths[i]), color,
                listOf(listOf(2f, 4f), null, listOf(10f, 5f))[i])
        }
        LineChart(
            listOf(Series(pastName, past, colors.onSurfaceVariant)) + ahead,
            stringResource(R.string.finance_value_chart),
            initial = rental.years,
        ) { at, values ->
            when {
                at < 0 -> stringResource(R.string.finance_worth_past, "${year + at}",
                    money(values[0] ?: NIL))
                at == 0 -> stringResource(R.string.finance_worth_today, money(valueNow),
                    money(valueNow - price))
                else -> stringResource(R.string.finance_worth_future, "${year + at}",
                    money(values[2] ?: NIL), money(values[1] ?: NIL), money(values[3] ?: NIL))
            }
        }
        Cells("", names[0], names[1], names[2])
        sample(rental.years).forEach { n ->
            Cells(stringResource(R.string.finance_year_n, n), money(paths[0][n]),
                money(paths[1][n]), money(paths[2][n]))
        }
        Note(stringResource(R.string.finance_scenario_sources, percent(INE_AVERAGE)))
    }
}

@Composable
private fun CashCard(data: ForecastData, rental: Rental, years: List<RentalYear>,
                     valueNow: BigDecimal, monthlyLoan: BigDecimal?, edit: (String) -> Unit) {
    val first = years.first().flows
    val found = yields(rental, valueNow)
    val invested = data.valuation.invested
    val back = payback(invested, first.operating)
    Section(stringResource(R.string.finance_pays_question)) {
        Text(
            stringResource(
                if (first.cash.signum() >= 0) R.string.finance_left_each_month
                else R.string.finance_add_each_month,
                money(monthly(first.cash.abs())),
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        Figure(money(monthly(first.cash)), first.cash.signum() < 0)
        Cells("", stringResource(R.string.finance_per_month),
            stringResource(R.string.finance_per_year))
        listOf(
            stringResource(R.string.finance_rent_received) to first.rent,
            stringResource(R.string.finance_running_costs) to first.costs.negate(),
            stringResource(R.string.finance_irs_rent, percent(rental.taxRate)) to
                first.tax.negate(),
            stringResource(R.string.finance_profit) to first.operating,
            stringResource(R.string.finance_loan_payments) to first.loan.negate(),
            stringResource(R.string.finance_cash_flow) to first.cash,
        ).forEach { (label, value) -> Cells(label, money(monthly(value)), money(value)) }
        monthlyLoan?.let { Line(stringResource(R.string.finance_loan_with_insurance), money(it)) }
        Line(stringResource(R.string.finance_gross_yield), found?.let { percent(it.first) } ?: "-")
        Line(stringResource(R.string.finance_net_yield), found?.let { percent(it.second) } ?: "-")
        Line(stringResource(R.string.finance_total_invested), money(invested))
        Line(stringResource(R.string.finance_payback),
            back?.toPlainString() ?: stringResource(R.string.finance_never))
        Note(stringResource(R.string.finance_yield_note))
        if (rental.contract == "moderate" && rental.rent > MODERATE_RENT) {
            Text(stringResource(R.string.finance_above_moderate),
                color = MaterialTheme.colorScheme.error)
        }
        Action(R.string.finance_change_figures) { edit("rental") }
    }
}

@Composable
private fun CostsCard(year: RentalYear) {
    val first = year.flows
    val items = listOf(
        stringResource(R.string.finance_loan_payments) to first.loan,
        stringResource(R.string.finance_irs_on_rent) to first.tax,
        stringResource(R.string.finance_condominium) to first.condominium,
        stringResource(R.string.finance_imi) to first.imi,
        stringResource(R.string.finance_home_insurance) to first.insurance,
        stringResource(R.string.finance_maintenance) to first.maintenance,
        stringResource(R.string.finance_management) to first.management,
    ).filter { it.second.signum() > 0 }
    val total = items.fold(NIL) { sum, item -> sum + item.second }
    Section(stringResource(R.string.finance_eats_question)) {
        if (total.signum() == 0) {
            Note(stringResource(R.string.finance_no_costs))
            return@Section
        }
        items.forEach { (name, value) ->
            val share = value.toFloat() / total.toFloat()
            Line("$name (${(share * 100).toInt()}%)", money(value))
            LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth())
        }
        Line(stringResource(R.string.finance_per_year), money(total))
    }
}

@Composable
private fun YearsCard(years: List<RentalYear>) {
    val cash = years.map { it.flows.cash }
    val picked = sample(years.size)
    val short = cash.count { it.signum() < 0 }
    val now = LocalDate.now().year
    Section(stringResource(R.string.finance_each_year_question)) {
        Text(
            if (short == 0) stringResource(R.string.finance_every_year, money(cash.first()))
            else stringResource(R.string.finance_some_years, short, cash.size, money(cash.first())),
        )
        YearBars(cash, stringResource(R.string.finance_bars_chart))
        Note(stringResource(R.string.finance_bars_note))
        picked.forEach { Cells(stringResource(R.string.finance_year_n, it), money(cash[it - 1])) }
    }
    Section(stringResource(R.string.finance_total_question)) {
        LineChart(
            listOf(Series(stringResource(R.string.finance_added_up),
                yearly(listOf(NIL) + years.map { it.cumulative }),
                MaterialTheme.colorScheme.primary)),
            stringResource(R.string.finance_cumulative_chart),
        ) { year, values ->
            val total = values[0] ?: NIL
            stringResource(
                if (total.signum() >= 0) R.string.finance_total_left
                else R.string.finance_total_added,
                "${now + year}", money(total.abs()),
            )
        }
        Cells("", stringResource(R.string.finance_added_up),
            stringResource(R.string.finance_loan_owed))
        picked.forEach {
            Cells(stringResource(R.string.finance_year_n, it), money(years[it - 1].cumulative),
                money(years[it - 1].balance))
        }
    }
}

@Composable
internal fun RentalDialog(data: ForecastData, onDismiss: () -> Unit,
                          onSave: (Rental, BigDecimal) -> Unit) {
    val rental = data.scenario
    val price = data.property.finance.purchasePrice
    fun number(key: String, label: Int, value: BigDecimal, help: Int? = null) =
        Field(key, label, typed(value).ifEmpty { "0" }, KeyboardType.Text, help)
    val fields = listOf(
        Field("price", R.string.finance_purchase_price, typed(price)),
        Field("bought", R.string.finance_bought_on,
            rental.purchaseDate?.let { dateText(it) }.orEmpty(), KeyboardType.Text),
        Field("rent", R.string.finance_monthly_rent, typed(rental.rent)),
        number("emptyMonths", R.string.finance_empty_months, rental.emptyMonths),
        Field("condominium", R.string.finance_condo_month, typed(rental.condominium)),
        Field("imi", R.string.finance_imi_year, typed(rental.imi)),
        Field("insurance", R.string.finance_insurance_year, typed(rental.insurance)),
        Field("maintenance", R.string.finance_maintenance_year, typed(rental.maintenance)),
        number("management", R.string.finance_management_fee, rental.managementRate),
        Field("contract", R.string.finance_lease_type, rental.contract, choices = listOf(
            "standard" to R.string.finance_lease_standard,
            "years5" to R.string.finance_lease_5,
            "years10" to R.string.finance_lease_10,
            "years20" to R.string.finance_lease_20,
            "moderate" to R.string.finance_lease_moderate,
        )),
        Field("tax", R.string.finance_tax_rate, typed(rental.taxRate), KeyboardType.Text,
            R.string.finance_tax_rate_help),
        number("saleTax", R.string.finance_sale_tax_rate, rental.saleTaxRate),
        number("rentGrowth", R.string.finance_rent_growth, rental.rentGrowth),
        number("low", R.string.finance_value_low, rental.appreciationLow),
        number("base", R.string.finance_value_base, rental.appreciationBase),
        number("high", R.string.finance_value_high, rental.appreciationHigh),
        number("other", R.string.finance_other_return, rental.otherReturn),
        Field("years", R.string.finance_years_ahead, "${rental.years}", KeyboardType.Number),
    )
    FormDialog(R.string.finance_rent_figures, fields, onDismiss) { values ->
        val errors = mutableMapOf<String, Int>()
        fun amount(key: String) = parseAmount(values[key].orEmpty())
            ?: NIL.also { errors[key] = R.string.finance_error_number }
        fun rate(key: String, low: Int, high: Int): BigDecimal {
            val text = values[key].orEmpty()
            val found = if (text.isBlank()) NIL else parseRate(text)
            if (found == null || found < low.toBigDecimal() || found > high.toBigDecimal()) {
                errors[key] = R.string.finance_error_number
                return NIL
            }
            return found
        }
        val typedDate = values["bought"].orEmpty()
        val bought = if (typedDate.isBlank()) null else parseDate(typedDate)
        if (typedDate.isNotBlank() && (bought == null || bought > LocalDate.now())) {
            errors["bought"] = R.string.finance_error_date
        }
        val years = values["years"].orEmpty().trim().toIntOrNull()?.takeIf { it in 1..40 }
        if (years == null) errors["years"] = R.string.finance_error_number
        val contract = values["contract"] ?: "standard"
        // An empty rate means the legal rate of the chosen lease.
        // So does a rate left as it was while the lease changed.
        val legal = values["tax"].isNullOrBlank() ||
            (contract != rental.contract && values["tax"] == typed(rental.taxRate))
        val tax = if (legal) CONTRACT_RATES.getValue(contract) else rate("tax", 0, 100)
        val new = Rental(
            purchaseDate = bought, rent = amount("rent"),
            emptyMonths = rate("emptyMonths", 0, 12), rentGrowth = rate("rentGrowth", -50, 50),
            condominium = amount("condominium"), imi = amount("imi"),
            insurance = amount("insurance"), maintenance = amount("maintenance"),
            managementRate = rate("management", 0, 100), contract = contract, taxRate = tax,
            appreciationLow = rate("low", -50, 50), appreciationBase = rate("base", -50, 50),
            appreciationHigh = rate("high", -50, 50), years = years ?: 10,
            saleTaxRate = rate("saleTax", 0, 100), otherReturn = rate("other", -50, 50),
        )
        val cost = amount("price")
        if (errors.isEmpty() && isValid(new)) onSave(new, cost)
        errors
    }
}
