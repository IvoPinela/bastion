package dev.bastion.app.ui.finance

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bastion.app.domain.finance.EURIBOR_KEYS
import dev.bastion.app.domain.finance.EURIBOR_NEWS_KEYS
import dev.bastion.app.domain.finance.MarketSnapshot
import dev.bastion.app.domain.finance.RENT_KEYS
import dev.bastion.app.domain.finance.Topic
import dev.bastion.app.domain.finance.chosen
import dev.bastion.app.ui.dateText
import dev.bastion.feature.finance.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val STAMP = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

/** Seconds between looks for old data while the screen is open. */
private const val TICK = 60_000L

@Composable
internal fun NewsScreen() {
    val model = hiltViewModel<NewsViewModel>(key = "finance-news")
    val market by model.market.collectAsStateWithLifecycle()
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    LaunchedEffect(model) {
        while (true) {
            model.refresh()
            delay(TICK)
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (market.isDemo) {
                Text(stringResource(R.string.finance_demo_news),
                    color = MaterialTheme.colorScheme.error)
            }
            Action(R.string.finance_update_now) { model.refresh(force = true) }
            Euribor(market)
            Headlines(market, R.string.finance_rent_news, Topic.RENT, RENT_KEYS)
            Note(stringResource(R.string.finance_news_warning))
            Headlines(market, R.string.finance_euribor_news, Topic.EURIBOR, EURIBOR_NEWS_KEYS)
        }
    }
}

/** [strict]: one failed source is worth saying; otherwise only all of them. */
@Composable
private fun Status(market: MarketSnapshot, keys: List<String>, strict: Boolean) {
    if (market.isDemo) return
    val failed = if (strict) keys.any { it in market.failed } else keys.all { it in market.failed }
    val times = keys.mapNotNull { market.fetched[it] }
    val shown = (if (strict) times.minOrNull() else times.maxOrNull())?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(STAMP)
    }
    Note(
        when {
            failed && shown != null -> stringResource(R.string.finance_update_failed, shown)
            failed -> stringResource(R.string.finance_update_failed_nothing)
            shown != null -> stringResource(R.string.finance_updated_on, shown)
            else -> stringResource(R.string.finance_fetching)
        },
    )
}

@Composable
private fun Euribor(market: MarketSnapshot) {
    fun rate(value: java.math.BigDecimal, decimals: Int) =
        String.format(Locale.getDefault(), "%.${decimals}f%%", value)
    Section(stringResource(R.string.finance_euribor_now)) {
        listOf(3, 6, 12).forEach { months ->
            val history = market.euribor[months].orEmpty()
            history.lastOrNull()?.let { last ->
                val change = history.getOrNull(history.size - 2)?.let {
                    String.format(Locale.getDefault(), "%+.3f", last.second - it.second)
                }.orEmpty()
                Line(stringResource(R.string.finance_euribor_months, months),
                    "${rate(last.second, 3)}  $change".trim())
            }
        }
        val recent = listOf(3, 6, 12).map { market.euribor[it].orEmpty().toMap() }
        val months = recent.flatMap { it.keys }.distinct().sorted().takeLast(6)
        if (months.isNotEmpty()) {
            Note(stringResource(R.string.finance_last_months))
            months.reversed().forEach { month ->
                Line(month, recent.joinToString(" · ") { values ->
                    values[month]?.let { rate(it, 2) } ?: "-"
                })
            }
        }
        Note(stringResource(R.string.finance_euribor_source))
        Status(market, EURIBOR_KEYS, strict = true)
    }
}

@Composable
private fun Headlines(market: MarketSnapshot, title: Int, topic: Topic, keys: List<String>) {
    Section(stringResource(title)) {
        val found = chosen(market, topic)
        found.forEach {
            LinkButton(it.title, it.link)
            Note(it.source + (it.day?.let { day -> " · " + dateText(day) } ?: ""))
        }
        if (found.isEmpty() && keys.any { it in market.fetched }) {
            Note(stringResource(R.string.finance_no_headlines))
        }
        Status(market, keys, strict = false)
    }
}
