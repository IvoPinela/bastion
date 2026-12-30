package dev.bastion.app.usecase.design

import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.design.DesignException
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.Problem
import dev.bastion.app.domain.design.checkStyle
import dev.bastion.app.domain.design.checkedItem
import dev.bastion.app.domain.design.checkedRoom

class SaveRoomUseCase(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, room: PlanRoom): PlanRoom =
        repository.saveRoom(houseId, checkedRoom(room))
}

/** What was removed with a room, to put it back. */
data class DeletedRoom(val room: PlanRoom, val items: List<PlanItem>, val pieces: List<Piece>)

/** What is recorded in the room goes with it; its photos must be deleted first. */
class DeleteRoomUseCase(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, room: PlanRoom): DeletedRoom {
        val id = requireNotNull(room.id)
        if (repository.photos(houseId).any { it.roomId == id }) {
            throw DesignException(Problem.PHOTOS_FIRST)
        }
        val items = repository.plan(houseId).inRoom(id)
        val pieces = repository.furniture(houseId).filter { it.roomId == id }
        repository.deleteRoom(houseId, id)
        return DeletedRoom(room, items, pieces)
    }
}

class RestoreRoomUseCase(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, deleted: DeletedRoom) {
        val room = deleted.room
        val id = requireNotNull(repository.saveRoom(houseId, room.copy(id = null)).id)
        deleted.items.forEach { repository.saveItem(houseId, it.copy(id = null, roomId = id)) }
        if (room.wallColor.isNotEmpty() || room.floorColor.isNotEmpty() || room.widthCm != 0) {
            repository.saveRoomStyle(houseId, id, room.wallColor, room.floorColor, room.widthCm)
        }
        deleted.pieces.forEach {
            repository.saveFurniture(houseId, it.copy(id = null, roomId = id))
        }
    }
}

class SaveRoomStyleUseCase(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, room: PlanRoom): PlanRoom {
        checkStyle(room.wallColor, room.floorColor, room.widthCm)
        return repository.saveRoomStyle(
            houseId, requireNotNull(room.id), room.wallColor, room.floorColor, room.widthCm)
    }
}

class SaveItemUseCase(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, item: PlanItem): PlanItem =
        repository.saveItem(houseId, checkedItem(item))
}

class DeleteItemUseCase(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, itemId: String) =
        repository.deleteItem(houseId, itemId)
}
