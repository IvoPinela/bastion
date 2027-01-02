package dev.bastion.app.data.design

import dev.bastion.app.data.demoText
import dev.bastion.app.domain.design.FurnitureKind
import dev.bastion.app.domain.design.HouseRoom
import dev.bastion.app.domain.design.ItemKind
import dev.bastion.app.domain.design.ItemStatus
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.Plan
import dev.bastion.app.domain.design.PlanDevice
import dev.bastion.app.domain.design.PlanDocument
import dev.bastion.app.domain.design.PlanItem
import dev.bastion.app.domain.design.PlanRect
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.RoomPhoto
import dev.bastion.app.domain.design.SeenPiece
import dev.bastion.app.domain.design.SeenRoom
import dev.bastion.app.domain.design.Wall
import dev.bastion.app.domain.design.demoPlanPng
import dev.bastion.app.domain.design.newPiece
import java.util.UUID

/** An invented plan kept in memory, with invented suggestions instead of a model. */
class DemoDesignRepository : DesignRepository {
    private val rooms = mutableListOf(
        PlanRoom("living", demoText("Living room"), 0.04, 0.05, 0.52, 0.5, "#FAF3E0", "#C8A27A", 460),
        PlanRoom("kitchen", demoText("Kitchen"), 0.56, 0.05, 0.40, 0.38, "#FAFAFA", "#D7CCC8", 340),
        PlanRoom("bathroom", demoText("Bathroom"), 0.56, 0.43, 0.40, 0.24, "#CDE7F0", "#B0BEC5", 300),
        PlanRoom("bedroom", demoText("Bedroom"), 0.04, 0.55, 0.52, 0.40, "#E3E3E8", "#C8A27A", 420),
        PlanRoom("hall", demoText("Hall"), 0.56, 0.67, 0.40, 0.28, "#FAF3E0", "#A1887F", 270),
    )
    private val items = mutableListOf<PlanItem>()
    private val pieces = mutableListOf<Piece>()
    private val documents = mutableListOf(PlanDocument("demo-plan", "0-floor_plan.png", "image/png"))
    private val documentData = mutableMapOf(
        "demo-plan" to demoPlanPng(rooms.map { PlanRect(it.x, it.y, it.w, it.h) }))
    private val photos = mutableListOf<RoomPhoto>()
    private val photoData = mutableMapOf<String, ByteArray>()

    init {
        seedItems()
        seedFurniture()
    }

    private fun newId() = UUID.randomUUID().toString()

    override suspend fun plan(houseId: String) =
        Plan(rooms.sortedBy { it.name }, items.sortedBy { it.kind.wire })

    override suspend fun saveRoom(houseId: String, room: PlanRoom): PlanRoom {
        if (room.id == null) return room.copy(id = newId()).also { rooms += it }
        val at = rooms.indexOfFirst { it.id == room.id }
        check(at >= 0)
        val old = rooms[at]
        // Colours and size are changed only by saveRoomStyle.
        return room.copy(
            wallColor = old.wallColor, floorColor = old.floorColor, widthCm = old.widthCm,
        ).also { rooms[at] = it }
    }

    override suspend fun deleteRoom(houseId: String, roomId: String) {
        rooms.removeAll { it.id == roomId }
        items.removeAll { it.roomId == roomId }
        pieces.removeAll { it.roomId == roomId }
    }

    override suspend fun saveRoomStyle(
        houseId: String, roomId: String, wallColor: String, floorColor: String, widthCm: Int,
    ): PlanRoom {
        val at = rooms.indexOfFirst { it.id == roomId }
        check(at >= 0)
        return rooms[at].copy(
            wallColor = wallColor.uppercase(), floorColor = floorColor.uppercase(),
            widthCm = widthCm,
        ).also { rooms[at] = it }
    }

    override suspend fun saveItem(houseId: String, item: PlanItem): PlanItem {
        val saved = item.copy(id = item.id ?: newId())
        val at = items.indexOfFirst { it.id == saved.id }
        if (at < 0) items += saved else items[at] = saved
        return saved
    }

    override suspend fun deleteItem(houseId: String, itemId: String) {
        items.removeAll { it.id == itemId }
    }

    override suspend fun furniture(houseId: String) = pieces.toList()

    override suspend fun saveFurniture(houseId: String, piece: Piece): Piece {
        val saved = piece.copy(id = piece.id ?: newId())
        val at = pieces.indexOfFirst { it.id == saved.id }
        if (at < 0) pieces += saved else pieces[at] = saved
        return saved
    }

    override suspend fun deleteFurniture(houseId: String, pieceId: String) {
        pieces.removeAll { it.id == pieceId }
    }

    override suspend fun houseRooms(houseId: String) =
        listOf("Living room", "Kitchen", "Bedroom").map { HouseRoom("house-$it", demoText(it)) }

    override suspend fun devices(houseId: String) = listOf(
        PlanDevice(demoText("Router"), "house-Living room", false),
        PlanDevice(demoText("Television"), "house-Living room", false),
        PlanDevice(demoText("Unknown device"), "house-Bedroom", true),
    )

    override suspend fun planDocuments(houseId: String) = documents.toList()

    override suspend fun documentData(houseId: String, documentId: String) =
        documentData[documentId]

    override suspend fun uploadPlan(houseId: String, name: String, data: ByteArray) {
        val id = newId()
        val mime = when (name.substringAfterLast('.').lowercase()) {
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            else -> "image/jpeg"
        }
        documents += PlanDocument(id, "${documents.size}-$name", mime)
        documentData[id] = data
    }

    override suspend fun photos(houseId: String) = photos.toList()

