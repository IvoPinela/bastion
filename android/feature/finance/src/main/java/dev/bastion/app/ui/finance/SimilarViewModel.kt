package dev.bastion.app.ui.finance

import dev.bastion.app.data.RepositoryException
import dev.bastion.app.usecase.property.LookupPostalCodeUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.lifecycle.viewModelScope
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.PriceReference
import dev.bastion.app.domain.finance.SimilarAnswer
import dev.bastion.app.usecase.finance.PriceReferenceUseCase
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

@HiltViewModel(assistedFactory = SimilarViewModel.Factory::class)
internal class SimilarViewModel @AssistedInject constructor(
    loadFigures: LoadHomeFiguresUseCase,
    private val search: SearchSimilarUseCase,
    private val keep: KeepListingUseCase,
    private val remove: DeleteComparableUseCase,
    private val useMedian: UseMedianPriceUseCase,
    val readListing: ReadListingUseCase,
    private val priceReference: PriceReferenceUseCase,
    private val lookupPostalCode: LookupPostalCodeUseCase,
    @Assisted private val houseId: String,
) : LoadViewModel<HomeFigures>({ loadFigures(houseId) }) {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): SimilarViewModel
    }


    /** Where a postal code is, for the map; null when it cannot be known now. */
    suspend fun locate(code: String): Pair<Double, Double>? = try {
        val found = lookupPostalCode(code)
        val latitude = found.latitude
        val longitude = found.longitude
        if (latitude == null || longitude == null) null else latitude to longitude
    } catch (e: RepositoryException) {
        null
    }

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

    private val mutableReference = MutableStateFlow<PriceReference?>(null)
    /** Null while it is being fetched. */
    val reference: StateFlow<PriceReference?> = mutableReference.asStateFlow()
    private var asked = false

    fun loadReference(force: Boolean = false) {
        if (asked && !force) return
        asked = true
        mutableReference.value = null
        viewModelScope.launch {
            mutableReference.value = try {
                priceReference.invoke(houseId)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                PriceReference("unavailable")
            }
        }
    }

    fun keep(comparable: Comparable) = act { keep.invoke(houseId, comparable) }
    fun delete(comparable: Comparable) = act(R.string.finance_deleted) {
        comparable.id?.let { remove(houseId, it) }
    }
    fun useMedian(value: BigDecimal, source: String) = act { useMedian.invoke(houseId, value, source) }
}
