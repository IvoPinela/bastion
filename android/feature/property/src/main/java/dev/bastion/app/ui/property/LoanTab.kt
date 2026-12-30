package dev.bastion.app.ui.property

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.property.Comparison
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.LoanChange
import dev.bastion.app.domain.property.Plan
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.RepaymentOption
import dev.bastion.app.domain.property.STRESS_STEPS
import dev.bastion.app.domain.property.addMonths
import dev.bastion.app.domain.property.defaultFeeRate
import dev.bastion.app.domain.property.instalment
import dev.bastion.app.domain.property.parseMoney
import dev.bastion.app.domain.property.parseRate
import dev.bastion.app.domain.property.percent
import dev.bastion.app.domain.property.plain
import dev.bastion.app.domain.property.progress
import dev.bastion.app.domain.property.stress
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
private fun term(months: Int) = stringResource(R.string.property_term, months / 12, months % 12)

private fun monthYear(months: Int): String {
    val (month, year) = addMonths(LocalDate.now(), months)
    return "%02d/%d".format(month, year)
}

private fun points(balances: List<BigDecimal>) =
    balances.mapIndexed { month, balance -> month / 12f to balance.toFloat() }

private fun share(part: BigDecimal, whole: BigDecimal): Float =
    part.divide(whole, 4, RoundingMode.HALF_EVEN).toFloat().coerceIn(0f, 1f)

@Composable
internal fun LoanTab(
    overview: PropertyOverview, comparison: Comparison?, model: PropertyViewModel,
) {
    val loan = overview.loan
    val current = overview.plan
    var showSchedule by rememberSaveable { mutableStateOf(false) }

    TabColumn {
        if (loan == null) {
            item {
                Section(stringResource(R.string.property_loan_title)) {
                    Muted(stringResource(R.string.property_loan_empty))
                    Button(onClick = { model.show(Dialog.EditLoan) }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, null)
                        Text(stringResource(R.string.property_add_loan))
                    }
                }
            }
        } else {
            item { Summary(loan, current, model) }
            if (current != null) {
                item { When(loan, current) }
                item {
                    Section(stringResource(R.string.property_capital_chart)) {
                        LineChart(
                            listOf(Series(stringResource(R.string.property_todays_loan),
                                points(current.balances()), MaterialTheme.colorScheme.primary)),
                            stringResource(R.string.property_capital_chart_description),
                        )
                        Muted(stringResource(R.string.property_axis_years))
                        OutlinedButton(
                            onClick = { showSchedule = !showSchedule }, Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(
                                if (showSchedule) R.string.property_hide_schedule
                                else R.string.property_show_schedule))
                        }
                    }
                }
                if (showSchedule) {
                    item {
                        Cells(
                            stringResource(R.string.property_month),
                            stringResource(R.string.property_instalment_short),
                            stringResource(R.string.property_interest_short),
                            stringResource(R.string.property_capital_short),
                            stringResource(R.string.property_owed_short),
                            header = true,
                        )
                    }
                    items(current.schedule, key = { it.number }) {
                        Cells(monthYear(it.number), money(it.payment), money(it.interest),
                            money(it.principal), money(it.balance))
                    }
                }
                item { Simulator(loan, comparison, model) }
                item { WhatIf(loan) }
                item { History(overview.changes, model) }
            }
        }
    }
}

