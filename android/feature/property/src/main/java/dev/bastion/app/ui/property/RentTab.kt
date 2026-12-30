package dev.bastion.app.ui.property

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.property.Contract
import dev.bastion.app.domain.property.INE_AVERAGE
import dev.bastion.app.domain.property.InvestmentEstimate
import dev.bastion.app.domain.property.MODERATE_RENT
import dev.bastion.app.domain.property.RentEstimate
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.domain.property.percent
import dev.bastion.app.domain.property.perMonth
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.ceil

private const val RATES_URL = "https://info.portaldasfinancas.gov.pt/pt/informacao_fiscal/" +
    "codigos_tributarios/cirs_rep/Pages/irs72.aspx"
private const val INE_URL = "https://www.ine.pt"

/** At most about six year numbers out of [count], ending with the last. */
private fun sample(count: Int): List<Int> {
    val step = maxOf(1, ceil(count / 6.0).toInt())
    return (count downTo 1 step step).reversed().toList()
}

private fun yearPoints(values: List<BigDecimal>, from: Int = 0) =
    values.mapIndexed { i, value -> (i + from).toFloat() to value.toFloat() }

@Composable
private fun EditButton(text: Int, model: PropertyViewModel) {
    Button(onClick = { model.show(Dialog.EditRental) }, Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Edit, null)
        Text(stringResource(text))
    }
}

@Composable
internal fun RentTab(overview: PropertyOverview, model: PropertyViewModel) {
    val rental = overview.rental
    val estimate = overview.investment
    val rented = estimate?.rented
    TabColumn {
        item { Muted(stringResource(R.string.property_rent_disclaimer)) }
        if (estimate == null) {
            item {
                Section(stringResource(R.string.property_start_here)) {
                    Muted(stringResource(R.string.property_rent_start))
                    EditButton(R.string.property_add_figures, model)
                }
            }
        } else {
            if (rented == null) {
                item {
                    Section(stringResource(R.string.property_if_rented)) {
                        Muted(stringResource(R.string.property_rent_missing))
                        EditButton(R.string.property_add_figures, model)
                    }
                }
            } else {
                item { CashFlow(rental, estimate, rented, model) }
                item { Expenses(rented) }
                item { RentOrSell(rental, estimate, rented) }
                item { YearByYear(rented) }
            }
            item { ValueOverTime(rental, estimate, model) }
            item { Equity(estimate) }
        }
        item { Rules(model) }
    }
}

@Composable
private fun CashFlow(
    rental: Rental, estimate: InvestmentEstimate, rented: RentEstimate, model: PropertyViewModel,
) {
    val first = rented.first
    val monthly = perMonth(first.cash)
    Section(stringResource(R.string.property_if_rented)) {
        Text(
            if (first.cash.signum() >= 0) {
                stringResource(R.string.property_rent_pays, money(monthly))
            } else {
                stringResource(R.string.property_rent_costs, money(perMonth(first.cash.negate())))
            }
        )
        Muted(stringResource(R.string.property_cash_month))
        Big(money(monthly))
        Cells("", stringResource(R.string.property_per_month),
            stringResource(R.string.property_per_year), header = true)
        listOf(
            stringResource(R.string.property_rent_received) to first.rent,
            stringResource(R.string.property_running_costs) to first.costs.negate(),
            stringResource(R.string.property_irs_rate, percent(rental.taxRate)) to
                first.tax.negate(),
            stringResource(R.string.property_profit_after_tax) to first.operating,
            stringResource(R.string.property_loan_payments) to first.loan.negate(),
            stringResource(R.string.property_cash_flow) to first.cash,
        ).forEach { (name, value) -> Cells(name, money(perMonth(value)), money(value)) }
        if (rented.monthlyLoan.signum() != 0) {
            Figure(stringResource(R.string.property_instalment_insured), money(rented.monthlyLoan))
        }
        Muted(stringResource(R.string.property_yield_note))
        Figure(stringResource(R.string.property_gross_yield),
            rented.yields?.let { percent(it.gross) } ?: "-")
        Figure(stringResource(R.string.property_net_yield),
            rented.yields?.let { percent(it.net) } ?: "-")
        Figure(stringResource(R.string.property_total_invested), money(estimate.invested))
        Figure(stringResource(R.string.property_payback),
            rented.payback?.toPlainString() ?: stringResource(R.string.property_never))
        Muted(stringResource(R.string.property_payback_note))
        if (rental.contract == Contract.MODERATE && rental.rent > MODERATE_RENT) {
            Warning(stringResource(R.string.property_above_moderate))
        }
        EditButton(R.string.property_edit_figures, model)
    }
}

