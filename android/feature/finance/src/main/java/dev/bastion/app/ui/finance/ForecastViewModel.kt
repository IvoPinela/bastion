package dev.bastion.app.ui.finance

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import androidx.lifecycle.viewModelScope
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.finance.Factors
import dev.bastion.app.domain.finance.Rental
import dev.bastion.app.domain.finance.ReportData
import dev.bastion.app.usecase.finance.AddCondoWorkUseCase
import dev.bastion.app.usecase.finance.BuildReportUseCase
import dev.bastion.app.usecase.finance.DeleteCondoWorkUseCase
import dev.bastion.app.usecase.finance.ForecastData
import dev.bastion.app.usecase.finance.LoadForecastUseCase
import dev.bastion.app.usecase.finance.SaveFactorsUseCase
import dev.bastion.app.usecase.finance.SaveRentalUseCase
import dev.bastion.feature.finance.R
import java.io.IOException
import java.io.OutputStream
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel(assistedFactory = ForecastViewModel.Factory::class)
internal class ForecastViewModel @AssistedInject constructor(
    private val loadForecast: LoadForecastUseCase,
    private val saveFactors: SaveFactorsUseCase,
    private val addWork: AddCondoWorkUseCase,
    private val deleteWork: DeleteCondoWorkUseCase,
    private val saveRental: SaveRentalUseCase,
    private val buildReport: BuildReportUseCase,
    @Assisted private val houseId: String,
) : LoadViewModel<ForecastData>({ loadForecast(houseId) }) {
    @AssistedFactory
    interface Factory {
        fun create(houseId: String): ForecastViewModel
    }


    private val mutableExported = MutableStateFlow<Message?>(null)
    val exported: StateFlow<Message?> = mutableExported.asStateFlow()

    fun factors(factors: Factors) = act { saveFactors(houseId, factors) }
    fun add(work: CondoWork) = act { addWork(houseId, work) }
    fun delete(work: CondoWork) = act(R.string.finance_deleted) {
        work.id?.let { deleteWork(houseId, it) }
    }
    fun rental(rental: Rental, price: BigDecimal) = act { saveRental(houseId, rental, price) }

    /** Writes the report of the loaded figures to the file the owner chose. */
    fun export(houseName: String, open: () -> OutputStream?,
               write: (ReportData, OutputStream) -> Unit) {
        val loaded = (state.value as? Load.Ready)?.data
        viewModelScope.launch {
            mutableExported.value = try {
                // The screen may have been recreated while the file was being chosen.
                val data = loaded ?: loadForecast(houseId)
                withContext(Dispatchers.IO) {
                    val out = open() ?: throw IOException("No file.")
                    out.use { write(buildReport(houseName, data), it) }
                }
                Message.Res(R.string.finance_file_created)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                messageOf(e)
            }
        }
    }

}
