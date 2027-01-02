package dev.bastion.app.ui.property

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.property.parseMoney
import java.math.BigDecimal
import java.math.RoundingMode

/** An amount as a text field starts with it: empty when not set. */
internal fun amountText(value: BigDecimal): String =
    if (value.signum() == 0) "" else value.setScale(2, RoundingMode.HALF_EVEN).toPlainString()

/** Empty means zero, "not set". */
internal fun amountOrZero(text: String): BigDecimal? =
    if (text.isBlank()) BigDecimal.ZERO else parseMoney(text)

internal fun between(value: BigDecimal?, low: Int, high: Int): Boolean =
    value != null && value >= BigDecimal(low) && value <= BigDecimal(high)

/** A text field whose content survives rotation. */
internal class Input(val text: String, val set: (String) -> Unit)

@Composable
internal fun input(initial: String): Input {
    var text by rememberSaveable { mutableStateOf(initial) }
    return Input(text) { text = it }
}

@Composable
internal fun Entry(
    label: Int,
    field: Input,
    error: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    max: Int = 2000,
    help: Int? = null,
) {
    Field(stringResource(label), field.text, { field.set(it.take(max)) }, error, keyboard,
        help?.let { stringResource(it) })
}

@Composable
internal fun MoneyEntry(label: Int, field: Input, error: String? = null) =
    Entry(label, field, error, KeyboardType.Decimal, 20)
