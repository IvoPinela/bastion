package dev.bastion.app.data.design

import dev.bastion.app.domain.design.HouseRoom
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.Plan
import dev.bastion.app.domain.design.PlanDevice
import dev.bastion.app.domain.design.PlanDocument
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.RoomPhoto
import dev.bastion.app.domain.design.SeenPiece
import dev.bastion.app.domain.design.SeenRoom
import dev.bastion.app.domain.design.Wall

/** The floor plan of a house. Every call may throw RepositoryException. */
interface DesignRepository {
    suspend fun plan(houseId: String): Plan
    /** Adds the room when it has no id, otherwise changes its name and place. */
    suspend fun saveRoom(houseId: String, room: PlanRoom): PlanRoom
    suspend fun deleteRoom(houseId: String, roomId: String)
    suspend fun saveRoomStyle(houseId: String, roomId: String, wallColor: String,
                              floorColor: String, widthCm: Int): PlanRoom

    suspend fun saveItem(houseId: String, item: PlanItem): PlanItem
    suspend fun deleteItem(houseId: String, itemId: String)

    suspend fun furniture(houseId: String): List<Piece>
    suspend fun saveFurniture(houseId: String, piece: Piece): Piece
    suspend fun deleteFurniture(houseId: String, pieceId: String)

    suspend fun houseRooms(houseId: String): List<HouseRoom>
    suspend fun devices(houseId: String): List<PlanDevice>

    /** The floor plan files, oldest first. */
    suspend fun planDocuments(houseId: String): List<PlanDocument>
    suspend fun documentData(houseId: String, documentId: String): ByteArray?
    suspend fun uploadPlan(houseId: String, name: String, data: ByteArray)

    suspend fun photos(houseId: String): List<RoomPhoto>
    suspend fun addPhoto(houseId: String, roomId: String, wall: Wall, name: String,
                         data: ByteArray)
    suspend fun photoData(houseId: String, photoId: String): ByteArray?
    suspend fun deletePhoto(houseId: String, photoId: String)

    /** Suggestions of the model on the owner's computer. Nothing is saved. */
    suspend fun seeRooms(houseId: String, documentId: String): List<SeenRoom>
    suspend fun seeFurniture(houseId: String, roomId: String): List<SeenPiece>
}
