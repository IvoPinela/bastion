package dev.bastion.app.ui.finance

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.finance.VARIABLE
import dev.bastion.app.domain.finance.averageLeft
import dev.bastion.app.domain.finance.balanceOf
import dev.bastion.app.domain.finance.grow
import dev.bastion.app.domain.finance.monthPlan
import dev.bastion.app.domain.finance.proposeSplit
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate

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

@Composable
internal fun Simulations(model: MoneyViewModel, overview: MoneyOverview) {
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
