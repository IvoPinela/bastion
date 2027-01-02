package dev.bastion.app.ui.finance

import dev.bastion.app.ui.PillTabs
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.domain.House
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.Certificate
import dev.bastion.app.domain.finance.Due
import dev.bastion.app.domain.finance.VARIABLE
import dev.bastion.app.domain.finance.averageLeft
import dev.bastion.app.domain.finance.balanceOf
import dev.bastion.app.domain.finance.emergencyMoney
import dev.bastion.app.domain.finance.grow
import dev.bastion.app.domain.finance.looksLikeNumber
import dev.bastion.app.domain.finance.monthPlan
import dev.bastion.app.domain.finance.monthlyNeeds
import dev.bastion.app.domain.finance.monthsCovered
import dev.bastion.app.domain.finance.netInterest
import dev.bastion.app.domain.finance.parseRate
import dev.bastion.app.domain.finance.proposeSplit
import dev.bastion.app.domain.finance.upcoming
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.ui.parseDate
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

private const val IGCP_URL =
    "https://www.igcp.pt/pt/aforristas/produtos-de-aforro/certificados-de-aforro"
private val HUNDRED = BigDecimal(100)

private fun accountName(kind: String) = when (kind) {
    "main" -> R.string.finance_account_main
    "savings" -> R.string.finance_account_savings
    "meal" -> R.string.finance_meal_card
    else -> R.string.finance_flex
}

private fun certificateName(kind: String) =
    if (kind == "aforro") R.string.finance_certificate_aforro
    else R.string.finance_certificate_tesouro

@Composable
internal fun MoneyScreen(house: House) {
    val model = hiltViewModel<MoneyViewModel, MoneyViewModel.Factory>(
        key = "finance-money-${house.id}",
    ) { it.create(house.id) }
    var section by rememberSaveable { mutableStateOf("month") }
    var dialog by rememberSaveable { mutableStateOf("") }
    LoadPage(model) { overview ->
        PillTabs(
            listOf(
                "month" to stringResource(R.string.finance_section_month),
                "accounts" to stringResource(R.string.finance_section_accounts),
                "invest" to stringResource(R.string.finance_section_invest),
                "spending" to stringResource(R.string.finance_section_spending),
                "split" to stringResource(R.string.finance_section_salary),
                "sims" to stringResource(R.string.finance_section_simulate),
                "dates" to stringResource(R.string.finance_section_dates),
            ),
            section,
            mapOf(
                "month" to Icons.Filled.CalendarMonth,
                "accounts" to Icons.Filled.AccountBalance,
                "invest" to Icons.AutoMirrored.Filled.TrendingUp,
                "spending" to Icons.Filled.ShoppingCart,
                "split" to Icons.Filled.Payments,
                "sims" to Icons.Filled.Calculate,
                "dates" to Icons.Filled.Event,
            ),
        ) { section = it }
        val edit = { name: String -> dialog = name }
        when (section) {
            "month" -> Month(overview, house, edit)
            "accounts" -> Accounts(model, overview, edit)
            "invest" -> Investments(model, overview)
            "spending" -> Spending(model, overview)
            "split" -> SalarySplit(model, overview)
            "sims" -> Simulations(model, overview)
            else -> Dates(model, overview, edit)
        }
        val close = { dialog = "" }
        when (dialog) {
            "month" -> MonthDialog(overview.budget, close, model::month)
            "balances" -> BalancesDialog(overview.budget, close, model::balances)
            "certificate" -> CertificateDialog(close) { model.add(it) }
            "payment" -> PaymentDialog(close) { model.add(it) }
        }
    }
}

@Composable
private fun Month(overview: MoneyOverview, house: House, edit: (String) -> Unit) {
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

@Composable
private fun DeleteRow(title: String, detail: String, onDelete: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Note(detail)
        }
        IconButton(onClick = { asking = true }) {
            Icon(Icons.Default.Delete, stringResource(R.string.finance_delete))
        }
    }
    if (asking) ConfirmDelete(title, { asking = false }, onDelete)
}

