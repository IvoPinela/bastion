package dev.bastion.app.ui.property

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.property.parseMoney
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.parseDate
import dev.bastion.feature.property.R
import java.time.LocalDate

@Composable
internal fun CostForm(state: PropertyState, model: PropertyViewModel) {
    var kind by rememberSaveable { mutableStateOf(CostKind.CONDOMINIUM) }
    var frequency by rememberSaveable { mutableStateOf(Frequency.MONTHLY) }
    val amount = input("")
    val note = input("")
    val ends = input("")
    var pressed by rememberSaveable { mutableStateOf(false) }
    val value = parseMoney(amount.text)?.takeIf { it.signum() > 0 }
    val endsOn = parseDate(ends.text)
    val endsOk = ends.text.isBlank() || endsOn != null

    FormDialog(
        stringResource(R.string.property_add_cost), state.busy, state.dialogError, model::dismiss,
        onSave = {
            pressed = true
            if (value != null && endsOk) {
                model.addCost(FixedCost(null, kind, value, frequency, note.text.trim(), endsOn))
            }
        },
    ) {
        Choice(stringResource(R.string.property_what), kind, CostKind.entries,
            { label(it) }) { kind = it }
        MoneyEntry(R.string.property_amount, amount,
            if (pressed && value == null) stringResource(R.string.property_error_number) else null)
        Choice(stringResource(R.string.property_how_often), frequency, Frequency.entries,
            { label(it) }) { frequency = it }
        Entry(R.string.property_note, note, max = 200)
        Entry(R.string.property_ends_on, ends,
            if (pressed && !endsOk) stringResource(R.string.property_error_date) else null,
            max = 10)
    }
}

@Composable
internal fun PaymentForm(state: PropertyState, model: PropertyViewModel) {
    val amount = input("")
    val what = input("")
    val date = input(dateText(LocalDate.now()))
    var pressed by rememberSaveable { mutableStateOf(false) }
    val value = parseMoney(amount.text)?.takeIf { it.signum() > 0 }
    val day = parseDate(date.text)

    FormDialog(
        stringResource(R.string.property_add_payment), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (value != null && day != null) {
                model.addPayment(Payment(null, day, what.text.trim(), value))
            }
        },
    ) {
        MoneyEntry(R.string.property_amount, amount,
            if (pressed && value == null) stringResource(R.string.property_error_number) else null)
        Entry(R.string.property_what_for, what, max = 200)
        Entry(R.string.property_date, date,
            if (pressed && day == null) stringResource(R.string.property_error_date) else null,
            max = 10)
    }
}

@Composable
internal fun ComparableForm(state: PropertyState, model: PropertyViewModel) {
    val what = input("")
    val price = input("")
    val area = input("")
    val where = input("")
    val link = input("")
    var sold by rememberSaveable { mutableStateOf(false) }
    var pressed by rememberSaveable { mutableStateOf(false) }
    val cost = parseMoney(price.text)?.takeIf { it.signum() > 0 }
    val size = parseMoney(area.text)?.takeIf { it.signum() > 0 }
    val description = what.text.trim()

    FormDialog(
        stringResource(R.string.property_add_comparable), state.busy, state.dialogError,
        model::dismiss,
        onSave = {
            pressed = true
            if (cost != null && size != null && description.isNotEmpty()) {
                model.addComparable(
                    Comparable(null, description, cost, size, sold, LocalDate.now(),
                        link.text.trim(), where.text.trim())
                )
            }
        },
    ) {
        Entry(R.string.property_which_house, what,
            if (pressed && description.isEmpty()) {
                stringResource(R.string.property_error_description)
            } else null,
            max = 200)
        MoneyEntry(R.string.property_price, price,
            if (pressed && cost == null) stringResource(R.string.property_error_number) else null)
        MoneyEntry(R.string.property_area, area,
            if (pressed && size == null) stringResource(R.string.property_error_number) else null)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.property_was_sold), Modifier.weight(1f))
            Switch(checked = sold, onCheckedChange = { sold = it })
        }
        Entry(R.string.property_where, where, max = 300)
        Entry(R.string.property_link, link, keyboard = KeyboardType.Uri)
    }
}
