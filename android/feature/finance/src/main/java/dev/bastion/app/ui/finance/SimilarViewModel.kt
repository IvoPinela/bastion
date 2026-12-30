package dev.bastion.app.ui.finance

import androidx.lifecycle.viewModelScope
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.SimilarAnswer
import dev.bastion.app.usecase.finance.DeleteComparableUseCase
import dev.bastion.app.usecase.finance.HomeFigures
import dev.bastion.app.usecase.finance.KeepListingUseCase
import dev.bastion.app.usecase.finance.LoadHomeFiguresUseCase
import dev.bastion.app.usecase.finance.ReadListingUseCase
import dev.bastion.app.usecase.finance.SearchSimilarUseCase
import dev.bastion.app.usecase.finance.UseMedianPriceUseCase
import dev.bastion.feature.finance.R
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class SimilarViewModel(data: FinanceData, private val houseId: String) :
    LoadViewModel<HomeFigures>({ LoadHomeFiguresUseCase(data.houses)(houseId) }) {
    private val search = SearchSimilarUseCase(data.houses)
    private val keep = KeepListingUseCase(data.houses)
    private val remove = DeleteComparableUseCase(data.houses)
    private val useMedian = UseMedianPriceUseCase(data.houses)
    val readListing = ReadListingUseCase()

    private val mutableResults = MutableStateFlow<Map<String, Load<SimilarAnswer>>>(emptyMap())
    /** By operation, "sale" or "rent". Kept so that changing tabs spends no searches. */
    val results: StateFlow<Map<String, Load<SimilarAnswer>>> = mutableResults.asStateFlow()

    fun search(operation: String, force: Boolean = false) {
        val now = mutableResults.value[operation]
        if (now is Load.Loading || (now != null && !force)) return
        mutableResults.update { it + (operation to Load.Loading) }
        viewModelScope.launch {
            val found = try {
                Load.Ready(search.invoke(houseId, operation, force))
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed(messageOf(e))
            }
            mutableResults.update { it + (operation to found) }
        }
    }

    fun keep(comparable: Comparable) = act { keep.invoke(houseId, comparable) }
    fun delete(comparable: Comparable) = act(R.string.finance_deleted) {
        comparable.id?.let { remove(houseId, it) }
    }
    fun useMedian(value: BigDecimal, source: String) = act { useMedian.invoke(houseId, value, source) }
}
