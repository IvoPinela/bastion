package dev.bastion.app.usecase.property

import javax.inject.Inject
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.domain.property.Profile

class SaveProfileUseCase @Inject constructor(private val repository: PropertyRepository) {
    suspend operator fun invoke(houseId: String, profile: Profile) = repository.saveProfile(houseId, profile)
}
