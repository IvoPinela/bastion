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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.bastion.app.domain.House
import dev.bastion.feature.finance.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceScreen(house: House, onBack: () -> Unit,
    /** Opens at the spending, where a read statement waits. */
    openSpending: Boolean = false,
    onOpened: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(R.string.finance_tab_money, R.string.finance_tab_forecast,
        R.string.finance_tab_similar, R.string.finance_tab_news)
    val pages = rememberSaveableStateHolder()
    LaunchedEffect(openSpending) { if (openSpending) tab = 0 }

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
                    0 -> MoneyScreen(house, openSpending, onOpened)
                    1 -> ForecastScreen(house)
                    2 -> SimilarScreen(house)
                    else -> NewsScreen()
                }
            }
        }
    }
}
