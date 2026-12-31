package dev.bastion.app.usecase.design

import javax.inject.Inject
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.design.MAX_ROOM_NAME
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.SeenRoom
import dev.bastion.app.domain.design.checkedPiece
import dev.bastion.app.domain.design.checkedRoom
import dev.bastion.app.domain.design.clampRect
import dev.bastion.app.domain.design.newRooms
import dev.bastion.app.domain.design.pieceFromPhoto
import dev.bastion.app.domain.design.withoutRepeats

/** Asks the local model for rooms; returns only new ones and saves nothing. */
class SuggestRoomsUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, documentId: String): List<SeenRoom> {
        val seen = repository.seeRooms(houseId, documentId)
        return newRooms(seen, repository.plan(houseId).rooms)
    }
}

/** Saves the rooms the person kept ticked. */
class ConfirmRoomsUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, rooms: List<SeenRoom>) {
        rooms.forEach {
            val rect = clampRect(it.x, it.y, it.w, it.h)
            val room = PlanRoom(
                null, it.name.take(MAX_ROOM_NAME), rect.x, rect.y, rect.w, rect.h)
            repository.saveRoom(houseId, checkedRoom(room))
        }
    }
}

/** Asks the local model for furniture; returns only new pieces and saves nothing. */
class SuggestFurnitureUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, roomId: String): List<Piece> {
        val found = repository.seeFurniture(houseId, roomId).map { pieceFromPhoto(roomId, it) }
        val there = repository.furniture(houseId).filter { it.roomId == roomId }
        return withoutRepeats(found, there)
    }
}

class ConfirmFurnitureUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, pieces: List<Piece>) {
        pieces.forEach { repository.saveFurniture(houseId, checkedPiece(it)) }
    }
}