@Composable
private fun Summary(loan: Loan, current: Plan?, model: PropertyViewModel) {
    Section(stringResource(R.string.property_loan_title)) {
        if (current == null) {
            Big(stringResource(R.string.property_loan_paid_off))
        } else {
            Muted(stringResource(R.string.property_instalment_estimate))
            Big(money(current.instalment))
            if (loan.insurance.signum() != 0) {
                Figure(stringResource(R.string.property_with_insurance),
                    money(current.instalment + loan.insurance))
            }
            Figure(stringResource(R.string.property_capital_owed), money(loan.capital))
            Figure(stringResource(R.string.property_annual_rate), percent(loan.annualRate, 3))
            Figure(stringResource(R.string.property_time_left), term(loan.months))
            Figure(stringResource(R.string.property_last_instalment), monthYear(current.months))
            Figure(stringResource(R.string.property_interest_left), money(current.interest))
            Muted(stringResource(R.string.property_loan_estimate_note))
        }
        if (loan.borrowed.signum() > 0 && loan.borrowed >= loan.capital) {
            val repaid = loan.borrowed - loan.capital
            val done = share(repaid, loan.borrowed)
            Figure(stringResource(R.string.property_borrowed), money(loan.borrowed))
            Figure(stringResource(R.string.property_already_repaid),
                "${money(repaid)} (${(done * 100).roundToInt()}%)")
            LinearProgressIndicator(progress = { done }, Modifier.fillMaxWidth())
        }
        Button(onClick = { model.show(Dialog.EditLoan) }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Edit, null)
            Text(stringResource(R.string.property_edit_loan))
        }
        val removal = stringResource(R.string.property_loan_remove_text)
        TextButton(onClick = { model.deleteLoan(removal) }) {
            Text(stringResource(R.string.property_remove_loan))
        }
    }
}

