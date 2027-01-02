package dev.bastion.app.ui.finance

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import android.app.NotificationManager
import dev.bastion.app.data.statement.STATEMENT_NOTICE
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.YearMonth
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
import androidx.compose.ui.unit.dp
import dev.bastion.app.domain.finance.limitOf
import dev.bastion.app.domain.finance.recurring
import dev.bastion.app.domain.finance.subdivisions
import dev.bastion.app.ui.Ring
import dev.bastion.app.ui.categoryColor
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.domain.finance.CATEGORIES
import dev.bastion.app.domain.finance.monthsWithSpending
import dev.bastion.app.domain.finance.spending

private const val SHOWN = 60

internal fun categoryName(category: String) = when (category) {
    "food" -> R.string.finance_cat_food
    "house" -> R.string.finance_cat_house
    "bills" -> R.string.finance_cat_bills
    "transport" -> R.string.finance_cat_transport
    "health" -> R.string.finance_cat_health
    "leisure" -> R.string.finance_cat_leisure
    "shopping" -> R.string.finance_cat_shopping
    else -> R.string.finance_cat_other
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
        if (limiting) {
            val opened = remember { overview }
            LimitsDialog(opened, { limiting = false }) { model.limits(it, opened.budget.version) }
        }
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
        if (allowing) {
            val opened = remember { overview }
            AllowancesDialog(opened, { allowing = false }) {
                model.limits(it, opened.budget.version)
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
        val reading by model.image.collectAsStateWithLifecycle()
        val shownIn = LocalContext.current
        // Placed once, so that a rotation does not add it again to the edited text.
        var placed by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(reading.text, reading.problem) {
            if (reading.text != null || reading.problem != null) {
                shownIn.getSystemService(NotificationManager::class.java).cancel(STATEMENT_NOTICE)
            }
            // What was typed or pasted is not replaced.
            reading.text?.takeIf { it.isNotEmpty() && it != placed && it !in text }?.let {
                placed = it
                text = if (text.isBlank()) it else "$text\n$it"
            }
        }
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
        Note(stringResource(when {
            reading.demo -> R.string.finance_screenshot_demo
            reading.busy -> R.string.finance_screenshot_leave
            reading.text == "" -> R.string.finance_statement_none
            else -> R.string.finance_screenshot_note
        }))
        if (reading.busy || reading.text != null || reading.problem != null) {
            TextButton(onClick = model::discardScreenshot) {
                Text(stringResource(R.string.finance_screenshot_discard))
            }
        }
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
