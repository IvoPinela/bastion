package dev.bastion.app.ui.finance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.app.domain.finance.MarketSnapshot
import dev.bastion.app.usecase.finance.ObserveMarketUseCase
import dev.bastion.app.usecase.finance.RefreshMarketUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class NewsViewModel(data: FinanceData) : ViewModel() {
    val market: StateFlow<MarketSnapshot> = ObserveMarketUseCase(data.market)()
    private val update = RefreshMarketUseCase(data.market)

    private val mutableRefreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = mutableRefreshing.asStateFlow()

    fun refresh(force: Boolean = false) {
        if (mutableRefreshing.value) return
        mutableRefreshing.value = true
        viewModelScope.launch {
            try {
                update(force)
            } finally {
                mutableRefreshing.value = false
            }
        }
    }
}
