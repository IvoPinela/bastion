package dev.bastion.app.usecase

import javax.inject.Inject
import dev.bastion.app.data.Repository
import dev.bastion.app.domain.House

class GetHousesUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(): List<House> = repository.houses()
}