    override suspend fun addPhoto(
        houseId: String, roomId: String, wall: Wall, name: String, data: ByteArray,
    ) {
        val photo = RoomPhoto(newId(), roomId, wall)
        photos += photo
        photoData[photo.id] = data
    }

    override suspend fun photoData(houseId: String, photoId: String) = photoData[photoId]

    override suspend fun deletePhoto(houseId: String, photoId: String) {
        photos.removeAll { it.id == photoId }
        photoData.remove(photoId)
    }

    override suspend fun seeRooms(houseId: String, documentId: String) = listOf(
        SeenRoom(demoText("Balcony"), 0.1, 0.0, 0.3, 0.05),
        SeenRoom(demoText("Kitchen"), 0.56, 0.05, 0.40, 0.38),
    )

    override suspend fun seeFurniture(houseId: String, roomId: String) = listOf(
        SeenPiece(Wall.NORTH, FurnitureKind.CHAIR, "#6D4C41", 0.1, 0.4, 0.25, 0.75),
        SeenPiece(Wall.EAST, FurnitureKind.PLANT, "#2E7D32", 0.7, 0.3, 0.85, 0.7),
    )

    private fun seedItems() {
        fun add(room: String?, kind: ItemKind, detail: String, year: Int = 0,
                status: ItemStatus = ItemStatus.NOT_SET) {
            items += PlanItem(newId(), kind, room, demoText(detail), year, status)
        }
        val done = ItemStatus.DONE
        val planned = ItemStatus.PLANNED
        add("kitchen", ItemKind.WATER_HEATER, "Gas water heater, 11 L", 2019, done)
        add("kitchen", ItemKind.WINDOW, "PVC, double glazing", 2025, done)
        add("living", ItemKind.PAINT, "White, matte", 2023, done)
        add("living", ItemKind.WINDOW, "Aluminium, single glazing")
        add("bathroom", ItemKind.PLUMBING, "Replace old pipes", 2027, planned)
        add("bedroom", ItemKind.PAINT, "Light grey", 2021, done)
        add(null, ItemKind.CENTRAL_HEATING, "Radiators, gas boiler", 2015, done)
        add(null, ItemKind.ELECTRICS, "New distribution board", 2027, planned)
        add(null, ItemKind.ATTIC, "Accessible, not insulated")
        add(null, ItemKind.PARKING, "Space 12, basement")
        add(null, ItemKind.INSULATION, "Front and back walls", 2028, planned)
        add(null, ItemKind.ROOF, "Tiles replaced", 2018, done)
        add(null, ItemKind.LIFT, "Serves all floors", 2022, done)
    }

    private fun seedFurniture() {
        fun add(room: String, kind: FurnitureKind, x: Double, y: Double, rotation: Int,
                color: String, width: Int = kind.width, depth: Int = kind.depth,
                height: Int = kind.height) {
            pieces += newPiece(kind, room).copy(
                id = newId(), x = x, y = y, rotation = rotation, color = color,
                width = width, depth = depth, height = height)
        }
        add("living", FurnitureKind.RUG, 0.45, 0.5, 0, "#BF6B4A", 220, 160, 2)
        add("living", FurnitureKind.SOFA, 0.45, 0.14, 0, "#546E7A", 220, 90, 80)
        add("living", FurnitureKind.TABLE, 0.45, 0.48, 0, "#C8A27A", 110, 60, 45)
        add("living", FurnitureKind.TV_UNIT, 0.45, 0.82, 180, "#6D4C41")
        add("living", FurnitureKind.SHELF, 0.05, 0.45, 270, "#C8A27A")
        add("living", FurnitureKind.PLANT, 0.93, 0.1, 0, "#2E7D32")
        add("kitchen", FurnitureKind.FRIDGE, 0.1, 0.14, 0, "#CFD8DC")
        add("kitchen", FurnitureKind.COUNTER, 0.42, 0.13, 0, "#FAF3E0", 100, 60, 90)
        add("kitchen", FurnitureKind.OVEN, 0.66, 0.13, 0, "#B0BEC5")
        add("kitchen", FurnitureKind.SINK, 0.87, 0.13, 0, "#FAF3E0")
        add("kitchen", FurnitureKind.TABLE, 0.55, 0.7, 0, "#A1794F", 100, 70, 75)
        add("kitchen", FurnitureKind.CHAIR, 0.34, 0.7, 270, "#6D4C41")
        add("kitchen", FurnitureKind.CHAIR, 0.76, 0.7, 90, "#6D4C41")
        add("bathroom", FurnitureKind.BATHTUB, 0.29, 0.28, 0, "#FAFAFA", 165, 70, 55)
        add("bathroom", FurnitureKind.SINK, 0.76, 0.2, 0, "#C8A27A", 70, 48, 85)
        add("bathroom", FurnitureKind.TOILET, 0.92, 0.66, 90, "#FAFAFA")
        add("bedroom", FurnitureKind.RUG, 0.45, 0.6, 0, "#90CAF9", 240, 140, 2)
        add("bedroom", FurnitureKind.BED, 0.42, 0.44, 0, "#283593")
        add("bedroom", FurnitureKind.BOX, 0.66, 0.11, 0, "#C8A27A", 45, 40, 50)
        add("bedroom", FurnitureKind.WARDROBE, 0.07, 0.4, 270, "#D7CCC8")
        add("bedroom", FurnitureKind.DESK, 0.84, 0.8, 90, "#FAFAFA", 100, 55, 75)
        add("hall", FurnitureKind.SHELF, 0.5, 0.12, 0, "#6D4C41", 100, 30, 90)
        add("hall", FurnitureKind.PLANT, 0.9, 0.8, 0, "#2E7D32")
    }
}