@Composable
private fun Accounts(model: MoneyViewModel, overview: MoneyOverview, edit: (String) -> Unit) {
    val budget = overview.budget
    Section(stringResource(R.string.finance_balances)) {
        listOf("main", "savings", "meal", "flex").forEach {
            Line(stringResource(accountName(it)), money(balanceOf(budget, it)))
        }
        Action(R.string.finance_update_balances) { edit("balances") }
    }
    Section(stringResource(R.string.finance_certificates)) {
        if (budget.certificates.isEmpty()) {
            Note(stringResource(R.string.finance_certificates_empty))
        } else {
            Line(stringResource(R.string.finance_invested),
                money(budget.certificates.fold(BigDecimal.ZERO) { sum, c -> sum + c.amount }))
            Line(stringResource(R.string.finance_interest_year),
                money(budget.certificates.fold(BigDecimal.ZERO) { sum, c -> sum + netInterest(c) }))
        }
        budget.certificates.forEach { c ->
            DeleteRow(
                "${stringResource(certificateName(c.kind))} ${c.series}".trim(),
                stringResource(R.string.finance_certificate_line, money(c.amount),
                    percent(c.rate), dateText(c.bought), money(netInterest(c))),
            ) { model.delete(c) }
        }
        Note(stringResource(R.string.finance_certificates_note))
        Action(R.string.finance_add_certificate) { edit("certificate") }
        LinkButton(stringResource(R.string.finance_open_igcp), IGCP_URL)
    }
    val cash = emergencyMoney(budget, LocalDate.now())
    val months = monthsCovered(cash, monthlyNeeds(budget, overview.housing))
    Section(stringResource(R.string.finance_emergency)) {
        Note(stringResource(R.string.finance_emergency_note))
        Figure(if (months == null) "-"
        else stringResource(R.string.finance_months, typed(months).ifEmpty { "0" }))
        Line(stringResource(R.string.finance_money_usable), money(cash))
        Note(stringResource(R.string.finance_emergency_excluded))
    }
}

