package dev.bastion.app.ui.finance

import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Bolt
import dev.bastion.app.ui.Red
import dev.bastion.app.ui.Blue
import dev.bastion.app.domain.finance.billSpent
import dev.bastion.app.domain.finance.BILLS
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Elderly
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.filled.AccountBalanceWallet
import dev.bastion.app.ui.Badge
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.finance.GROUPS
import dev.bastion.app.domain.finance.Limit
import dev.bastion.app.domain.finance.limitOf
import dev.bastion.app.domain.finance.recurring
import dev.bastion.app.domain.finance.subdivisions
import dev.bastion.app.ui.Ring
import dev.bastion.app.ui.categoryColor
import dev.bastion.app.ui.kindColor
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
private fun Bar(label: String, amount: BigDecimal, largest: BigDecimal, color: Color? = null,
                icon: ImageVector? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (color != null && icon != null) Badge(icon, color)
        Column(Modifier.weight(1f)) { Line(label, money(amount)) }
    }
    val filled = share(amount, largest).coerceAtMost(1f)
    LinearProgressIndicator(progress = { filled }, modifier = Modifier.fillMaxWidth(),
        color = color ?: MaterialTheme.colorScheme.primary)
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

private fun categoryIcon(category: String) = when (category) {
    "food" -> Icons.Filled.Restaurant
    "house" -> Icons.Filled.Home
    "bills" -> Icons.Filled.ReceiptLong
    "transport" -> Icons.Filled.DirectionsCar
    "health" -> Icons.Filled.Favorite
    "leisure" -> Icons.Filled.SportsEsports
    "shopping" -> Icons.Filled.ShoppingBag
    else -> Icons.Filled.MoreHoriz
}

private fun subName(name: String) = when (name) {
    "supermarket" -> R.string.finance_sub_supermarket
    "butcher_bakery" -> R.string.finance_sub_butcher
    "energy" -> R.string.finance_sub_energy
    "water" -> R.string.finance_sub_water
    "telecom" -> R.string.finance_sub_telecom
    "rides" -> R.string.finance_sub_rides
    "fuel" -> R.string.finance_sub_fuel
    "tolls" -> R.string.finance_sub_tolls
    "public" -> R.string.finance_sub_public
    "eating_out" -> R.string.finance_sub_eating
    "subscriptions" -> R.string.finance_sub_subscriptions
    "travel" -> R.string.finance_sub_travel
    else -> R.string.finance_kind_other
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

@Composable
internal fun Spending(model: MoneyViewModel, overview: MoneyOverview) {
    val budget = overview.budget
    val added by model.imported.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf("") }
    var limiting by rememberSaveable { mutableStateOf(false) }
    var allowing by rememberSaveable { mutableStateOf(false) }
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
            Ring(parts.map { categoryColor(it.first) to it.second.toFloat() }, money(total))
            parts.forEach { (category, amount) ->
                val limit = limitOf(budget, category)
                Bar(stringResource(categoryName(category)), amount, limit ?: parts.first().second,
                    categoryColor(category), categoryIcon(category))
                if (limit != null) {
                    if (amount > limit) {
                        Text(stringResource(R.string.finance_over_limit, money(amount - limit),
                            money(limit)), color = MaterialTheme.colorScheme.error)
                    } else {
                        Note(stringResource(R.string.finance_under_limit, money(limit - amount),
                            money(limit)))
                    }
                }
                val finer = subdivisions(budget, month, category)
                if (finer.isNotEmpty()) {
                    val words = finer.map { "${stringResource(subName(it.first))} ${money(it.second)}" }
                    Note(words.joinToString(" · "))
                }
            }
            Action(R.string.finance_limits) { limiting = true }
        }
        val fixed = recurring(budget)
        if (fixed.isNotEmpty()) {
            Section(stringResource(R.string.finance_repeating)) {
                val yearly = fixed.fold(BigDecimal.ZERO) { sum, p -> sum + p.second } *
                    BigDecimal(12)
                Note(stringResource(R.string.finance_repeating_note, money(yearly)))
                fixed.take(15).forEach { (name, amount) -> Line(name, money(amount)) }
            }
        }
        if (limiting) LimitsDialog(overview, { limiting = false }, model::limits)
        Section(stringResource(R.string.finance_bills)) {
            var any = false
            BILLS.forEach { (key, _) ->
                val spent = billSpent(budget, month, key)
                val limit = limitOf(budget, key)
                if (spent.signum() != 0 || limit != null) {
                    any = true
                    val over = limit != null && spent > limit
                    Bar(stringResource(billName(key)), spent, limit ?: spent,
                        if (over) Red else Blue, billIcon(key))
                    if (limit != null) {
                        if (over) {
                            Text(stringResource(R.string.finance_over_limit, money(spent - limit),
                                money(limit)), color = MaterialTheme.colorScheme.error)
                        } else {
                            Note(stringResource(R.string.finance_under_limit,
                                money(limit - spent), money(limit)))
                        }
                    }
                }
            }
            if (!any) Note(stringResource(R.string.finance_bills_empty))
            Action(R.string.finance_allowances) { allowing = true }
        }
        if (allowing) AllowancesDialog(overview, { allowing = false }, model::limits)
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
        val reading by model.image.collectAsStateWithLifecycle()
        LaunchedEffect(reading.text) { reading.text?.let { text = it } }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
            uri -> uri ?: return@rememberLauncherForActivityResult
            scope.launch {
                val data = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }
                data?.let(model::screenshot)
            }
        }
        // The button gives way to a bar while the local AI works.
        AnimatedContent(reading.busy, label = "screenshot") { busy ->
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(40.dp).padding(vertical = 16.dp))
            else Action(R.string.finance_screenshot) { picker.launch("image/*") }
        }
        Note(stringResource(if (reading.demo) R.string.finance_screenshot_demo
            else R.string.finance_screenshot_note))
        reading.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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

