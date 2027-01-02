package dev.bastion.app.ui.finance

import dev.bastion.app.domain.localDecimals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.Certificate
import dev.bastion.app.domain.finance.balanceOf
import dev.bastion.app.domain.finance.emergencyMoney
import dev.bastion.app.domain.finance.looksLikeNumber
import dev.bastion.app.domain.finance.monthlyNeeds
import dev.bastion.app.domain.finance.monthsCovered
import dev.bastion.app.domain.finance.netInterest
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.ui.parseDate
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate

private const val IGCP_URL =
    "https://www.igcp.pt/pt/aforristas/produtos-de-aforro/certificados-de-aforro"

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
internal fun Accounts(model: MoneyViewModel, overview: MoneyOverview, edit: (String) -> Unit) {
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
        else stringResource(R.string.finance_months, localDecimals(typed(months).ifEmpty { "0" })))
        Line(stringResource(R.string.finance_money_usable), money(cash))
        Note(stringResource(R.string.finance_emergency_excluded))
    }
}

@Composable
internal fun BalancesDialog(budget: Budget, onDismiss: () -> Unit,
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
internal fun CertificateDialog(onDismiss: () -> Unit, onSave: (Certificate) -> Unit) {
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
