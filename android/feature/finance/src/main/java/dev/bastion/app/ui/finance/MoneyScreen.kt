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
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.House
import dev.bastion.app.ui.money
import dev.bastion.feature.finance.R
import dev.bastion.app.domain.finance.spending

@Composable
internal fun MoneyScreen(house: House, openSpending: Boolean = false, onOpened: () -> Unit = {}) {
    val model = hiltViewModel<MoneyViewModel, MoneyViewModel.Factory>(
        key = "finance-money-${house.id}",
    ) { it.create(house.id) }
    var section by rememberSaveable { mutableStateOf("month") }
    var dialog by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(openSpending) {
        if (openSpending) {
            section = "spending"
            onOpened()
        }
    }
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
        // The figures a dialog was filled with: saving over newer ones is refused.
        val opened = remember(dialog) { overview.budget }
        when (dialog) {
            "month" -> MonthDialog(opened, close, model::month)
            "balances" -> BalancesDialog(opened, close) { model.balances(it, opened.version) }
            "certificate" -> CertificateDialog(close) { model.add(it) }
            "payment" -> PaymentDialog(close) { model.add(it) }
        }
    }
}
