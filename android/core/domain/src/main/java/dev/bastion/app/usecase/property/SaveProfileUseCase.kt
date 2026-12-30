package dev.bastion.app.usecase.property

import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Profile

class SaveProfileUseCase(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, profile: Profile) = repository.saveProfile(houseId, profile)
}
