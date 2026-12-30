package dev.bastion.app.usecase

import dev.bastion.app.data.Repository
import dev.bastion.app.domain.House

class GetHousesUseCase(private val repository: Repository) {
    suspend operator fun invoke(): List<House> = repository.houses()
}
