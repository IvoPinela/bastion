package dev.bastion.app.ui.finance

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.finance.monthPlan
import dev.bastion.app.domain.finance.proposeSplit
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

@Composable
internal fun SalarySplit(model: MoneyViewModel, overview: MoneyOverview) {
    val budget = overview.budget
    if (budget.salary.signum() == 0) {
        Section(stringResource(R.string.finance_start_here)) {
            Note(stringResource(R.string.finance_salary_first))
        }
        return
    }
    val today = LocalDate.now()
    val plan = monthPlan(budget, overview.housing, today.monthValue)
    val split = proposeSplit(plan, budget.saveRate)
    var rate by remember(budget.saveRate) { mutableFloatStateOf(budget.saveRate.toFloat()) }
    Section(stringResource(R.string.finance_when_salary)) {
        Line(stringResource(R.string.finance_money_in), money(plan.moneyIn))
        Line(stringResource(R.string.finance_keep_expenses), money(plan.moneyOut))
        Line(stringResource(R.string.finance_move_savings), money(split.savings))
        Line(stringResource(R.string.finance_free), money(split.free))
        if (split.mealCard.signum() != 0) {
            Line(stringResource(R.string.finance_meal_card), money(split.mealCard))
        }
        if (split.flex.signum() != 0) {
            Line(stringResource(R.string.finance_flex), money(split.flex))
        }
        if (plan.left.signum() < 0) {
            Text(stringResource(R.string.finance_expenses_higher),
                color = MaterialTheme.colorScheme.error)
        }
        Note(stringResource(R.string.finance_save_share, rate.roundToInt()))
        Slider(value = rate, onValueChange = { rate = it }, valueRange = 0f..100f, steps = 19,
            onValueChangeFinished = { model.saveRate(rate.roundToInt()) })
        if (budget.confirmed == YearMonth.from(today).toString()) {
            Text(stringResource(R.string.finance_confirmed))
        } else {
            Button(onClick = { model.confirm(overview) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.finance_confirm_salary))
            }
        }
        Note(stringResource(R.string.finance_no_money_moves))
    }
}
