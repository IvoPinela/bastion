package dev.bastion.app.domain.design

const val MAX_ROOM_NAME = 100
const val MAX_DETAIL = 200
const val FIRST_YEAR = 1500
const val LAST_YEAR = 2200
/** The server and the storage bucket enforce the same limit. */
const val MAX_UPLOAD_BYTES = 10 * 1024 * 1024

data class PlanRoom(
    val id: String?,
    val name: String,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    /** `#RRGGBB`, or empty for the standard colour. */
    val wallColor: String = "",
    val floorColor: String = "",
    /** Real width of the room, to size its furniture. Zero means not set. */
    val widthCm: Int = 0,
) {
    val rect get() = PlanRect(x, y, w, h)

    fun at(rect: PlanRect) = copy(x = rect.x, y = rect.y, w = rect.w, h = rect.h)
}

enum class ItemGroup { EQUIPMENT, FEATURE, WORK }

/** What can be recorded in a room or for the whole house. */
enum class ItemKind(val wire: String, val group: ItemGroup) {
    WATER_HEATER("water_heater", ItemGroup.EQUIPMENT),
    CENTRAL_HEATING("central_heating", ItemGroup.EQUIPMENT),
    WINDOW("window", ItemGroup.EQUIPMENT),
    PAINT("paint", ItemGroup.EQUIPMENT),
    ELECTRICS("electrics", ItemGroup.EQUIPMENT),
    PLUMBING("plumbing", ItemGroup.EQUIPMENT),
    OTHER("other", ItemGroup.EQUIPMENT),
    ATTIC("attic", ItemGroup.FEATURE),
    GARAGE("garage", ItemGroup.FEATURE),
    PARKING("parking", ItemGroup.FEATURE),
    INSULATION("insulation", ItemGroup.WORK),
    ROOF("roof", ItemGroup.WORK),
    LIFT("lift", ItemGroup.WORK),
    FACADE("facade", ItemGroup.WORK),
}

enum class ItemStatus(val wire: String) { NOT_SET(""), DONE("done"), PLANNED("planned") }

data class PlanItem(
    val id: String?,
    val kind: ItemKind,
    /** Null means the whole house. */
    val roomId: String? = null,
    val detail: String = "",
    /** Zero means not set. */
    val year: Int = 0,
    val status: ItemStatus = ItemStatus.NOT_SET,
)

data class Plan(val rooms: List<PlanRoom> = emptyList(), val items: List<PlanItem> = emptyList()) {
    fun inRoom(roomId: String) = items.filter { it.roomId == roomId }

    /** Items of the whole house in this group. */
    fun ofHouse(group: ItemGroup) = items.filter { it.roomId == null && it.kind.group == group }
}

enum class Wall(val wire: String) { NORTH("north"), EAST("east"), SOUTH("south"), WEST("west") }

data class RoomPhoto(val id: String, val roomId: String, val wall: Wall)

/** A room of the house, as used by works and devices. */
data class HouseRoom(val id: String, val name: String)

/** A network device assigned to a room of the house. */
data class PlanDevice(val label: String, val roomId: String, val alerted: Boolean)

/** A floor plan file kept with the house documents. */
data class PlanDocument(val id: String, val path: String, val mimeType: String) {
    val isImage get() = mimeType in IMAGE_TYPES
    val isPdf get() = mimeType == PDF_TYPE

    companion object {
        const val PDF_TYPE = "application/pdf"
        val IMAGE_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/webp", "image/bmp")
    }
}

/**
 * The plan picture behind the rooms. [documentId] is the document the local AI can read;
 * it is null when there is only a PDF.
 */
class PlanImage(val data: ByteArray, val isPdf: Boolean, val documentId: String?)

/**
 * A device belongs to the plan room with the same name as the house room it was assigned
 * to. The result maps plan room ids to their devices.
 */
fun devicesByRoom(
    rooms: List<PlanRoom>,
    houseRooms: List<HouseRoom>,
    devices: List<PlanDevice>,
): Map<String, List<PlanDevice>> {
    val byName = rooms.filter { it.id != null }.associate { it.name.lowercase() to it.id!! }
    val names = houseRooms.associate { it.id to it.name.lowercase() }
    return devices.mapNotNull { device ->
        byName[names[device.roomId]]?.let { it to device }
    }.groupBy({ it.first }, { it.second })
}

enum class Problem {
    NAME_MISSING, NAME_LONG, OUTSIDE, DETAIL_LONG, YEAR, STYLE, PIECE, PHOTO_TYPE,
    PHOTOS_FIRST, TOO_LARGE,
}

/** A change refused before it reaches the server; the screen words the [problem]. */
class DesignException(val problem: Problem) : Exception(problem.name)

fun checkedRoom(room: PlanRoom): PlanRoom {
    val name = room.name.trim()
    if (name.isEmpty()) throw DesignException(Problem.NAME_MISSING)
    if (name.length > MAX_ROOM_NAME) throw DesignException(Problem.NAME_LONG)
    val inside = room.x >= 0 && room.y >= 0 && room.w > 0 && room.h > 0 &&
        room.x + room.w <= 1.00001 && room.y + room.h <= 1.00001
    if (!inside) throw DesignException(Problem.OUTSIDE)
    return room.copy(name = name)
}

fun checkedItem(item: PlanItem): PlanItem {
    val detail = item.detail.trim()
    if (detail.length > MAX_DETAIL) throw DesignException(Problem.DETAIL_LONG)
    if (item.year != 0 && item.year !in FIRST_YEAR..LAST_YEAR) throw DesignException(Problem.YEAR)
    return item.copy(detail = detail)
}

fun checkStyle(wallColor: String, floorColor: String, widthCm: Int) {
    val colors = listOf(wallColor, floorColor).all { it.isEmpty() || isColor(it) }
    if (!colors || (widthCm != 0 && widthCm !in MIN_ROOM_WIDTH..MAX_ROOM_WIDTH)) {
        throw DesignException(Problem.STYLE)
    }
}

fun checkedPiece(piece: Piece): Piece {
    if (!validPiece(piece)) throw DesignException(Problem.PIECE)
    return piece.copy(color = piece.color.uppercase())
}
