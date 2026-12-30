package dev.bastion.app.ui.finance

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.finance.ApiBudgetRepository
import dev.bastion.app.data.finance.ApiHouseFinanceRepository
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.finance.DemoMarketRepository
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.data.finance.HttpMarketRepository
import dev.bastion.app.data.finance.MarketRepository
import dev.bastion.app.domain.House
import dev.bastion.feature.finance.R
import java.io.File

/** The repositories of this feature, one of each per session. */
internal class FinanceData(
    val budgets: BudgetRepository,
    val houses: HouseFinanceRepository,
    val market: MarketRepository,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceScreen(session: AppSession, house: House, onBack: () -> Unit) {
    val cache = LocalContext.current.applicationContext.cacheDir
    val data = session.keep("finance-data") {
        val client = session.client
        if (client == null) {
            FinanceData(DemoBudgetRepository(), DemoHouseFinanceRepository(), DemoMarketRepository())
        } else {
            FinanceData(ApiBudgetRepository(client), ApiHouseFinanceRepository(client),
                HttpMarketRepository(File(cache, "finance_news.json")))
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(R.string.finance_tab_money, R.string.finance_tab_forecast,
        R.string.finance_tab_similar, R.string.finance_tab_news)
    val pages = rememberSaveableStateHolder()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.finance_title, house.name)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.finance_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryScrollableTabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { i, label ->
                    Tab(selected = i == tab, onClick = { tab = i },
                        text = { Text(stringResource(label)) })
                }
            }
            pages.SaveableStateProvider(tab) {
                when (tab) {
                    0 -> MoneyScreen(data, house)
                    1 -> ForecastScreen(data, house)
                    2 -> SimilarScreen(data, house)
                    else -> NewsScreen(data)
                }
            }
        }
    }
}
