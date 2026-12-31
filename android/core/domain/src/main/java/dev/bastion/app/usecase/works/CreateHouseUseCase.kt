package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository
import java.math.BigDecimal

class CreateHouseUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(name: String, budget: BigDecimal) =
        repository.createHouse(name.trim(), budget)
}