/** Where the loan stands at a date chosen with the slider. */
@Composable
private fun When(loan: Loan, current: Plan) {
    var chosen by rememberSaveable(current.months) {
        mutableStateOf(minOf(12, current.months).toFloat())
    }
    val months = chosen.roundToInt()
    val found = remember(current, months) { progress(current, months) }
    Section(stringResource(R.string.property_when_title)) {
        Muted(stringResource(R.string.property_when_note))
        Slider(value = chosen, onValueChange = { chosen = it },
            valueRange = 0f..maxOf(current.months, 1).toFloat())
        Figure(stringResource(R.string.property_by), monthYear(months))
        Figure(stringResource(R.string.property_repaid_from_today), money(found.repaid))
        Figure(stringResource(R.string.property_interest_from_today), money(found.interest))
        Figure(stringResource(R.string.property_capital_owed), money(found.owed))
        if (loan.borrowed.signum() > 0 && loan.borrowed >= found.owed) {
            val repaid = loan.borrowed - found.owed
            val done = share(repaid, loan.borrowed)
            Figure(stringResource(R.string.property_already_repaid),
                "${money(repaid)} (${(done * 100).roundToInt()}%)")
            LinearProgressIndicator(progress = { done }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Simulator(loan: Loan, comparison: Comparison?, model: PropertyViewModel) {
    var amount by rememberSaveable { mutableStateOf("") }
    var fee by rememberSaveable(loan.rateType) {
        mutableStateOf(plain(defaultFeeRate(loan.rateType, LocalDate.now())))
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val value = parseMoney(amount)
    val rate = parseRate(fee)
    val amountOk = value != null && value.signum() > 0 && value <= loan.capital
    val feeOk = rate != null && rate.signum() >= 0 && rate <= BigDecimal(100)

    Section(stringResource(R.string.property_repay_title)) {
        Field(
            stringResource(R.string.property_repay_amount), amount,
            { amount = it; model.clearComparison() },
            if (asked && !amountOk) {
                stringResource(R.string.property_error_up_to, money(loan.capital))
            } else null,
            KeyboardType.Decimal,
        )
        Field(
            stringResource(R.string.property_repay_fee), fee,
            { fee = it; model.clearComparison() },
            if (asked && !feeOk) stringResource(R.string.property_error_range, "0", "100") else null,
            KeyboardType.Decimal,
        )
        Muted(stringResource(
            if (loan.rateType == RateType.FIXED) R.string.property_fee_note_fixed
            else R.string.property_fee_note_variable))
        Button(
            onClick = {
                asked = true
                if (amountOk && feeOk) model.simulate(loan, value!!, rate!!)
            },
            Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Calculate, null)
            Text(stringResource(R.string.property_compare))
        }
        Muted(stringResource(R.string.property_repay_note))
        if (comparison != null) Results(loan, comparison, model)
    }
}

@Composable
private fun Results(loan: Loan, found: Comparison, model: PropertyViewModel) {
    Figure(stringResource(R.string.property_fee), money(found.fee))
    Figure(stringResource(R.string.property_pay_today), money(found.amount + found.fee))
    Option(loan, found.shorterTerm, R.string.property_shorter_term,
        R.string.property_apply_shorter, model)
    Option(loan, found.lowerInstalment, R.string.property_lower_instalment,
        R.string.property_apply_lower, model)
    HorizontalDivider()
    LineChart(
        listOf(
            Series(stringResource(R.string.property_todays_loan),
                points(found.current.balances()), MaterialTheme.colorScheme.primary),
            Series(stringResource(R.string.property_shorter_term),
                points(found.shorterTerm.plan.balances()), MaterialTheme.colorScheme.tertiary,
                Dash.DASHED),
            Series(stringResource(R.string.property_lower_instalment),
                points(found.lowerInstalment.plan.balances()), MaterialTheme.colorScheme.error,
                Dash.DOTTED),
        ),
        stringResource(R.string.property_capital_chart_description),
    )
    Muted(stringResource(R.string.property_axis_years))
}

@Composable
private fun Option(
    loan: Loan, option: RepaymentOption, title: Int, button: Int, model: PropertyViewModel,
) {
    HorizontalDivider()
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
    val months = option.plan.months
    Figure(stringResource(R.string.property_new_instalment),
        money(if (months > 0) option.plan.instalment else BigDecimal.ZERO))
    Figure(stringResource(R.string.property_time_left), term(months))
    Figure(stringResource(R.string.property_interest_saved), money(option.interestSaved))
    Figure(stringResource(R.string.property_net_saving), money(option.netSaving))
    if (option.insuranceSaved.signum() != 0) {
        Figure(stringResource(R.string.property_insurance_saved), money(option.insuranceSaved))
    }
    val warning = stringResource(R.string.property_apply_text)
    OutlinedButton(
        onClick = { model.applyRepayment(loan, option.plan, warning, button) },
        Modifier.fillMaxWidth(),
    ) { Text(stringResource(button)) }
}

/** The instalment if the Euribor moved by a few points. Not a forecast. */
@Composable
private fun WhatIf(loan: Loan) {
    if (loan.rateType != RateType.VARIABLE) return
    val rows = remember(loan) {
        STRESS_STEPS.map { stress(loan.capital, loan.rate, loan.spread, loan.months, it) }
    }
    Section(stringResource(R.string.property_stress_title)) {
        Cells(
            stringResource(R.string.property_stress_change),
            stringResource(R.string.property_annual_rate),
            stringResource(R.string.property_instalment_short),
            stringResource(R.string.property_per_month),
            header = true,
        )
        rows.forEach {
            val sign = if (it.delta.signum() > 0) "+" else ""
            Cells(sign + plain(it.delta), percent(it.annualRate, 3), money(it.instalment),
                money(it.monthDifference))
        }
        Muted(stringResource(R.string.property_stress_note))
    }
}

@Composable
private fun History(changes: List<LoanChange>, model: PropertyViewModel) {
    Section(stringResource(R.string.property_changes_title)) {
        if (changes.isEmpty()) Muted(stringResource(R.string.property_changes_empty))
        val removal = stringResource(R.string.property_change_remove_text)
        changes.forEach { change ->
            HorizontalDivider(Modifier.fillMaxWidth(), 1.dp)
            val kind = if (change.rateType == RateType.FIXED) label(change.rateType)
            else "Euribor ${percent(change.rate, 3)} + ${percent(change.spread, 3)}"
            val before = instalment(change.capital, change.previousRate, change.months)
            val after = instalment(change.capital, change.annualRate, change.months)
            val detail = "TAN ${percent(change.previousRate, 3)} → " +
                "${percent(change.annualRate, 3)} · ${money(before)} → ${money(after)}"
            ItemRow("${dateText(change.onDate)} · $kind", detail, {
                model.deleteChange(change.id.orEmpty(), removal)
            })
        }
        OutlinedButton(onClick = { model.show(Dialog.NewConditions) }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, null)
            Text(stringResource(R.string.property_new_conditions))
        }
    }
}
