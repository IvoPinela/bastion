package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.DuplicateRoomException
import dev.bastion.app.domain.works.Room

class EditRoomUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(houseId: String, room: Room) {
        val clean = room.copy(name = room.name.trim())
        val taken = repository.rooms(houseId).any {
            it.id != clean.id && it.name.equals(clean.name, ignoreCase = true)
        }
        if (taken) throw DuplicateRoomException()
        repository.updateRoom(houseId, clean)
    }
}
