package dev.bastion.app.ui.finance

import dev.bastion.app.ui.Wanted
import dev.bastion.app.ui.HouseMap
import dev.bastion.app.domain.localDecimals
import dev.bastion.app.domain.dayTimeText
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.domain.House
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.Listing
import dev.bastion.app.domain.finance.Pasted
import dev.bastion.app.domain.finance.RENT
import dev.bastion.app.domain.finance.SALE
import dev.bastion.app.domain.finance.filtered
import dev.bastion.app.domain.finance.isWebAddress
import dev.bastion.app.domain.finance.middleOf
import dev.bastion.app.domain.finance.percentAgainst
import dev.bastion.app.domain.finance.portalLinks
import dev.bastion.app.domain.finance.roomsOf
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.app.ui.parseAmount
import dev.bastion.app.usecase.finance.HomeFigures
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlin.math.abs


@Composable
internal fun SimilarScreen(house: House) {
    val model = hiltViewModel<SimilarViewModel, SimilarViewModel.Factory>(
        key = "finance-similar-${house.id}",
    ) { it.create(house.id) }
    var section by rememberSaveable { mutableStateOf(SALE) }
    LoadPage(model) { home ->
        Chips(
            listOf(
                SALE to stringResource(R.string.finance_for_sale),
                RENT to stringResource(R.string.finance_for_rent),
                "saved" to stringResource(R.string.finance_saved_tab),
            ),
            section,
        ) { section = it }
        if (section == "saved") Saved(model, home) else Search(model, home, section)
    }
}

@Composable
private fun price(value: BigDecimal, operation: String): String =
    if (operation == RENT) stringResource(R.string.finance_a_month, money(value))
    else money(value)

@Composable
private fun against(value: BigDecimal, mine: BigDecimal): String {
    val change = percentAgainst(value, mine)
    return when {
        change == 0 -> stringResource(R.string.finance_same_as_yours)
        change > 0 -> stringResource(R.string.finance_above_yours, change)
        else -> stringResource(R.string.finance_below_yours, abs(change))
    }
}

/** The owner's own figures that the listings can be compared with. */
@Composable
private fun mine(home: HomeFigures, operation: String): List<Pair<String, BigDecimal>> =
    if (operation == RENT) {
        listOfNotNull(home.rent?.let { stringResource(R.string.finance_your_rent) to it })
    } else {
        listOfNotNull(
            home.estimatePerM2?.let { stringResource(R.string.finance_your_estimate_m2) to it },
            home.paidPerM2?.let { stringResource(R.string.finance_you_paid_m2) to it },
        )
    }

@Composable
private fun Search(model: SimilarViewModel, home: HomeFigures, operation: String) {
    val results by model.results.collectAsStateWithLifecycle()
    LaunchedEffect(operation) { model.search(operation) }
    val profile = home.property.profile
    when (val answer = results[operation]) {
        null, Load.Loading -> {
            CircularProgressIndicator()
            Note(stringResource(R.string.finance_searching))
        }
        is Load.Failed -> Section {
            Text(answer.message.text(), color = MaterialTheme.colorScheme.error)
            Action(R.string.finance_retry) { model.search(operation, force = true) }
        }
        is Load.Ready -> {
            val found = answer.data
            val problem = when (found.status) {
                "not_configured" -> R.string.finance_similar_no_key
                "no_place" -> R.string.finance_similar_no_place
                "quota" -> R.string.finance_similar_quota
                else -> null
            }
            if (problem != null) {
                Section { Text(stringResource(problem)) }
            } else {
                val rooms = roomsOf(profile.typology)
                var same by rememberSaveable { mutableStateOf(false) }
                var low by rememberSaveable(operation) { mutableStateOf("") }
                var high by rememberSaveable(operation) { mutableStateOf("") }
                val shown = filtered(
                    found.listings, rooms.takeIf { same },
                    low.takeIf { it.isNotBlank() }?.let { parseAmount(it) },
                    high.takeIf { it.isNotBlank() }?.let { parseAmount(it) },
                )
                val middle = middleOf(shown.map { it.price })
                val perM2 = middleOf(shown.map { it.perM2 })
                Section(stringResource(R.string.finance_around_home)) {
                    if (found.status == "demo") {
                        Text(stringResource(R.string.finance_demo_listings),
                            color = MaterialTheme.colorScheme.error)
                    } else {
                        if ("alerts" in found.sources) {
                            Note(stringResource(R.string.finance_from_alerts,
                                fetchedText(found.fetched)))
                        }
                        if ("idealista" in found.sources) {
                            Note(stringResource(R.string.finance_listings_source,
                                fetchedText(found.fetched), found.used, found.limit))
                        }
                    }
                    Line(stringResource(R.string.finance_listings_shown),
                        "${shown.size} / ${found.listings.size}")
                    middle?.let {
                        Line(stringResource(R.string.finance_middle_price), price(it, operation))
                    }
                    perM2?.let { Line(stringResource(R.string.finance_middle_price_m2), money(it)) }
                    if (rooms != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.finance_only_rooms, rooms),
                                Modifier.weight(1f))
                            Switch(checked = same, onCheckedChange = { same = it })
                        }
                    }
                    FieldInput(Field("low", R.string.finance_price_from), low, null) { low = it }
                    FieldInput(Field("high", R.string.finance_price_to), high, null) { high = it }
                    if (operation == SALE && perM2 != null && found.status == "ok") {
                        Note(stringResource(R.string.finance_asking_note))
                        val source = stringResource(R.string.finance_median_from_listings,
                            shown.count { it.perM2 != null }, dateText(LocalDate.now()))
                        Action(R.string.finance_use_median) { model.useMedian(perM2, source) }
                    }
                    if (found.status == "ok") {
                        Action(R.string.finance_search_again) {
                            model.search(operation, force = true)
                        }
                    }
                }
                Compare(home, operation, if (operation == RENT) middle else perM2)
                if (found.status == "ok" && found.mailbox.isNotEmpty()) {
                    Section(stringResource(R.string.finance_alerts_title)) {
                        if (found.listings.isEmpty()) {
                            Text(stringResource(R.string.finance_no_alerts))
                        }
                        Note(stringResource(R.string.finance_alerts_how, found.mailbox))
                    }
                }
                if (shown.isEmpty()) Note(stringResource(R.string.finance_no_match))
                val saved = home.property.comparables.map { it.link }.filter { it.isNotEmpty() }
                    .toSet()
                shown.forEach {
                    ListingCard(model, home, it, operation, it.url.isNotEmpty() && it.url in saved)
                }
            }
        }
    }
    if (operation == SALE) Reference(model, home)
    Section(stringResource(R.string.finance_portals)) {
        val links = portalLinks(operation, profile)
        if (links.isEmpty()) {
            Note(stringResource(R.string.finance_portals_no_place))
        } else {
            Note(stringResource(R.string.finance_portals_note))
            links.forEach { (label, url) -> LinkButton(label, url) }
        }
    }
}

