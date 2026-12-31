package dev.bastion.app.usecase.finance

import javax.inject.Inject
import dev.bastion.app.data.finance.MarketRepository
import dev.bastion.app.domain.finance.MarketSnapshot
import kotlinx.coroutines.flow.StateFlow

class ObserveMarketUseCase @Inject constructor(private val market: MarketRepository) {
    operator fun invoke(): StateFlow<MarketSnapshot> = market.state
}

class RefreshMarketUseCase @Inject constructor(private val market: MarketRepository) {
    suspend operator fun invoke(force: Boolean = false) = market.refresh(force)
}
