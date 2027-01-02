package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder

// Similar homes (client/logic/listings.py and search.py) and reading a pasted advert
// (client/logic/paste.py).

const val SALE = "sale"
const val RENT = "rent"

data class Listing(
    val id: String,
    val title: String,
    val price: BigDecimal,
    val areaM2: BigDecimal,
    val rooms: Int,
    val url: String = "",
    /** 0 to 100, how alike the owner's home. */
    val match: Int? = null,
    val source: String = "",
) {
    val perM2: BigDecimal?
        get() = if (areaM2.signum() == 0 || price.signum() == 0) null
        else price.divide(areaM2, 2, RoundingMode.HALF_UP)
}

data class SimilarAnswer(
    /** "ok", "demo", "not_configured", "no_place" or "quota". */
    val status: String,
    val listings: List<Listing> = emptyList(),
    val fetched: String = "",
    val used: Int = 0,
    val limit: Int = 0,
    /** "alerts" and "idealista", those that answered. */
    val sources: List<String> = emptyList(),
    /** Where the portals should e-mail their alerts. */
    val mailbox: String = "",
)

/** INE's median sale price per m². [status]: "ok", "demo", "no_place", "not_found", "unavailable". */
data class PriceReference(
    val status: String,
    val value: BigDecimal? = null,
    val period: String = "",
    val municipality: String = "",
)

/** Bedrooms of a Portuguese typology: "T3" or "T3+1" is 3. */
fun roomsOf(typology: String): Int? =
    Regex("""^\s*[TV](\d{1,3})""", RegexOption.IGNORE_CASE).find(typology)?.groupValues?.get(1)?.toInt()

fun filtered(listings: List<Listing>, rooms: Int? = null, low: BigDecimal? = null,
             high: BigDecimal? = null): List<Listing> = listings.filter {
    (rooms == null || it.rooms == rooms) &&
        (low == null || it.price >= low) && (high == null || it.price <= high)
}

fun middleOf(values: List<BigDecimal?>): BigDecimal? {
    val ordered = values.filterNotNull().filter { it.signum() != 0 }.sorted()
    if (ordered.isEmpty()) return null
    val middle = ordered.size / 2
    val pair = if (ordered.size % 2 == 0) ordered.subList(middle - 1, middle + 1)
    else listOf(ordered[middle])
    return pair.total().over(pair.size.toBigDecimal()).setScale(2, RoundingMode.HALF_UP)
}

/** Whole percent by which [value] stands above (or below) [mine]. */
fun percentAgainst(value: BigDecimal, mine: BigDecimal): Int =
    ((value - mine).over(mine) * HUNDRED).setScale(0, RoundingMode.HALF_EVEN).toInt()

private val PORTALS = listOf(
    "Idealista" to "idealista.pt", "RE/MAX" to "remax.pt", "ERA" to "era.pt",
    "Imovirtual" to "imovirtual.com", "SuperCasa" to "supercasa.pt",
    "Casa SAPO" to "casa.sapo.pt", "OLX" to "olx.pt", "CustoJusto" to "custojusto.pt",
)

private fun encoded(text: String) = URLEncoder.encode(text, "UTF-8")

/** (label, address) of ready searches. Nothing is sent until the user opens one. */
fun portalLinks(operation: String, profile: Profile): List<Pair<String, String>> {
    val place = listOf(profile.postalCode, profile.city.ifEmpty { profile.municipality })
        .filter { it.isNotEmpty() }.joinToString(" ")
    if (place.isEmpty()) return emptyList()
    val types = buildMap {
        put("apartment", "apartamento")
        put("house", "moradia")
        if (operation == SALE) put("land", "terreno")
    }
    val what = listOf(types[profile.propertyType] ?: "casa", profile.typology)
        .filter { it.isNotEmpty() }.joinToString(" ")
    val verb = if (operation == SALE) "comprar" else "arrendar"
    val found = PORTALS.map { (label, domain) ->
        label to "https://www.google.com/search?q=" + encoded("site:$domain $verb $what $place")
    }
    if (operation != SALE) return found
    val map = "https://www.google.com/maps/search/?api=1&query=" + encoded("$what à venda $place")
    return listOf("Google Maps" to map) + found
}

private const val MAX_TEXT = 20_000
private const val NUMBER =
    """(\d{1,3}(?:[ .\u00a0\u202f]\d{3})+(?:,\d{1,2})?|\d+(?:,\d{1,2})?)"""
private const val GAP = """[\s\u00a0\u202f]*"""
private val PRICE = Regex("""(?:€$GAP$NUMBER|$NUMBER$GAP(?:€|EUR\b))(?!$GAP/$GAP[mM])""",
    RegexOption.IGNORE_CASE)
private val AREA = Regex("""(?<![€\d/])$NUMBER${GAP}m(?:²|2\b)""", RegexOption.IGNORE_CASE)
private val URL = Regex("""https?://[^\s<>"']+""")
private val TYPOLOGY = Regex("""\bT([0-9])(?!\d)""")
private val CODE = Regex("""\b\d{4}-\d{3}\b""")

/** What was found in a pasted advert. It only fills a form that the owner checks. */
data class Pasted(
    val title: String = "",
    val price: BigDecimal? = null,
    val area: BigDecimal? = null,
    val typology: String = "",
    val url: String = "",
    val postalCode: String = "",
) {
    val looksLikeRent: Boolean get() = price != null && price < BigDecimal(10_000)
}

private fun amount(text: String): BigDecimal? =
    text.replace(Regex("""[ .\u00a0\u202f]"""), "").replace(',', '.').toBigDecimalOrNull()

fun readListing(pasted: String): Pasted {
    val text = pasted.take(MAX_TEXT)
    val url = URL.find(text)?.value.orEmpty()
    // The first amount large enough to be a price or a monthly rent.
    val price = PRICE.findAll(text)
        .mapNotNull { amount(it.groupValues[1].ifEmpty { it.groupValues[2] }) }
        .firstOrNull { it >= HUNDRED }
    val area = AREA.findAll(text).mapNotNull { amount(it.groupValues[1]) }
        .firstOrNull { it >= BigDecimal.TEN && it <= BigDecimal(100_000) }
    val typology = TYPOLOGY.find(text)?.let { "T" + it.groupValues[1] }.orEmpty()
    val title = text.lines().map { it.trim() }
        .firstOrNull { it.length > 8 && URL.matchAt(it, 0) == null }.orEmpty()
    return Pasted(title.take(120), price, area, typology,
        url.trimEnd('.', ',', ')'), CODE.find(text)?.value.orEmpty())
}