@Composable
private fun Reference(model: SimilarViewModel, home: HomeFigures) {
    val answer by model.reference.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.loadReference() }
    Section(stringResource(R.string.finance_reference_title)) {
        val found = answer
        val value = found?.value
        if (found == null) {
            CircularProgressIndicator()
        } else if (value == null) {
            Note(stringResource(when (found.status) {
                "no_place" -> R.string.finance_reference_no_place
                "not_found" -> R.string.finance_reference_not_found
                else -> R.string.finance_reference_unavailable
            }))
            if (found.status == "unavailable") {
                Action(R.string.finance_retry) { model.loadReference(force = true) }
            }
        } else {
            Line(stringResource(R.string.finance_reference_m2, found.municipality), money(value))
            if (found.status == "demo") {
                Note(stringResource(R.string.finance_reference_demo))
            } else {
                Note(stringResource(R.string.finance_reference_source, found.period))
                val area = home.property.finance.areaM2
                if (area.signum() > 0) {
                    Line(stringResource(R.string.finance_reference_area), money(value * area))
                }
                val source = "INE, ${found.municipality}, ${found.period}"
                Action(R.string.finance_use_median) { model.useMedian(value, source) }
            }
        }
    }
}

private fun fetchedText(fetched: String): String = try {
    dayTimeText(OffsetDateTime.parse(fetched).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime())
} catch (e: DateTimeParseException) {
    "-"
}

@Composable
private fun Compare(home: HomeFigures, operation: String, middle: BigDecimal?) {
    val figures = mine(home, operation)
    Section(stringResource(R.string.finance_compared)) {
        if (figures.isEmpty()) {
            Note(stringResource(if (operation == RENT) R.string.finance_compare_rent_missing
            else R.string.finance_compare_sale_missing))
        } else if (middle == null) {
            Note(stringResource(R.string.finance_no_match))
        } else {
            Line(stringResource(if (operation == RENT) R.string.finance_middle_price
            else R.string.finance_middle_price_m2), money(middle))
            figures.forEach { (label, figure) ->
                Line(label, money(figure))
                Text(stringResource(R.string.finance_listings_are, against(middle, figure)))
            }
        }
    }
}

