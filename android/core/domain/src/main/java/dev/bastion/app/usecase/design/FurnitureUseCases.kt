package dev.bastion.app.usecase.design

import javax.inject.Inject
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.RoomSize
import dev.bastion.app.domain.design.checkedPiece
import dev.bastion.app.domain.design.placed

/** Adds or changes a piece, with its centre where it is really drawn in the room. */
class SaveFurnitureUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, piece: Piece, size: RoomSize): Piece =
        repository.saveFurniture(houseId, checkedPiece(placed(piece, size)))
}

class DeleteFurnitureUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, pieceId: String) =
        repository.deleteFurniture(houseId, pieceId)
}

class RestoreFurnitureUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, piece: Piece): Piece =
        repository.saveFurniture(houseId, piece.copy(id = null))
}
