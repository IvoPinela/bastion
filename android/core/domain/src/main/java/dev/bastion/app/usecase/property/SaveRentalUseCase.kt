package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Finance
import dev.bastion.app.domain.property.Rental
import dev.bastion.app.domain.property.isValidRental
import java.math.BigDecimal

/** The price paid is part of the form, but is kept with the purchase figures. */
class SaveRentalUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(
        houseId: String, rental: Rental, price: BigDecimal, finance: Finance,
    ) {
        require(isValidRental(rental)) { "Invalid renting figures." }
        repository.saveRental(houseId, rental)
        if (price.compareTo(finance.purchasePrice) != 0) {
            repository.saveFinance(houseId, finance.copy(purchasePrice = price))
        }
    }
}