@Composable
private fun SalarySplit(model: MoneyViewModel, overview: MoneyOverview) {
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

/** [run] returns the lines of the answer, or null when a figure is wrong. */
@Composable
private fun Simulation(title: Int, help: Int, fields: List<Field>,
                       run: (List<String>) -> List<Pair<Int, List<String>>>?) {
    var values by rememberSaveable { mutableStateOf(ArrayList(fields.map { it.initial })) }
    var answer by remember { mutableStateOf<List<Pair<Int, List<String>>>?>(null) }
    var wrong by remember { mutableStateOf(false) }
    Section(stringResource(title)) {
        Note(stringResource(help))
        fields.forEachIndexed { i, field ->
            FieldInput(field, values[i], null) { text ->
                values = ArrayList(values).apply { set(i, text) }
            }
        }
        Action(R.string.finance_calculate) {
            answer = run(values)
            wrong = answer == null
        }
        if (wrong) {
            Text(stringResource(R.string.finance_error_check),
                color = MaterialTheme.colorScheme.error)
        }
        answer?.forEach { (id, args) -> Text(stringResource(id, *args.toTypedArray())) }
    }
}

private fun said(id: Int, vararg args: String) = id to args.toList()

private fun rate(text: String): BigDecimal? =
    if (text.isBlank()) BigDecimal.ZERO else parseRate(text)

@Composable
private fun Simulations(model: MoneyViewModel, overview: MoneyOverview) {
    val budget = overview.budget
    val home = overview.housing
    val loan = overview.loan
    val spare = averageLeft(budget, home)
    val today = LocalDate.now()
    val monthly = proposeSplit(monthPlan(budget, home, 0), budget.saveRate).savings

    Simulation(
        R.string.finance_sim_goal, R.string.finance_sim_goal_help,
        listOf(
            Field("goal", R.string.finance_goal),
            Field("saved", R.string.finance_already_saved, typed(balanceOf(budget, "savings"))),
            Field("monthly", R.string.finance_saved_monthly, typed(monthly)),
        ),
    ) { values ->
        val figures = values.map { parseAmount(it) ?: return@Simulation null }
        val months = model.simulateGoal(figures[0], figures[1], figures[2])
        listOf(
            if (months == null) said(R.string.finance_goal_never)
            else said(R.string.finance_goal_months, "$months"),
        )
    }

    if (loan == null) {
        Section(stringResource(R.string.finance_sim_loan)) {
            Note(stringResource(R.string.finance_sim_loan_none))
        }
    } else {
        if (loan.rateType == VARIABLE) {
            Simulation(
                R.string.finance_sim_euribor, R.string.finance_sim_euribor_help,
                listOf(Field("points", R.string.finance_euribor_points, "1")),
            ) { values ->
                val points = rate(values[0])
                if (points == null || points.signum() < 0 || points > BigDecimal(20)) {
                    return@Simulation null
                }
                val more = model.simulateEuribor(loan, points)
                listOf(
                    said(R.string.finance_instalment_rises, money(more)),
                    said(R.string.finance_left_average, money(spare - more)),
                )
            }
        } else {
            Section(stringResource(R.string.finance_sim_euribor)) {
                Note(stringResource(R.string.finance_fixed_no_change))
            }
        }
        Simulation(
            R.string.finance_sim_amortise, R.string.finance_sim_amortise_help,
            listOf(
                Field("amount", R.string.finance_money_to_use),
                Field("rate", R.string.finance_savings_rate),
            ),
        ) { values ->
            val amount = parseAmount(values[0])
            val percentage = rate(values[1])
            if (amount == null || amount.signum() <= 0 || amount > loan.capital ||
                percentage == null || percentage.signum() < 0 || percentage > HUNDRED
            ) return@Simulation null
            val found = model.simulateAmortise(loan, amount, percentage, today)
            listOf(
                said(R.string.finance_repay_saves, money(found.amortise)),
                said(R.string.finance_saving_earns, money(found.save)),
                said(if (found.amortise > found.save) R.string.finance_repay_better
                else R.string.finance_saving_better),
                said(R.string.finance_over_months, "${found.months}"),
            )
        }
    }

    Simulation(
        R.string.finance_sim_room, R.string.finance_sim_room_help,
        listOf(
            Field("rent", R.string.finance_room_rent),
            Field("tax", R.string.finance_room_tax, help = R.string.finance_room_tax_help),
            Field("extra", R.string.finance_room_extra),
        ),
    ) { values ->
        val rent = parseAmount(values[0])
        val tax = rate(values[1])
        val extra = parseAmount(values[2])
        if (rent == null || extra == null || tax == null || tax.signum() < 0 || tax > HUNDRED) {
            return@Simulation null
        }
        val gain = model.simulateRoomRent(rent, tax, extra)
        listOf(
            said(R.string.finance_extra_money, money(gain)),
            said(R.string.finance_left_average, money(spare + gain)),
        )
    }

    Simulation(
        R.string.finance_sim_growth, R.string.finance_sim_growth_help,
        listOf(
            Field("start", R.string.finance_growth_start),
            Field("each", R.string.finance_growth_each),
            Field("rate", R.string.finance_growth_rate),
            Field("years", R.string.finance_growth_years, "10"),
        ),
    ) { values ->
        val start = if (values[0].isBlank()) BigDecimal.ZERO else parseAmount(values[0])
        val each = if (values[1].isBlank()) BigDecimal.ZERO else parseAmount(values[1])
        val yearly = rate(values[2])
        val years = values[3].trim().toIntOrNull()
        if (start == null || each == null || yearly == null || years == null ||
            years !in 1..50 || start.signum() < 0 || each.signum() < 0 ||
            yearly.signum() < 0 || yearly > BigDecimal(30)
        ) return@Simulation null
        val found = grow(start, each, yearly, years)
        listOf(
            said(R.string.finance_growth_put, money(found.put)),
            said(R.string.finance_growth_final, money(found.final)),
            said(R.string.finance_growth_net, money(found.net)),
        )
    }
}

@Composable
private fun Dates(model: MoneyViewModel, overview: MoneyOverview, edit: (String) -> Unit) {
    val budget = overview.budget
    val soon = upcoming(budget.payments, LocalDate.now())
    Section(stringResource(R.string.finance_next_days)) {
        if (soon.isEmpty()) Note(stringResource(R.string.finance_payments_empty))
        val near = soon.filter { it.soon }.fold(BigDecimal.ZERO) { sum, u -> sum + u.amount }
        if (near.signum() != 0) {
            val short = near > balanceOf(budget, "main")
            Text(
                stringResource(
                    if (short) R.string.finance_due_short else R.string.finance_due_week,
                    money(near),
                ),
                color = if (short) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
            )
        }
        soon.forEach {
            Line("${dateText(it.on)} · ${it.name}", money(it.amount))
        }
    }
    Section(stringResource(R.string.finance_my_payments)) {
        budget.payments.forEach { due ->
            DeleteRow(
                due.name,
                if (due.month != 0) stringResource(R.string.finance_due_yearly, money(due.amount),
                    due.day, due.month)
                else stringResource(R.string.finance_due_monthly, money(due.amount), due.day),
            ) { model.delete(due) }
        }
        Action(R.string.finance_add_payment) { edit("payment") }
    }
}

private fun whole(text: String, low: Int, high: Int): Int? =
    text.trim().toIntOrNull()?.takeIf { it in low..high }

@Composable
private fun MonthDialog(budget: Budget, onDismiss: () -> Unit, onSave: (Budget) -> Unit) {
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

@Composable
private fun BalancesDialog(budget: Budget, onDismiss: () -> Unit,
                           onSave: (Map<String, BigDecimal>) -> Unit) {
    val fields = listOf("main", "savings", "meal", "flex").map {
        Field(it, accountName(it), typed(balanceOf(budget, it)))
    }
    FormDialog(R.string.finance_balances, fields, onDismiss, R.string.finance_balances_note) {
        val parsed = it.mapValues { (_, text) -> parseAmount(text) }
        val errors = parsed.filterValues { value -> value == null }
            .mapValues { R.string.finance_error_number }
        if (errors.isEmpty()) onSave(parsed.mapValues { (_, value) -> value!! })
        errors
    }
}

@Composable
private fun CertificateDialog(onDismiss: () -> Unit, onSave: (Certificate) -> Unit) {
    val fields = listOf(
        Field("kind", R.string.finance_product, "aforro",
            choices = listOf("aforro" to R.string.finance_certificate_aforro,
                "tesouro" to R.string.finance_certificate_tesouro)),
        Field("series", R.string.finance_series, keyboard = KeyboardType.Text),
        Field("amount", R.string.finance_amount),
        Field("bought", R.string.finance_bought, dateText(LocalDate.now()), KeyboardType.Text),
        Field("rate", R.string.finance_gross_rate, help = R.string.finance_gross_rate_help),
    )
    FormDialog(R.string.finance_add_certificate, fields, onDismiss) { values ->
        val series = values["series"].orEmpty().trim()
        val amount = parseAmount(values["amount"].orEmpty())?.takeIf { it.signum() > 0 }
        val bought = parseDate(values["bought"].orEmpty())
        val percentage = rate(values["rate"].orEmpty())
            ?.takeIf { it.signum() >= 0 && it <= HUNDRED }
        val errors = mutableMapOf<String, Int>()
        if (looksLikeNumber(series)) errors["series"] = R.string.finance_error_account
        else if (series.length > 20) errors["series"] = R.string.finance_error_long
        if (amount == null) errors["amount"] = R.string.finance_error_number
        if (bought == null) errors["bought"] = R.string.finance_error_date
        if (percentage == null) errors["rate"] = R.string.finance_error_number
        if (errors.isEmpty()) {
            onSave(Certificate(values["kind"] ?: "aforro", series, amount!!, bought!!,
                percentage!!))
        }
        errors
    }
}

@Composable
private fun PaymentDialog(onDismiss: () -> Unit, onSave: (Due) -> Unit) {
    val fields = listOf(
        Field("name", R.string.finance_payment_name, keyboard = KeyboardType.Text),
        Field("amount", R.string.finance_amount),
        Field("day", R.string.finance_payment_day, "1", KeyboardType.Number),
        Field("month", R.string.finance_payment_month, keyboard = KeyboardType.Number,
            help = R.string.finance_payment_month_help),
    )
    FormDialog(R.string.finance_add_payment, fields, onDismiss) { values ->
        val name = values["name"].orEmpty().trim()
        val amount = parseAmount(values["amount"].orEmpty())
        val day = whole(values["day"].orEmpty(), 1, 31)
        val typedMonth = values["month"].orEmpty()
        val month = if (typedMonth.isBlank()) 0 else whole(typedMonth, 1, 12)
        val errors = mutableMapOf<String, Int>()
        if (name.isEmpty()) errors["name"] = R.string.finance_error_name
        else if (looksLikeNumber(name)) errors["name"] = R.string.finance_error_account
        else if (name.length > 60) errors["name"] = R.string.finance_error_long
        if (amount == null) errors["amount"] = R.string.finance_error_number
        if (day == null) errors["day"] = R.string.finance_error_number
        if (month == null) errors["month"] = R.string.finance_error_number
        if (errors.isEmpty()) onSave(Due(name, amount!!, day!!, month!!))
        errors
    }
}
