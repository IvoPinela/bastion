package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.net.URI
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.LocalDate

// Euribor from the European Central Bank and headlines from RSS feeds, as in
// client/logic/news.py. Everything that arrives is data: checked, and only shown as text.

private const val MAX_HEADLINES = 40
private const val SHOWN = 6

private const val ECB = "https://data-api.ecb.europa.eu/service/data/FM/" +
    "M.U2.EUR.RT.MM.EURIBOR%s_.HSTA?lastNObservations=36&format=csvdata"

/** Months of each Euribor, with its monthly average series. */
val EURIBOR_URLS: Map<Int, String> = linkedMapOf(
    3 to ECB.format("3MD"), 6 to ECB.format("6MD"), 12 to ECB.format("1YD"),
)

private fun google(query: String) = "https://news.google.com/rss/search?q=" +
    URLEncoder.encode(query, "UTF-8") + "&hl=pt-PT&gl=PT&ceid=PT:pt-150"

const val OFFICIAL_URL = "https://files.diariodarepublica.pt/rss/serie1.xml"
const val OFFICIAL_NAME = "Diário da República"
val RENT_URL = google("lei arrendamento Portugal when:60d")
val EURIBOR_NEWS_URL = google("Euribor when:30d")

/** Key to (name, feed) of the newspapers. */
val PUBLISHERS: Map<String, Pair<String, String>> = linkedMapOf(
    "observador" to ("Observador" to "https://observador.pt/seccao/economia/habitacao/feed/"),
    "dn" to ("DN / Dinheiro Vivo" to "https://www.dinheirovivo.pt/feed"),
    "eco" to ("ECO" to "https://eco.sapo.pt/feed/"),
    "rtp" to ("RTP" to "https://www.rtp.pt/noticias/rss/economia"),
    "negocios" to ("Jornal de Negócios" to "https://www.jornaldenegocios.pt/rss"),
)

private const val HOUSING_WORDS = """\b(arrendament[\p{L}\p{N}_]*|arrendatári[\p{L}\p{N}_]*|""" +
    """inquilin[\p{L}\p{N}_]*|senhori[\p{L}\p{N}_]*|""" +
    """rendas?\s+(?:de\s+casa|habita)[\p{L}\p{N}_]*|habitação)"""
private val HOUSING_REGEX = Regex(HOUSING_WORDS, RegexOption.IGNORE_CASE)
// Headlines say just "rendas"; the gazette needs the longer forms above.
private val RENT_TOPIC = Regex("""$HOUSING_WORDS|\brendas\b|\bdespejos?\b""", RegexOption.IGNORE_CASE)
private val EURIBOR_TOPIC = Regex("eur[ií]bor", RegexOption.IGNORE_CASE)

enum class Topic { RENT, EURIBOR }

data class Headline(val title: String, val source: String, val day: LocalDate?, val link: String)

/** The text of one item of a feed, before any check. */
data class FeedItem(
    val title: String = "",
    val link: String = "",
    val source: String = "",
    val pubDate: String = "",
    val description: String = "",
)

private val MONTH_VALUE = Regex("""\d{4}-(0[1-9]|1[0-2])""")

private fun csvLine(line: String): List<String> {
    val found = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i]
        when {
            quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> { found += cell.toString(); cell.clear() }
            else -> cell.append(c)
        }
        i++
    }
    found += cell.toString()
    return found
}

/** (month "YYYY-MM", rate in percent), oldest first. */
fun parseEuribor(text: String): List<Pair<String, BigDecimal>> {
    val lines = text.removePrefix("\uFEFF").lines().filter { it.isNotBlank() }
    val header = lines.firstOrNull()?.let(::csvLine).orEmpty()
    val period = header.indexOf("TIME_PERIOD")
    val observed = header.indexOf("OBS_VALUE")
    val found = sortedMapOf<String, BigDecimal>()
    if (period >= 0 && observed >= 0) {
        for (line in lines.drop(1)) {
            val cells = csvLine(line)
            val month = cells.getOrNull(period).orEmpty()
            val value = cells.getOrNull(observed)?.toBigDecimalOrNull() ?: continue
            if (MONTH_VALUE.matches(month) && value > BigDecimal(-5) && value < BigDecimal(30)) {
                found[month] = value
            }
        }
    }
    require(found.isNotEmpty()) { "No Euribor values." }
    return found.map { it.key to it.value }
}