@Composable
private fun ListingCard(model: SimilarViewModel, home: HomeFigures, listing: Listing,
                        operation: String, saved: Boolean) {
    Section {
        Text(listing.title, style = MaterialTheme.typography.titleSmall)
        Figure(price(listing.price, operation))
        listing.match?.let {
            Text(stringResource(R.string.finance_match, it),
                color = MaterialTheme.colorScheme.primary)
        }
        val perM2 = listing.perM2?.let { stringResource(R.string.finance_per_m2, money(it)) }
        Note(listOfNotNull(
            if (listing.areaM2.signum() != 0) "${localDecimals(typed(listing.areaM2))} m²" else null,
            if (listing.rooms != 0) "T${listing.rooms}" else null,
            perM2,
            listing.source.ifEmpty { null },
        ).joinToString(" · "))
        val figure = if (operation == RENT) listing.price else listing.perM2
        val first = mine(home, operation).firstOrNull()
        if (figure != null && first != null) Note(against(figure, first.second))
        LinkButton(stringResource(R.string.finance_open_listing), listing.url)
        // Only sales become comparables: a rent would spoil the value of the house.
        if (operation == SALE && listing.areaM2.signum() > 0 && !saved) {
            TextButton(onClick = {
                model.keep(Comparable(null, listing.title, listing.price, listing.areaM2, false,
                    LocalDate.now(), listing.url, home.property.profile.postalCode))
            }) { Text(stringResource(R.string.finance_keep)) }
        }
    }
}

@Composable
private fun Saved(model: SimilarViewModel, home: HomeFigures) {
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Pasted?>(null) }
    var nothing by remember { mutableStateOf(false) }
    var form by rememberSaveable { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf<Comparable?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }

    Section(stringResource(R.string.finance_paste_title)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            label = { Text(stringResource(R.string.finance_paste_label)) },
            isError = nothing, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(),
        )
        Action(R.string.finance_read_listing) {
            val read = model.readListing(text)
            nothing = read.price == null && read.url.isEmpty()
            if (!nothing) {
                found = read
                form += 1
                adding = true
            }
        }
        if (nothing) {
            Text(stringResource(R.string.finance_paste_nothing),
                color = MaterialTheme.colorScheme.error)
        }
        if (found?.looksLikeRent == true) {
            Text(stringResource(R.string.finance_looks_rent),
                color = MaterialTheme.colorScheme.error)
        }
        Action(R.string.finance_add_by_hand) {
            found = null
            form += 1
            adding = true
        }
    }
    if (adding) {
        androidx.compose.runtime.key(form) {
            ListingDialog(found ?: Pasted(), { adding = false }) {
                model.keep(it)
                text = ""
                found = null
            }
        }
    }

    val kept = home.property.comparables
    val ownCode = home.property.profile.postalCode
    val houseName = stringResource(R.string.finance_this_house)
    val wanted = remember(home.property) {
        listOfNotNull(ownCode.takeIf { it.isNotEmpty() }?.let { Wanted(houseName, it, true) }) +
            kept.mapNotNull { item ->
                Regex("""\b\d{4}-\d{3}\b""").find(item.location)
                    ?.let { Wanted(item.description, it.value, false) }
            }
    }
    HouseMap(wanted, model::locate)
    if (kept.isEmpty()) Note(stringResource(R.string.finance_nothing_kept))
    kept.forEach { item ->
        Section {
            Text(item.description, style = MaterialTheme.typography.titleSmall)
            Figure(money(item.price))
            Note("${localDecimals(typed(item.areaM2))} m² · ${dateText(item.seenOn)}")
            LinkButton(stringResource(R.string.finance_open_listing), item.link)
            TextButton(onClick = { removing = item }) {
                Text(stringResource(R.string.finance_delete))
            }
        }
    }
    removing?.let { item ->
        ConfirmDelete(item.description, { removing = null }) { model.delete(item) }
    }
}

@Composable
private fun ListingDialog(draft: Pasted, onDismiss: () -> Unit, onSave: (Comparable) -> Unit) {
    val fields = listOf(
        Field("name", R.string.finance_short_name, draft.title, KeyboardType.Text),
        Field("link", R.string.finance_listing_link, draft.url, KeyboardType.Uri),
        Field("price", R.string.finance_price, typed(draft.price)),
        Field("area", R.string.finance_area, typed(draft.area)),
        Field("code", R.string.finance_postal_code, draft.postalCode, KeyboardType.Text),
    )
    FormDialog(R.string.finance_keep_listing, fields, onDismiss, R.string.finance_check_figures) {
        val errors = mutableMapOf<String, Int>()
        val name = it["name"].orEmpty().trim().take(120)
        val link = it["link"].orEmpty().trim()
        val price = parseAmount(it["price"].orEmpty())?.takeIf { v -> v.signum() > 0 }
        val area = parseAmount(it["area"].orEmpty())?.takeIf { v -> v.signum() > 0 }
        if (name.isEmpty()) errors["name"] = R.string.finance_error_name
        if (link.isNotEmpty() && (!isWebAddress(link) || link.length > 2000)) {
            errors["link"] = R.string.finance_error_link
        }
        if (price == null) errors["price"] = R.string.finance_error_number
        if (area == null) errors["area"] = R.string.finance_error_number
        if (errors.isEmpty()) {
            onSave(Comparable(null, name, price!!, area!!, false, LocalDate.now(), link,
                it["code"].orEmpty().trim().take(300)))
        }
        errors
    }
}