@Composable
private fun LimitsDialog(overview: MoneyOverview, onDismiss: () -> Unit,
                         onSave: (List<Limit>) -> Unit) {
    val fields = CATEGORIES.map {
        Field(it, categoryName(it), typed(limitOf(overview.budget, it)))
    }
    FormDialog(R.string.finance_limits, fields, onDismiss, R.string.finance_limits_note) { values ->
        val errors = mutableMapOf<String, Int>()
        val limits = CATEGORIES.mapNotNull { category ->
            val text = values[category].orEmpty()
            if (text.isBlank()) return@mapNotNull null
            val amount = parseAmount(text)
            if (amount == null || amount.signum() < 0) {
                errors[category] = R.string.finance_error_number
                null
            } else if (amount.signum() == 0) null else Limit(category, amount)
        }
        // The allowances of the bills are kept.
        if (errors.isEmpty()) {
            onSave(overview.budget.limits.filter { it.category !in CATEGORIES } + limits)
        }
        errors
    }
}

private fun billName(key: String) = when (key) {
    "electricity" -> R.string.finance_bill_electricity
    "water" -> R.string.finance_sub_water
    "gas" -> R.string.finance_bill_gas
    "internet" -> R.string.finance_sub_telecom
    "gym" -> R.string.finance_bill_gym
    "netflix" -> R.string.finance_bill_netflix
    "spotify" -> R.string.finance_bill_spotify
    else -> R.string.finance_bill_ai
}

private fun billIcon(key: String) = when (key) {
    "electricity" -> Icons.Filled.Bolt
    "water" -> Icons.Filled.WaterDrop
    "gas" -> Icons.Filled.LocalFireDepartment
    "internet" -> Icons.Filled.Wifi
    "gym" -> Icons.Filled.FitnessCenter
    "netflix" -> Icons.Filled.Movie
    "spotify" -> Icons.Filled.MusicNote
    else -> Icons.Filled.AutoAwesome
}

@Composable
private fun AllowancesDialog(overview: MoneyOverview, onDismiss: () -> Unit,
                             onSave: (List<Limit>) -> Unit) {
    val keys = BILLS.map { it.first }
    val fields = keys.map { Field(it, billName(it), typed(limitOf(overview.budget, it))) }
    FormDialog(R.string.finance_allowances, fields, onDismiss, R.string.finance_limits_note) { values ->
        val errors = mutableMapOf<String, Int>()
        val limits = keys.mapNotNull { key ->
            val value = values[key].orEmpty()
            if (value.isBlank()) return@mapNotNull null
            val amount = parseAmount(value)
            if (amount == null || amount.signum() < 0) {
                errors[key] = R.string.finance_error_number
                null
            } else if (amount.signum() == 0) null else Limit(key, amount)
        }
        if (errors.isEmpty()) {
            onSave(overview.budget.limits.filter { it.category !in keys } + limits)
        }
        errors
    }
}
