package dev.bastion.app.data.finance

import dev.bastion.app.data.demoText
import dev.bastion.app.domain.finance.EURIBOR_NEWS_URL
import dev.bastion.app.domain.finance.EURIBOR_URLS
import dev.bastion.app.domain.finance.Headline
import dev.bastion.app.domain.finance.MarketSnapshot
import dev.bastion.app.domain.finance.OFFICIAL_URL
import dev.bastion.app.domain.finance.PUBLISHERS
import dev.bastion.app.domain.finance.RENT_URL
import dev.bastion.app.domain.finance.newest
import dev.bastion.app.domain.finance.newsOf
import dev.bastion.app.domain.finance.officialNews
import dev.bastion.app.domain.finance.parseEuribor
import dev.bastion.app.domain.finance.publisherNews
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** Euribor and headlines. Nothing about the owner or the house is sent. */
interface MarketRepository {
    val state: StateFlow<MarketSnapshot>

    /** Reads what is old, or everything when [force]. Never throws for a failed source. */
    suspend fun refresh(force: Boolean)
}

private const val LIMIT = 3 * 1024 * 1024
private const val MAX_AGE = 15 * 60 * 1000L
private const val RETRY = 5 * 60 * 1000L

/** The last good answer of each source is kept, also in [store] when one is given. */
class HttpMarketRepository(private val store: File? = null) : MarketRepository {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()
    private val refreshing = Mutex()
    private val tried = mutableMapOf<String, Long>()
    private val data = MutableStateFlow(MarketSnapshot())
    private var loaded = false
    override val state: StateFlow<MarketSnapshot> = data.asStateFlow()

    private val feeds: Map<String, String> = buildMap {
        put("rent", RENT_URL)
        put("official", OFFICIAL_URL)
        put("euribor_news", EURIBOR_NEWS_URL)
        PUBLISHERS.forEach { (key, value) -> put(key, value.second) }
        EURIBOR_URLS.forEach { (months, url) -> put("euribor$months", url) }
    }

    override suspend fun refresh(force: Boolean) = withContext(Dispatchers.IO) {
        refreshing.withLock {
            if (!loaded) {
                load()
                loaded = true
            }
            for ((key, url) in feeds) {
                val now = System.currentTimeMillis()
                if (!force && !stale(key, now)) continue
                tried[key] = now
                try {
                    keep(key, fetch(url))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) { // any trouble outside: keep what we had
                    data.update { it.copy(failed = it.failed + key) }
                }
            }
            save()
        }
    }

    private fun stale(key: String, now: Long): Boolean {
        val last = tried[key]
        // Do not hammer a source that just failed.
        if (key in data.value.failed && last != null && now - last < RETRY) return false
        val at = data.value.fetched[key] ?: return true
        return now - at !in 0 until MAX_AGE
    }

    private fun fetch(url: String): ByteArray {
        require(url.startsWith("https://"))
        val request = Request.Builder().url(url).header("User-Agent", "Bastion").build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val input = response.body?.byteStream() ?: throw IOException("No answer.")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > LIMIT) throw IOException("Answer too large.")
            }
            out.toByteArray()
        }
    }

    private fun keep(key: String, bytes: ByteArray) {
        val now = System.currentTimeMillis()
        if (key.startsWith("euribor") && key != "euribor_news") {
            val months = key.removePrefix("euribor").toInt()
            val values = parseEuribor(bytes.toString(Charsets.UTF_8))
            data.update {
                it.copy(euribor = it.euribor + (months to values),
                    fetched = it.fetched + (key to now), failed = it.failed - key)
            }
            return
        }
        val items = readFeed(bytes)
        val found = when (key) {
            "rent", "euribor_news" -> newsOf(items)
            "official" -> officialNews(items)
            else -> publisherNews(items, PUBLISHERS.getValue(key).first)
        }
        data.update {
            // The gazette and newspaper feeds only hold the latest items: keep earlier finds.
            val all = if (key == "official" || key in PUBLISHERS) {
                newest(found + it.headlines[key].orEmpty())
            } else found
            it.copy(headlines = it.headlines + (key to all),
                fetched = it.fetched + (key to now), failed = it.failed - key)
        }
    }

    private fun load() {
        val file = store ?: return
        try {
            val json = JSONObject(file.readText())
            val euribor = mutableMapOf<Int, List<Pair<String, BigDecimal>>>()
            val headlines = mutableMapOf<String, List<Headline>>()
            val fetched = mutableMapOf<String, Long>()
            for (key in feeds.keys) {
                val row = json.optJSONObject(key) ?: continue
                val rows = row.getJSONArray("rows")
                if (key.startsWith("euribor") && key != "euribor_news") {
                    euribor[key.removePrefix("euribor").toInt()] = List(rows.length()) {
                        val pair = rows.getJSONArray(it)
                        pair.getString(0) to BigDecimal(pair.getString(1))
                    }
                } else {
                    headlines[key] = rows.rows {
                        val day = it.optString("day")
                        Headline(it.getString("title"), it.getString("source"),
                            if (day.isEmpty()) null else LocalDate.parse(day),
                            it.getString("link"))
                    }.filter { it.link.startsWith("https://") || it.link.startsWith("http://") }
                }
                fetched[key] = row.getLong("at")
            }
            data.value = MarketSnapshot(euribor, headlines, fetched)
        } catch (e: Exception) { // no file yet, or an unreadable one: start empty
            data.value = MarketSnapshot()
        }
    }

    private fun save() {
        val file = store ?: return
        val now = data.value
        try {
            val json = JSONObject()
            for ((key, at) in now.fetched) {
                val rows = JSONArray()
                if (key.startsWith("euribor") && key != "euribor_news") {
                    now.euribor[key.removePrefix("euribor").toInt()].orEmpty().forEach {
                        rows.put(JSONArray().put(it.first).put(it.second.toPlainString()))
                    }
                } else {
                    now.headlines[key].orEmpty().forEach {
                        rows.put(JSONObject().put("title", it.title).put("source", it.source)
                            .put("day", it.day?.toString().orEmpty()).put("link", it.link))
                    }
                }
                json.put(key, JSONObject().put("at", at).put("rows", rows))
            }
            file.writeText(json.toString())
        } catch (e: IOException) {
            // Still kept in memory.
        }
    }
}

/** Invented rates and headlines, with no network. */
class DemoMarketRepository(today: LocalDate = LocalDate.now()) : MarketRepository {
    private val snapshot: MarketSnapshot = run {
        val month = YearMonth.from(today)
        fun series(vararg rates: String) = rates.mapIndexed { i, rate ->
            month.minusMonths((rates.size - i).toLong()).toString() to BigDecimal(rate)
        }
        MarketSnapshot(
            euribor = mapOf(
                3 to series("2.020", "2.035", "2.041", "2.060", "2.055", "2.072"),
                6 to series("2.095", "2.110", "2.130", "2.125", "2.140", "2.151"),
                12 to series("2.170", "2.190", "2.215", "2.230", "2.225", "2.245"),
            ),
            headlines = mapOf(
                "rent" to listOf(
                    Headline(demoText("Invented headline: new rules for rented homes"), "Demo", today,
                        "https://example.com/rent"),
                ),
                "euribor_news" to listOf(
                    Headline(demoText("Invented headline: Euribor barely moves this week"), "Demo",
                        today.minusDays(2), "https://example.com/euribor"),
                ),
            ),
            isDemo = true,
        )
    }
    override val state: StateFlow<MarketSnapshot> = MutableStateFlow(snapshot)
    override suspend fun refresh(force: Boolean) = Unit
}
