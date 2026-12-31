package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.RoomInUseException

/** Refused while expenses use the room. */
class DeleteRoomUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(houseId: String, roomId: String) {
        val used = repository.expenses(houseId).count { e -> e.lines.any { it.roomId == roomId } }
        if (used > 0) throw RoomInUseException(used)
        repository.deleteRoom(houseId, roomId)
    }
}
