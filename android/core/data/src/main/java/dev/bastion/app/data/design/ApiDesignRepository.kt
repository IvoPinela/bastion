package dev.bastion.app.data.design

import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.text
import dev.bastion.app.domain.design.FurnitureKind
import dev.bastion.app.domain.design.HouseRoom
import dev.bastion.app.domain.design.ItemKind
import dev.bastion.app.domain.design.ItemStatus
import dev.bastion.app.domain.design.MAX_UPLOAD_BYTES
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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A stored plan image may be a little larger than an upload (rendered by the server). */
private const val MAX_DOWNLOAD = MAX_UPLOAD_BYTES + 2 * 1024 * 1024

class ApiDesignRepository(private val client: ApiClient) : DesignRepository {
    // Documents and photos never change, so each is downloaded once.
    private val files = ConcurrentHashMap<String, ByteArray>()

    private fun house(houseId: String, vararg more: String) = listOf("houses", houseId, *more)

    private fun room(row: JSONObject) = PlanRoom(
        row.getString("id"), row.getString("name"),
        row.getDouble("x"), row.getDouble("y"), row.getDouble("w"), row.getDouble("h"),
        row.text("wall_color"), row.text("floor_color"), row.optInt("width_cm", 0),
    )

    private fun piece(row: JSONObject) = Piece(
        row.getString("id"), row.getString("room_id"),
        FurnitureKind.of(row.getString("kind")) ?: FurnitureKind.BOX,
        row.getDouble("x"), row.getDouble("y"),
        row.getInt("width"), row.getInt("depth"), row.getInt("height"),
        row.getInt("rotation"), row.getString("color"),
    )

    /** Null for a kind this version does not know. */
    private fun item(row: JSONObject): PlanItem? {
        val kind = ItemKind.entries.firstOrNull { it.wire == row.getString("kind") } ?: return null
        return PlanItem(
            row.getString("id"), kind, row.text("room_id").ifEmpty { null },
            row.text("detail"), row.optInt("year", 0),
            ItemStatus.entries.firstOrNull { it.wire == row.text("status") } ?: ItemStatus.NOT_SET,
        )
    }

    private fun <T> JSONArray.rows(map: (JSONObject) -> T): List<T> =
        List(length()) { map(getJSONObject(it)) }

    override suspend fun plan(houseId: String): Plan {
        val text = client.get(house(houseId, "plan"))
        return client.read {
            val body = JSONObject(text)
            Plan(
                body.getJSONArray("rooms").rows(::room),
                body.getJSONArray("items").rows(::item).filterNotNull(),
            )
        }
    }

    override suspend fun saveRoom(houseId: String, room: PlanRoom): PlanRoom {
        val body = JSONObject().put("name", room.name)
            .put("x", room.x).put("y", room.y).put("w", room.w).put("h", room.h)
        val id = room.id
        val text = if (id == null) client.post(house(houseId, "plan", "rooms"), body)
        else client.put(house(houseId, "plan", "rooms", id), body)
        return client.read { room(JSONObject(text)) }
    }

    override suspend fun deleteRoom(houseId: String, roomId: String) {
        client.delete(house(houseId, "plan", "rooms", roomId))
    }

    override suspend fun saveRoomStyle(
        houseId: String, roomId: String, wallColor: String, floorColor: String, widthCm: Int,
    ): PlanRoom {
        val body = JSONObject().put("wall_color", wallColor.uppercase())
            .put("floor_color", floorColor.uppercase()).put("width_cm", widthCm)
        val text = client.put(house(houseId, "plan", "rooms", roomId, "style"), body)
        return client.read { room(JSONObject(text)) }
    }

    override suspend fun saveItem(houseId: String, item: PlanItem): PlanItem {
        val body = JSONObject().put("kind", item.kind.wire)
            .put("room_id", item.roomId ?: JSONObject.NULL)
            .put("detail", item.detail).put("year", item.year).put("status", item.status.wire)
        val id = item.id
        val text = if (id == null) client.post(house(houseId, "plan", "items"), body)
        else client.put(house(houseId, "plan", "items", id), body)
        return client.read { item(JSONObject(text)) } ?: throw client.unexpected()
    }

    override suspend fun deleteItem(houseId: String, itemId: String) {
        client.delete(house(houseId, "plan", "items", itemId))
    }

    override suspend fun furniture(houseId: String): List<Piece> =
        client.list(house(houseId, "plan", "furniture"), ::piece)

    override suspend fun saveFurniture(houseId: String, piece: Piece): Piece {
        val body = JSONObject().put("room_id", piece.roomId).put("kind", piece.kind.wire)
            .put("x", piece.x).put("y", piece.y).put("width", piece.width)
            .put("depth", piece.depth).put("height", piece.height)
            .put("rotation", piece.rotation).put("color", piece.color)
        val id = piece.id
        val text = if (id == null) client.post(house(houseId, "plan", "furniture"), body)
        else client.put(house(houseId, "plan", "furniture", id), body)
        return client.read { piece(JSONObject(text)) }
    }

