package dev.bastion.app.ui.finance

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.domain.finance.CATEGORIES
import dev.bastion.app.domain.finance.INVESTMENT_KINDS
import dev.bastion.app.domain.finance.Investment
import dev.bastion.app.domain.finance.allocation
import dev.bastion.app.domain.finance.looksLikeNumber
import dev.bastion.app.domain.finance.monthsWithSpending
import dev.bastion.app.domain.finance.spending
import dev.bastion.app.domain.finance.worthOf
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

private const val SHOWN = 60

private fun kindName(kind: String) = when (kind) {
    "accounts" -> R.string.finance_kind_accounts
    "certificates" -> R.string.finance_kind_certificates
    "deposit" -> R.string.finance_kind_deposit
    "ppr" -> R.string.finance_kind_ppr
    "funds" -> R.string.finance_kind_funds
    "shares" -> R.string.finance_kind_shares
    "crypto" -> R.string.finance_kind_crypto
    else -> R.string.finance_kind_other
}

private fun categoryName(category: String) = when (category) {
    "food" -> R.string.finance_cat_food
    "house" -> R.string.finance_cat_house
    "bills" -> R.string.finance_cat_bills
    "transport" -> R.string.finance_cat_transport
    "health" -> R.string.finance_cat_health
    "leisure" -> R.string.finance_cat_leisure
    "shopping" -> R.string.finance_cat_shopping
    else -> R.string.finance_cat_other
}

private fun monthName(stamp: String) = "${stamp.substring(5)}/${stamp.substring(0, 4)}"

private fun share(part: BigDecimal, whole: BigDecimal): Float =
    if (whole.signum() == 0) 0f else part.divide(whole, 4, RoundingMode.HALF_UP).toFloat()

