package dev.bastion.app.ui.finance

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.finance.Due
import dev.bastion.app.domain.finance.balanceOf
import dev.bastion.app.domain.finance.looksLikeNumber
import dev.bastion.app.domain.finance.upcoming
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate

@Composable
internal fun Dates(model: MoneyViewModel, overview: MoneyOverview, edit: (String) -> Unit) {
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

@Composable
internal fun PaymentDialog(onDismiss: () -> Unit, onSave: (Due) -> Unit) {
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