    override suspend fun deleteFurniture(houseId: String, pieceId: String) {
        client.delete(house(houseId, "plan", "furniture", pieceId))
    }

    override suspend fun houseRooms(houseId: String): List<HouseRoom> =
        client.list(house(houseId, "rooms")) {
            HouseRoom(it.getString("id"), it.getString("name"))
        }

    override suspend fun devices(houseId: String): List<PlanDevice> {
        val alerts = client.get(
            house(houseId, "alerts"), mapOf("acknowledged" to "false", "limit" to "100"))
        val alerted = client.read {
            JSONArray(alerts).rows { it.text("device_id") }.toSet()
        }
        val devices = client.get(house(houseId, "devices"), mapOf("limit" to "100"))
        return client.read {
            JSONArray(devices).rows { row ->
                val label = listOf("name", "hostname", "ip", "mac")
                    .map { row.text(it) }.firstOrNull { it.isNotEmpty() }.orEmpty()
                PlanDevice(label, row.text("room_id"), row.getString("id") in alerted)
            }.filter { it.roomId.isNotEmpty() }
        }
    }

    override suspend fun planDocuments(houseId: String): List<PlanDocument> {
        val text = client.get(house(houseId, "property"))
        return client.read {
            JSONObject(text).getJSONArray("documents").rows { row ->
                if (row.getString("kind") != "floor_plan") null
                else PlanDocument(
                    row.getString("id"), row.getString("storage_path"), row.text("mime_type"))
            }.filterNotNull().sortedBy { it.path }
        }
    }

    override suspend fun documentData(houseId: String, documentId: String): ByteArray? =
        files[documentId]
            ?: download(house(houseId, "property", "documents", documentId, "url"))
                .also { files[documentId] = it }

    override suspend fun uploadPlan(houseId: String, name: String, data: ByteArray) {
        if (data.size > MAX_UPLOAD_BYTES) throw client.tooLarge()
        client.upload(
            house(houseId, "property", "documents"), data,
            mapOf("filename" to name.ifBlank { "plan" }.takeLast(255), "kind" to "floor_plan"),
        )
    }

    override suspend fun photos(houseId: String): List<RoomPhoto> =
        client.list(house(houseId, "plan", "photos")) { row ->
            Wall.entries.firstOrNull { it.wire == row.getString("wall") }?.let {
                RoomPhoto(row.getString("id"), row.getString("room_id"), it)
            }
        }.filterNotNull()

    override suspend fun addPhoto(
        houseId: String, roomId: String, wall: Wall, name: String, data: ByteArray,
    ) {
        if (data.size > MAX_UPLOAD_BYTES) throw client.tooLarge()
        client.upload(
            house(houseId, "plan", "rooms", roomId, "photos"), data,
            mapOf("filename" to name.ifBlank { "photo.jpg" }.takeLast(255), "wall" to wall.wire),
        )
    }

    override suspend fun photoData(houseId: String, photoId: String): ByteArray? =
        files[photoId]
            ?: download(house(houseId, "plan", "photos", photoId, "url"))
                .also { files[photoId] = it }

    override suspend fun deletePhoto(houseId: String, photoId: String) {
        client.delete(house(houseId, "plan", "photos", photoId))
        files.remove(photoId)
    }

    override suspend fun seeRooms(houseId: String, documentId: String): List<SeenRoom> {
        val text = client.post(house(houseId, "vision", "plan", documentId))
        return client.read {
            JSONArray(text).rows {
                SeenRoom(
                    it.getString("name"), it.getDouble("x"), it.getDouble("y"),
                    it.getDouble("w"), it.getDouble("h"))
            }
        }
    }

    override suspend fun seeFurniture(houseId: String, roomId: String): List<SeenPiece> {
        // This route takes the kinds in the query and no body.
        val text = client.upload(
            house(houseId, "vision", "rooms", roomId), ByteArray(0),
            mapOf("kinds" to FurnitureKind.entries.joinToString(",") { it.wire }),
        )
        return client.read {
            JSONArray(text).rows { row ->
                val wall = Wall.entries.firstOrNull { it.wire == row.getString("wall") }
                val kind = FurnitureKind.of(row.getString("kind"))
                if (wall == null || kind == null) null
                else SeenPiece(
                    wall, kind, row.text("color"),
                    row.getDouble("x1"), row.getDouble("y1"),
                    row.getDouble("x2"), row.getDouble("y2"),
                    if (row.isNull("floor")) null else row.getDouble("floor"),
                )
            }.filterNotNull()
        }
    }

    /** Asks for the short-lived address of a stored file and reads it. */
    private suspend fun download(path: List<String>): ByteArray {
        val text = client.get(path)
        val url = client.resolve(client.read { JSONObject(text).getString("url") })
        if (!url.startsWith("https://")) throw client.unexpected()
        return withContext(Dispatchers.IO) {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                try {
                    if (connection.responseCode !in 200..299) throw client.unexpected()
                    connection.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (out.size() + count > MAX_DOWNLOAD) throw client.tooLarge()
                            out.write(buffer, 0, count)
                        }
                        out.toByteArray()
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                throw client.unexpected()
            }
        }
    }
}
