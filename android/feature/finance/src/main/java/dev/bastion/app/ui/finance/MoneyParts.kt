package dev.bastion.app.ui.finance

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.finance.parseRate
import dev.bastion.app.ui.money
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import dev.bastion.app.ui.Badge
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LinearProgressIndicator
import java.math.RoundingMode

internal val HUNDRED = BigDecimal(100)

@Composable
internal fun DeleteRow(title: String, detail: String, onDelete: () -> Unit) {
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

internal fun rate(text: String): BigDecimal? =
    if (text.isBlank()) BigDecimal.ZERO else parseRate(text)

internal fun monthName(stamp: String) = "${stamp.substring(5)}/${stamp.substring(0, 4)}"

private fun share(part: BigDecimal, whole: BigDecimal): Float =
    if (whole.signum() == 0) 0f else part.divide(whole, 4, RoundingMode.HALF_UP).toFloat()

@Composable
internal fun Bar(label: String, amount: BigDecimal, largest: BigDecimal, color: Color? = null,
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
