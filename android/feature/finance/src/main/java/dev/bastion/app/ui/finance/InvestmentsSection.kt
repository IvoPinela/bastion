package dev.bastion.app.ui.finance

import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.finance.looksLikeNumber
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Elderly
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.filled.AccountBalanceWallet
import dev.bastion.app.domain.finance.GROUPS
import dev.bastion.app.ui.Ring
import dev.bastion.app.ui.kindColor
import androidx.compose.material3.TextButton
import dev.bastion.app.domain.finance.INVESTMENT_KINDS
import dev.bastion.app.domain.finance.Investment
import dev.bastion.app.domain.finance.allocation
import dev.bastion.app.domain.finance.worthOf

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

private fun groupName(group: String) = when (group) {
    "available" -> R.string.finance_group_available
    "retirement" -> R.string.finance_group_retirement
    "markets" -> R.string.finance_group_markets
    "crypto" -> R.string.finance_kind_crypto
    else -> R.string.finance_kind_other
}

private fun kindIcon(kind: String) = when (kind) {
    "accounts" -> Icons.Filled.AccountBalanceWallet
    "certificates" -> Icons.Filled.WorkspacePremium
    "deposit" -> Icons.Filled.Savings
    "ppr" -> Icons.Filled.Elderly
    "funds" -> Icons.Filled.PieChart
    "shares" -> Icons.Filled.ShowChart
    "crypto" -> Icons.Filled.CurrencyBitcoin
    else -> Icons.Filled.MoreHoriz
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
        if (parts.isNotEmpty()) {
            Ring(parts.map { kindColor(it.first) to it.second.toFloat() }, money(total))
        }
        val held = parts.toMap()
        GROUPS.forEach { (group, kinds) ->
            val mine = kinds.mapNotNull { kind -> held[kind]?.let { kind to it } }
            if (mine.isNotEmpty()) {
                Line(stringResource(groupName(group)),
                    money(mine.fold(BigDecimal.ZERO) { sum, p -> sum + p.second }))
                mine.forEach { (kind, amount) ->
                    Bar(stringResource(kindName(kind)), amount, total, kindColor(kind),
                        kindIcon(kind))
                }
            }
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