@Composable
private fun Expenses(rented: RentEstimate) {
    val first = rented.first
    val items = listOf(
        stringResource(R.string.property_loan_payments) to first.loan,
        stringResource(R.string.property_irs_on_rent) to first.tax,
        stringResource(R.string.property_cost_condominium) to first.condominium,
        stringResource(R.string.property_cost_property_tax) to first.imi,
        stringResource(R.string.property_cost_home_insurance) to first.insurance,
        stringResource(R.string.property_maintenance) to first.maintenance,
        stringResource(R.string.property_management) to first.management,
    ).filter { it.second.signum() > 0 }
    val colors = with(MaterialTheme.colorScheme) {
        listOf(primary, tertiary, error, secondary, outline, primaryContainer, tertiaryContainer)
    }
    val total = items.fold(BigDecimal.ZERO) { sum, item -> sum + item.second }
    Section(stringResource(R.string.property_expenses_title)) {
        if (total.signum() == 0) {
            Muted(stringResource(R.string.property_no_expenses))
            return@Section
        }
        Donut(items.map { it.second }, colors,
            stringResource(R.string.property_expenses_description))
        items.forEachIndexed { i, (name, value) ->
            val share = (value.toDouble() * 100 / total.toDouble()).toInt()
            Text("● ${i + 1}. $name: ${money(value)} ($share%)",
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(thickness = 3.dp, color = colors[i % colors.size])
        }
        Figure(stringResource(R.string.property_per_year), money(total))
    }
}

@Composable
private fun RentOrSell(rental: Rental, estimate: InvestmentEstimate, rented: RentEstimate) {
    val base = rented.choices[1]
    val last = base.last()
    val fee = rented.saleNow.fee
    val tax = rented.saleNow.tax
    val names = listOf(stringResource(R.string.property_low),
        stringResource(R.string.property_base), stringResource(R.string.property_high))
    Section(stringResource(R.string.property_rent_or_sell)) {
        Figure(stringResource(R.string.property_sale_price), money(estimate.valueNow))
        Figure(stringResource(R.string.property_agency_fee), money(fee.negate()))
        Figure(stringResource(R.string.property_gain_tax), money(tax.negate()))
        Figure(stringResource(R.string.property_loan_to_repay), money(rented.capital.negate()))
        Figure(stringResource(R.string.property_left_if_sold),
            money(estimate.valueNow - fee - tax - rented.capital))
        Text(
            if (last.difference.signum() > 0) {
                stringResource(R.string.property_verdict_rent, money(last.difference), rental.years)
            } else {
                stringResource(R.string.property_verdict_sell, money(last.difference.negate()),
                    rental.years)
            }
        )
        Muted(stringResource(R.string.property_difference_note))
        val colors = with(MaterialTheme.colorScheme) { listOf(error, primary, tertiary) }
        val dashes = listOf(Dash.DOTTED, Dash.SOLID, Dash.DASHED)
        LineChart(
            rented.choices.mapIndexed { i, found ->
                Series(names[i], yearPoints(found.map { it.difference }, 1), colors[i], dashes[i])
            },
            stringResource(R.string.property_rent_or_sell_description),
        )
        Cells("", stringResource(R.string.property_sell_now),
            stringResource(R.string.property_rent_then_sell), header = true)
        sample(rental.years).forEach {
            Cells(stringResource(R.string.property_year_n, it), money(base[it - 1].sellNow),
                money(base[it - 1].rentThenSell))
        }
        Muted(stringResource(R.string.property_sell_note, percent(rental.otherReturn)))
    }
}

@Composable
private fun YearByYear(rented: RentEstimate) {
    val years = rented.years
    val cash = years.map { it.flows.cash }
    val short = cash.count { it.signum() < 0 }
    Section(stringResource(R.string.property_year_by_year)) {
        Text(
            if (short == 0) stringResource(R.string.property_every_year, money(cash[0]))
            else stringResource(R.string.property_some_years, short, cash.size, money(cash[0]))
        )
        BarChart(cash, stringResource(R.string.property_bars_description))
        Muted(stringResource(R.string.property_bars_note))
        LineChart(
            listOf(Series(stringResource(R.string.property_added_up),
                listOf(0f to 0f) + yearPoints(years.map { it.cumulative }, 1),
                MaterialTheme.colorScheme.primary)),
            stringResource(R.string.property_cumulative_description),
        )
        Cells("", stringResource(R.string.property_cash_flow),
            stringResource(R.string.property_added_up),
            stringResource(R.string.property_loan_owed), header = true)
        sample(years.size).forEach {
            val year = years[it - 1]
            Cells(stringResource(R.string.property_year_n, it), money(year.flows.cash),
                money(year.cumulative), money(year.balance))
        }
    }
}

@Composable
private fun ValueOverTime(rental: Rental, estimate: InvestmentEstimate, model: PropertyViewModel) {
    val names = listOf(stringResource(R.string.property_low),
        stringResource(R.string.property_base), stringResource(R.string.property_high))
    val rates = listOf(rental.appreciationLow, rental.appreciationBase, rental.appreciationHigh)
    val colors = with(MaterialTheme.colorScheme) { listOf(error, primary, tertiary) }
    val dashes = listOf(Dash.DOTTED, Dash.SOLID, Dash.DASHED)
    Section(stringResource(R.string.property_value_over_time)) {
        Muted(stringResource(R.string.property_value_today))
        Big(money(estimate.valueNow))
        Muted(stringResource(
            if (estimate.typedValue) R.string.property_value_typed
            else R.string.property_value_index))
        Figure(stringResource(R.string.property_price_paid), money(estimate.price))
        Figure(stringResource(R.string.property_appreciation),
            money(estimate.valueNow - estimate.price))
        val past = Series(stringResource(R.string.property_past),
            estimate.past.map { it.x.toFloat() to it.value.toFloat() },
            MaterialTheme.colorScheme.onSurfaceVariant)
        val ahead = estimate.paths.mapIndexed { i, path ->
            val name = stringResource(R.string.property_scenario, names[i], percent(rates[i]))
            Series(name, yearPoints(path), colors[i], dashes[i])
        }
        LineChart(listOf(past) + ahead, stringResource(R.string.property_value_description))
        Cells("", names[0], names[1], names[2], header = true)
        sample(rental.years).forEach { n ->
            Cells(stringResource(R.string.property_year_n, n), money(estimate.paths[0][n]),
                money(estimate.paths[1][n]), money(estimate.paths[2][n]))
        }
        Muted(stringResource(R.string.property_scenarios_note, percent(INE_AVERAGE)))
        EditButton(R.string.property_edit_figures, model)
    }
}

@Composable
private fun Equity(estimate: InvestmentEstimate) {
    val year = LocalDate.now().year
    Section(stringResource(R.string.property_equity_title)) {
        Cells(stringResource(R.string.property_year), stringResource(R.string.property_value),
            stringResource(R.string.property_loan_owed), stringResource(R.string.property_yours),
            header = true)
        estimate.equity.filter { it.number % 5 == 0 }.forEach {
            Cells((year + it.number).toString(), money(it.value), money(it.debt), money(it.yours))
        }
        Muted(stringResource(R.string.property_equity_note))
    }
}

@Composable
private fun Rules(model: PropertyViewModel) {
    val context = LocalContext.current
    Section(stringResource(R.string.property_rules_title)) {
        Muted(stringResource(R.string.property_rule_rates))
        Muted(stringResource(R.string.property_rule_deductions))
        Muted(stringResource(R.string.property_rule_moderate))
        Muted(stringResource(R.string.property_rule_excluded))
        listOf(R.string.property_rates_link to RATES_URL, R.string.property_ine_link to INE_URL)
            .forEach { (text, address) ->
                OutlinedButton(
                    onClick = {
                        if (!context.view(address)) model.notify(R.string.property_no_app)
                    },
                    Modifier.fillMaxWidth(),
                ) { Text(stringResource(text)) }
            }
    }
}
