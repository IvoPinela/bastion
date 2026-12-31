package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository

class LookupPostalCodeUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(code: String) = repository.lookupPostalCode(code)
}
