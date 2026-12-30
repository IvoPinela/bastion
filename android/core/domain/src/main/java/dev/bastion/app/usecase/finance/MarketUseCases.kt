package dev.bastion.app.usecase.finance

import dev.bastion.app.data.finance.MarketRepository
import dev.bastion.app.domain.finance.MarketSnapshot
import kotlinx.coroutines.flow.StateFlow

class ObserveMarketUseCase(private val market: MarketRepository) {
    operator fun invoke(): StateFlow<MarketSnapshot> = market.state
}

class RefreshMarketUseCase(private val market: MarketRepository) {
    suspend operator fun invoke(force: Boolean = false) = market.refresh(force)
}
