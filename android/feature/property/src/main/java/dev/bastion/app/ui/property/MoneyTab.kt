package dev.bastion.app.ui.property

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.property.isSimilar
import dev.bastion.app.domain.property.monthlyCosts
import dev.bastion.app.domain.property.priceRange
import dev.bastion.app.domain.property.pricePerM2
import dev.bastion.app.domain.property.searchLinks
import dev.bastion.app.domain.property.shownCents
import dev.bastion.app.domain.property.yearlyCosts
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.usecase.property.PropertyOverview
import dev.bastion.feature.property.R
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
private fun orUnknown(value: BigDecimal?) = value?.let { money(it) } ?: "-"

@Composable
private fun AddButton(text: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Add, null)
        Text(stringResource(text))
    }
}

@Composable
internal fun MoneyTab(overview: PropertyOverview, model: PropertyViewModel) {
    val property = overview.property
    val finance = property.finance
    val result = overview.valuation
    val context = LocalContext.current
    val price = finance.purchasePrice
    val hasPrice = price.signum() != 0

    fun open(address: String) {
        if (!context.view(address)) model.notify(R.string.property_no_app)
    }

    TabColumn {
        item {
            Section(stringResource(R.string.property_estimated_value)) {
                Big(orUnknown(result.value))
                val value = result.value
                Text(
                    when {
                        !hasPrice -> stringResource(R.string.property_hint_price)
                        value == null -> stringResource(R.string.property_hint_value)
                        value >= result.invested -> stringResource(
                            R.string.property_worth_more, money(value - result.invested))
                        else -> stringResource(
                            R.string.property_worth_less, money(result.invested - value))
                    }
                )
                CertificateNotice(property.profile)
            }
        }
        item {
            Section(stringResource(R.string.property_purchase)) {
                Muted(stringResource(R.string.property_still_to_pay))
                Big(if (hasPrice) money(result.remaining)
                    else stringResource(R.string.property_set_price))
                if (hasPrice) {
                    val done = result.paid.divide(price, 4, RoundingMode.HALF_EVEN)
                        .min(BigDecimal.ONE).toFloat()
                    LinearProgressIndicator(progress = { done }, Modifier.fillMaxWidth())
                }
                Figure(stringResource(R.string.property_purchase_price),
                    if (hasPrice) money(price) else "-")
                Figure(stringResource(R.string.property_paid), money(result.paid))
                property.payments.forEach { payment ->
                    val amount = money(payment.amount)
                    val detail = "${dateText(payment.paidOn)} ${payment.description}".trim()
                    ItemRow(amount, detail, {
                        model.deletePayment(payment.id.orEmpty(), "$amount, $detail")
                    })
                }
                AddButton(R.string.property_add_payment) { model.show(Dialog.AddPayment) }
            }
        }
        item {
            Section(stringResource(R.string.property_value_profit)) {
                Muted(result.source?.let { stringResource(R.string.property_from, label(it)) }
                    ?: stringResource(R.string.property_hint_value))
                Figure(stringResource(R.string.property_estimated_value), orUnknown(result.value))
                result.priceM2?.let {
                    Figure(stringResource(R.string.property_price_m2), money(it))
                }
                Figure(stringResource(R.string.property_appreciation),
                    orUnknown(result.appreciation))
                Figure(stringResource(R.string.property_works_spent), money(overview.works))
                Figure(stringResource(R.string.property_total_invested), money(result.invested))
                Figure(stringResource(R.string.property_agency_fee), orUnknown(result.saleFee))
                HorizontalDivider()
                Figure(stringResource(R.string.property_profit), orUnknown(result.profit))
                Muted(stringResource(R.string.property_profit_note))
                Button(onClick = { model.show(Dialog.EditFigures) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Edit, null)
                    Text(stringResource(R.string.property_edit_figures))
                }
            }
        }
        item {
            Section(stringResource(R.string.property_fixed_costs)) {
                Muted(stringResource(R.string.property_per_month))
                Big(money(monthlyCosts(property.costs)))
                Figure(stringResource(R.string.property_per_year),
                    money(yearlyCosts(property.costs)))
                property.costs.forEach { cost ->
                    val name = label(cost.kind)
                    val detail = listOf("${money(cost.amount)} · ${label(cost.frequency)}", cost.note)
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                    ItemRow(name, detail, {
                        model.deleteCost(cost.id.orEmpty(), "$name, $detail")
                    })
                }
                AddButton(R.string.property_add_cost) { model.show(Dialog.AddCost) }
            }
        }
        item {
            Section(stringResource(R.string.property_comparables)) {
                if (property.comparables.isEmpty()) {
                    Muted(stringResource(R.string.property_comparables_empty))
                }
                property.comparables.forEach { house ->
                    val similar = if (isSimilar(house.price, house.areaM2, result.value,
                            finance.areaM2)) stringResource(R.string.property_similar) + " · "
                    else ""
                    val state = stringResource(
                        if (house.sold) R.string.property_sold else R.string.property_asking)
                    val area = house.areaM2.setScale(0, RoundingMode.HALF_EVEN).toPlainString()
                    val perM2 = pricePerM2(house)?.let { money(shownCents(it)) } ?: "-"
                    val detail = "$similar$state ${money(house.price)} · $area m² · $perM2/m² · " +
                        dateText(house.seenOn)
                    ItemRow(house.description, detail, {
                        model.deleteComparable(house.id.orEmpty(), house.description)
                    }) {
                        if (house.location.isNotEmpty()) {
                            IconButton(onClick = { open("geo:0,0?q=" + Uri.encode(house.location)) }) {
                                Icon(Icons.Filled.Map, stringResource(
                                    R.string.property_map_item, house.description))
                            }
                        }
                        if (house.link.startsWith("https://")) {
                            IconButton(onClick = { open(house.link) }) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(
                                    R.string.property_open_item, house.description))
                            }
                        }
                    }
                }
                AddButton(R.string.property_add_comparable) { model.show(Dialog.AddComparable) }
            }
        }
        item {
            val profile = property.profile
            val links = searchLinks(profile.type, profile.typology,
                profile.municipality.ifEmpty { profile.city })
            Section(stringResource(R.string.property_search_title)) {
                result.value?.takeIf { it.signum() != 0 }?.let {
                    val (low, high) = priceRange(it)
                    Figure(stringResource(R.string.property_price_range),
                        "${money(low)} - ${money(high)}")
                }
                Muted(stringResource(
                    if (links.isEmpty()) R.string.property_search_no_place
                    else R.string.property_search_note))
                links.forEach { (name, address) ->
                    OutlinedButton(onClick = { open(address) }, Modifier.fillMaxWidth()) {
                        Text(name)
                    }
                }
            }
        }
    }
}
