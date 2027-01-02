package dev.bastion.app.usecase.finance

import javax.inject.Inject
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.NIL
import dev.bastion.app.domain.finance.Pasted
import dev.bastion.app.domain.finance.PropertyData
import dev.bastion.app.domain.finance.cents
import dev.bastion.app.domain.finance.readListing
import dev.bastion.app.domain.finance.valuate
import java.math.BigDecimal
import java.math.RoundingMode

/** The house the listings are compared with. */
data class HomeFigures(
    val property: PropertyData,
    val rent: BigDecimal?,
    val estimatePerM2: BigDecimal?,
    val paidPerM2: BigDecimal?,
)

class LoadHomeFiguresUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String): HomeFigures {
        val property = houses.property(houseId)
        val rent = houses.rental(houseId)?.rent?.takeIf { it.signum() != 0 }
        val works = houses.expenses(houseId).fold(NIL) { sum, e -> sum + e.total }
        val area = property.finance.areaM2
        fun perM2(figure: BigDecimal?) =
            if (figure == null || figure.signum() == 0 || area.signum() == 0) null
            else figure.divide(area, 2, RoundingMode.HALF_EVEN)
        return HomeFigures(property, rent, perM2(valuate(property, works).value),
            perM2(property.finance.purchasePrice))
    }
}

class SearchSimilarUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, operation: String, force: Boolean) =
        houses.similar(houseId, operation, force)
}

class PriceReferenceUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String) = houses.priceReference(houseId)
}

class KeepListingUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, comparable: Comparable) {
        if (comparable.description.isBlank() || comparable.price.signum() <= 0 ||
            comparable.areaM2.signum() <= 0
        ) throw InvalidFiguresException()
        houses.addComparable(houseId, comparable.copy(
            description = comparable.description.trim().take(120),
            price = cents(comparable.price), areaM2 = cents(comparable.areaM2),
        ))
    }
}

class DeleteComparableUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, comparableId: String) =
        houses.deleteComparable(houseId, comparableId)
}

class UseMedianPriceUseCase @Inject constructor(private val houses: HouseFinanceRepository) {
    suspend operator fun invoke(houseId: String, medianPerM2: BigDecimal, source: String) {
        houses.saveFactors(houseId, houses.factors(houseId)
            .copy(medianPriceM2 = medianPerM2, medianSource = source.take(200)))
    }
}

class ReadListingUseCase @Inject constructor() {
    operator fun invoke(text: String): Pasted = readListing(text)
}
