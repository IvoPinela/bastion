package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository

class LookupPostalCodeUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(code: String) = repository.lookupPostalCode(code)
}