private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
    "nov", "dec")
private val MAIL_DATE = Regex("""(\d{1,2})\s+([A-Za-z]{3})[a-z]*\s+(\d{4})""")
private val ISO_DATE = Regex("""(\d{4})-(\d{2})-(\d{2})""")

private fun date(year: Int, month: Int, day: Int): LocalDate? =
    try { LocalDate.of(year, month, day) } catch (e: DateTimeException) { null }

internal fun dayOf(pubDate: String, title: String): LocalDate? {
    MAIL_DATE.find(pubDate)?.destructured?.let { (day, month, year) ->
        date(year.toInt(), MONTHS.indexOf(month.lowercase()) + 1, day.toInt())?.let { return it }
    }
    val found = ISO_DATE.find(title) ?: return null
    val (year, month, day) = found.destructured
    return date(year.toInt(), month.toInt(), day.toInt())
}

private fun String.flat() = trim().split(Regex("""\s+""")).joinToString(" ")

private fun webLink(link: String): Boolean = try {
    val uri = URI(link)
    uri.scheme?.lowercase() in listOf("http", "https") && !uri.rawAuthority.isNullOrEmpty()
} catch (e: java.net.URISyntaxException) {
    false
}

private fun headline(item: FeedItem, title: String, source: String): Headline? {
    val link = item.link.flat()
    if (title.isEmpty() || !webLink(link)) return null
    return Headline(title.take(220), source.take(60), dayOf(item.pubDate, item.title.flat()), link)
}

/** A Google News feed, newest first. */
fun newsOf(items: List<FeedItem>): List<Headline> = newest(items.mapNotNull {
    val source = it.source.flat()
    var title = it.title.flat()
    if (source.isNotEmpty()) title = title.removeSuffix(" - $source")
    headline(it, title, source.ifEmpty { "Google News" })
})

/** A newspaper's feed, only what speaks of housing, renting or the Euribor. */
fun publisherNews(items: List<FeedItem>, source: String): List<Headline> = newest(items.mapNotNull {
    val title = it.title.flat()
    if (RENT_TOPIC.containsMatchIn(title) || EURIBOR_TOPIC.containsMatchIn(title)) {
        headline(it, title, source)
    } else null
})

/** The day's official gazette, only what speaks of housing or renting. */
fun officialNews(items: List<FeedItem>): List<Headline> = newest(items.mapNotNull {
    val name = it.title.flat()
    val summary = it.description.flat()
    if (!HOUSING_REGEX.containsMatchIn("$name $summary")) return@mapNotNull null
    val short = name.substringBefore(" - ").trim()
    headline(it, if (summary.isEmpty()) short else "$short: $summary", OFFICIAL_NAME)
})

fun newest(headlines: List<Headline>): List<Headline> =
    headlines.sortedByDescending { it.day ?: LocalDate.MIN }
        .distinctBy { it.title.lowercase() }
        .take(MAX_HEADLINES)

/** Keys of the feeds: "euribor3", "rent", "official", "euribor_news" and the publishers. */
data class MarketSnapshot(
    val euribor: Map<Int, List<Pair<String, BigDecimal>>> = emptyMap(),
    val headlines: Map<String, List<Headline>> = emptyMap(),
    /** When each feed was last read, epoch milliseconds. */
    val fetched: Map<String, Long> = emptyMap(),
    val failed: Set<String> = emptySet(),
    val isDemo: Boolean = false,
)

val RENT_KEYS = listOf("official", "rent") + PUBLISHERS.keys
val EURIBOR_NEWS_KEYS = listOf("euribor_news") + PUBLISHERS.keys
val EURIBOR_KEYS = EURIBOR_URLS.keys.map { "euribor$it" }

/** The newest of a topic. */
fun chosen(snapshot: MarketSnapshot, topic: Topic): List<Headline> {
    val keys = if (topic == Topic.RENT) RENT_KEYS else EURIBOR_NEWS_KEYS
    val words = if (topic == Topic.RENT) RENT_TOPIC else EURIBOR_TOPIC
    return newest(keys.flatMap { key ->
        snapshot.headlines[key].orEmpty()
            .filter { key !in PUBLISHERS || words.containsMatchIn(it.title) }
    }).take(SHOWN)
}
