package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.DuplicateRoomException
import java.math.BigDecimal

class AddRoomUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(houseId: String, name: String, budget: BigDecimal) {
        val clean = name.trim()
        if (repository.rooms(houseId).any { it.name.equals(clean, ignoreCase = true) }) {
            throw DuplicateRoomException()
        }
        repository.createRoom(houseId, clean, budget)
    }
}