@Composable
private fun Bar(label: String, amount: BigDecimal, largest: BigDecimal) {
    Line(label, money(amount))
    val filled = share(amount, largest)
    LinearProgressIndicator(progress = { filled }, modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun Investments(model: MoneyViewModel, overview: MoneyOverview) {
    val budget = overview.budget
    var editing by remember { mutableStateOf<Investment?>(null) }
    var open by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Investment?>(null) }
    val total = worthOf(budget)
    Section(stringResource(R.string.finance_what_you_have)) {
        Figure(money(total))
        Note(stringResource(R.string.finance_what_note))
        overview.equity?.let {
            Line(stringResource(R.string.finance_equity), money(it))
            Line(stringResource(R.string.finance_with_house), money(total + it))
        }
    }
    val parts = allocation(budget)
    Section(stringResource(R.string.finance_where_is)) {
        if (parts.isEmpty()) Note(stringResource(R.string.finance_nothing_written))
        parts.forEach { (kind, amount) ->
            Bar(stringResource(kindName(kind)), amount, parts.first().second)
        }
    }
    Section(stringResource(R.string.finance_section_invest)) {
        if (budget.investments.isEmpty()) {
            Note(stringResource(R.string.finance_invest_empty))
        } else {
            val put = budget.investments.fold(BigDecimal.ZERO) { sum, i -> sum + i.invested }
            val now = budget.investments.fold(BigDecimal.ZERO) { sum, i -> sum + i.value }
            Line(stringResource(R.string.finance_put_in), money(put))
            Line(stringResource(R.string.finance_worth_now), money(now))
            Text(money(now - put), color = if (now < put) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary)
        }
        budget.investments.forEach { item ->
            Text("${item.name} · ${stringResource(kindName(item.kind))}",
                style = MaterialTheme.typography.titleSmall)
            Note(stringResource(R.string.finance_invest_line, money(item.invested),
                money(item.value), dateText(item.updated)))
            TextButton(onClick = { editing = item; open = true }) {
                Text(stringResource(R.string.finance_invest_edit))
            }
            TextButton(onClick = { removing = item }) {
                Text(stringResource(R.string.finance_delete))
            }
        }
        Action(R.string.finance_invest_add) { editing = null; open = true }
        Note(stringResource(R.string.finance_invest_note))
    }
    val history = budget.history.takeLast(12)
    Section(stringResource(R.string.finance_by_month)) {
        if (history.size < 2) Note(stringResource(R.string.finance_by_month_note))
        val largest = history.maxOfOrNull { it.total } ?: BigDecimal.ZERO
        history.asReversed().forEach { Bar(monthName(it.month), it.total, largest) }
    }
    if (open) InvestmentDialog(editing, { open = false }) { model.invest(editing, it) }
    removing?.let { item ->
        ConfirmDelete(item.name, { removing = null }) { model.delete(item) }
    }
}

@Composable
private fun InvestmentDialog(old: Investment?, onDismiss: () -> Unit,
                             onSave: (Investment) -> Unit) {
    val fields = listOf(
        Field("kind", R.string.finance_invest_type, old?.kind ?: "deposit",
            choices = INVESTMENT_KINDS.map { it to kindName(it) }),
        Field("name", R.string.finance_invest_name, old?.name.orEmpty(), KeyboardType.Text),
        Field("put", R.string.finance_invest_put, typed(old?.invested)),
        Field("value", R.string.finance_invest_value, typed(old?.value)),
    )
    FormDialog(R.string.finance_invest_title, fields, onDismiss) {
        val errors = mutableMapOf<String, Int>()
        val name = it["name"].orEmpty().trim().take(60)
        val put = parseAmount(it["put"].orEmpty())?.takeIf { v -> v.signum() >= 0 }
        val value = parseAmount(it["value"].orEmpty())?.takeIf { v -> v.signum() >= 0 }
        if (name.isEmpty() || looksLikeNumber(name)) errors["name"] = R.string.finance_error_name
        if (put == null) errors["put"] = R.string.finance_error_number
        if (value == null) errors["value"] = R.string.finance_error_number
        if (errors.isEmpty()) onSave(Investment(it["kind"] ?: "deposit", name, put!!, value!!, LocalDate.now()))
        errors
    }
}

@Composable
internal fun Spending(model: MoneyViewModel, overview: MoneyOverview) {
    val budget = overview.budget
    val added by model.imported.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf("") }
    val months = monthsWithSpending(budget)
    if (months.isNotEmpty()) {
        val month = chosen.takeIf { it in months } ?: months.first()
        val parts = spending(budget, month)
        val total = parts.fold(BigDecimal.ZERO) { sum, p -> sum + p.second }
        Section(stringResource(R.string.finance_where_went)) {
            Chips(months.take(6).map { it to monthName(it) }, month) { chosen = it }
            Line(stringResource(R.string.finance_spent), money(total))
            months.firstOrNull { it < month }?.let { before ->
                val was = spending(budget, before).fold(BigDecimal.ZERO) { sum, p -> sum + p.second }
                Note(stringResource(R.string.finance_month_before, monthName(before), money(was)))
            }
            parts.forEach { (category, amount) ->
                Bar(stringResource(categoryName(category)), amount, parts.first().second)
            }
        }
        val shown = budget.movements.filter { YearMonth.from(it.on).toString() == month }
        Section(stringResource(R.string.finance_payments)) {
            shown.take(SHOWN).forEach { item ->
                Line(item.description.ifEmpty { stringResource(categoryName(item.category)) },
                    money(item.amount))
                var menu by remember(item) { mutableStateOf(false) }
                TextButton(onClick = { menu = true }) {
                    Text("${dateText(item.on)} · ${stringResource(categoryName(item.category))}")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    CATEGORIES.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(stringResource(categoryName(category))) },
                            onClick = { menu = false; model.category(item, category) },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.finance_delete)) },
                        onClick = { menu = false; model.delete(item) },
                    )
                }
            }
            if (shown.size > SHOWN) Note(stringResource(R.string.finance_latest_shown, SHOWN))
        }
    }
    Section(stringResource(R.string.finance_from_bank)) {
        Note(stringResource(R.string.finance_from_bank_note))
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            label = { Text(stringResource(R.string.finance_paste_statement)) },
            minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth(),
        )
        Action(R.string.finance_read_statement) { model.import(text) }
        added?.let {
            if (it < 0) {
                Text(stringResource(R.string.finance_statement_none),
                    color = MaterialTheme.colorScheme.error)
            } else {
                Note(stringResource(R.string.finance_statement_added, it))
            }
        }
    }
}
