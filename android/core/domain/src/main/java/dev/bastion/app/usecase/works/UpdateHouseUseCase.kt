package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.WorksRepository
import java.math.BigDecimal

class UpdateHouseUseCase(private val repository: WorksRepository) {
    suspend operator fun invoke(houseId: String, name: String, budget: BigDecimal) =
        repository.updateHouse(houseId, name.trim(), budget)
}
