package dev.bastion.app.ui.finance

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.House
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.averageLeft
import dev.bastion.app.domain.finance.monthPlan
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate

@Composable
internal fun Month(overview: MoneyOverview, house: House, edit: (String) -> Unit) {
    val budget = overview.budget
    val home = overview.housing
    if (budget.salary.signum() == 0) {
        Section(stringResource(R.string.finance_start_here)) {
            Note(stringResource(R.string.finance_start_note))
            Action(R.string.finance_edit_figures) { edit("month") }
        }
        return
    }
    val plan = monthPlan(budget, home, LocalDate.now().monthValue)
    Section(stringResource(R.string.finance_left_this_month)) {
        Figure(money(plan.left), plan.left.signum() < 0)
        Note(stringResource(R.string.finance_money_in_out, money(plan.moneyIn),
            money(plan.moneyOut)))
        Line(stringResource(R.string.finance_on_average), money(averageLeft(budget, home)))
        Action(R.string.finance_edit_figures) { edit("month") }
    }
    Section(stringResource(R.string.finance_pockets)) {
        Line(stringResource(R.string.finance_salary), money(plan.salary))
        if (plan.subsidy.signum() != 0) {
            Line(stringResource(R.string.finance_subsidy_now), money(plan.subsidy))
        }
        if (plan.mealCash.signum() != 0) {
            Line(stringResource(R.string.finance_meal_allowance), money(plan.mealCash))
        }
        if (plan.mealCard.signum() != 0) {
            Line(stringResource(R.string.finance_meal_card), money(plan.mealCard))
            Note(stringResource(R.string.finance_meal_note, money(plan.cardLeft)))
        }
        if (plan.flex.signum() != 0) {
            Line(stringResource(R.string.finance_flex), money(plan.flex))
            Note(stringResource(R.string.finance_flex_note, money(plan.flexLeft)))
        }
    }
    Section(stringResource(R.string.finance_house_month)) {
        Note(stringResource(R.string.finance_house_month_note, house.name))
        Line(stringResource(R.string.finance_instalment_loan), money(home.loan))
        Line(stringResource(R.string.finance_condominium), money(home.condominium))
        Line(stringResource(R.string.finance_insurance), money(home.insurance))
        Line(stringResource(R.string.finance_imi), money(home.imi))
        Line(stringResource(R.string.finance_other_house), money(home.other))
        Line(stringResource(R.string.finance_food_own), money(plan.foodFromMoney))
        Line(stringResource(R.string.finance_other_expenses),
            money(plan.other + plan.flexFromMoney))
    }
}

internal fun whole(text: String, low: Int, high: Int): Int? =
    text.trim().toIntOrNull()?.takeIf { it in low..high }

@Composable
internal fun MonthDialog(budget: Budget, onDismiss: () -> Unit, onSave: (Budget) -> Unit) {
    val number = KeyboardType.Number
    val fields = listOf(
        Field("salary", R.string.finance_field_salary, typed(budget.salary),
            help = R.string.finance_field_salary_help),
        Field("holiday", R.string.finance_field_holiday, typed(budget.holiday),
            help = R.string.finance_field_holiday_help),
        Field("holidayMonth", R.string.finance_field_holiday_month, "${budget.holidayMonth}", number),
        Field("christmas", R.string.finance_field_christmas, typed(budget.christmas)),
        Field("christmasMonth", R.string.finance_field_christmas_month,
            "${budget.christmasMonth}", number),
        Field("mealDay", R.string.finance_field_meal_day, typed(budget.mealDay)),
        Field("mealDays", R.string.finance_field_meal_days, "${budget.mealDays}", number),
        Field("mealMode", R.string.finance_field_meal_mode, budget.mealMode,
            choices = listOf("card" to R.string.finance_meal_card,
                "cash" to R.string.finance_meal_cash)),
        Field("flex", R.string.finance_field_flex, typed(budget.flex),
            help = R.string.finance_field_flex_help),
        Field("food", R.string.finance_field_food, typed(budget.food)),
        Field("flexSpending", R.string.finance_field_flex_spending, typed(budget.flexSpending)),
        Field("other", R.string.finance_field_other, typed(budget.other),
            help = R.string.finance_field_other_help),
    )
    FormDialog(R.string.finance_section_month, fields, onDismiss) { values ->
        val errors = mutableMapOf<String, Int>()
        fun amount(key: String) = parseAmount(values[key].orEmpty())
            ?: BigDecimal.ZERO.also { errors[key] = R.string.finance_error_number }
        fun count(key: String, low: Int, high: Int) = whole(values[key].orEmpty(), low, high)
            ?: low.also { errors[key] = R.string.finance_error_number }
        val new = budget.copy(
            salary = amount("salary"), holiday = amount("holiday"),
            christmas = amount("christmas"), mealDay = amount("mealDay"), flex = amount("flex"),
            food = amount("food"), flexSpending = amount("flexSpending"),
            other = amount("other"), mealDays = count("mealDays", 0, 31),
            holidayMonth = count("holidayMonth", 1, 12),
            christmasMonth = count("christmasMonth", 1, 12),
            mealMode = values["mealMode"] ?: "card",
        )
        if (errors.isEmpty()) onSave(new)
        errors
    }
}
