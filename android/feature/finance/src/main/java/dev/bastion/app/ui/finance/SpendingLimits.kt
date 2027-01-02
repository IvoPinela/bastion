package dev.bastion.app.ui.finance

import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.MoneyOverview
import dev.bastion.feature.finance.R
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Bolt
import dev.bastion.app.domain.finance.BILLS
import dev.bastion.app.domain.finance.Limit
import dev.bastion.app.domain.finance.limitOf
import dev.bastion.app.domain.finance.CATEGORIES

internal fun billName(key: String) = when (key) {
    "electricity" -> R.string.finance_bill_electricity
    "water" -> R.string.finance_sub_water
    "gas" -> R.string.finance_bill_gas
    "internet" -> R.string.finance_sub_telecom
    "gym" -> R.string.finance_bill_gym
    "netflix" -> R.string.finance_bill_netflix
    "spotify" -> R.string.finance_bill_spotify
    else -> R.string.finance_bill_ai
}

internal fun billIcon(key: String) = when (key) {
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
internal fun LimitsDialog(overview: MoneyOverview, onDismiss: () -> Unit,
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

@Composable
internal fun AllowancesDialog(overview: MoneyOverview, onDismiss: () -> Unit,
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
