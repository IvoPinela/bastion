package dev.bastion.app.design

import dev.bastion.app.domain.design.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The same cases as the desktop's tests of furniture, placing and vision. */
class FurnitureTest {
    private val whole = PlanRect(0.0, 0.0, 1.0, 1.0)
    private val size = RoomSize(400.0, 300.0)

    private fun piece(kind: FurnitureKind, x: Double, y: Double, w: Int, d: Int, h: Int,
                      turn: Int = 0, id: String? = null) =
        Piece(id, "r", kind, x, y, w, d, h, turn, "#808080")

    @Test
    fun everyKindHasAShapeInsideItsFootprint() {
        val room = PlanRect(0.2, 0.1, 0.5, 0.6)
        for (kind in FurnitureKind.entries) {
            for (turn in ROTATIONS) {
                val found = solidsOf(piece(kind, 0.0, 1.0, 100, 70, 90, turn), room, 4.0 / 3, 500)
                assertTrue(found.isNotEmpty())
                for (solid in found) {
                    assertTrue(solid.z0 >= 0 && solid.z0 < solid.z1)
                    for (p in solid.base) {
                        assertTrue(p.x >= room.x - 1e-9 && p.x <= room.x + room.w + 1e-9)
                        assertTrue(p.y >= room.y - 1e-9 && p.y <= room.y + room.h + 1e-9)
                    }
                }
            }
        }
    }

    @Test
    fun footprintsTurnStayInsideAndShrink() {
        val bed = piece(FurnitureKind.BED, 0.0, 0.0, 150, 200, 90)
        assertEquals(Footprint(0.0, 0.0, 150.0, 200.0), footprint(bed, size))
        val turned = piece(FurnitureKind.BED, 1.0, 1.0, 150, 200, 90, 90)
        assertEquals(Footprint(200.0, 150.0, 200.0, 150.0), footprint(turned, size))
        val huge = piece(FurnitureKind.RUG, 0.5, 0.5, 600, 600, 2)
        assertEquals(Footprint(50.0, 0.0, 300.0, 300.0), footprint(huge, size))
        assertEquals(0.1875, placed(bed, size).x, 0.0)
        assertEquals(0.3333, placed(bed, size).y, 0.0)
        assertEquals(RoomSize(400.0, 300.0), roomSize(PlanRect(0.0, 0.0, 0.5, 0.5), 4.0 / 3, 400))
    }

    @Test
    fun theBackOfAPieceTurnsClockwise() {
        for ((turn, side) in listOf(0 to "top", 90 to "right", 180 to "bottom", 270 to "left")) {
            val sofa = piece(FurnitureKind.SOFA, 0.5, 0.5, 200, 90, 80, turn)
            val back = solidsOf(sofa, whole, 4.0 / 3, 400)[1]
            val x = back.base.sumOf { it.x } / 4
            val y = back.base.sumOf { it.y } / 4
            val found = if (abs(x - 0.5) > 0.05) {
                if (x < 0.5) "left" else "right"
            } else {
                if (y < 0.5) "top" else "bottom"
            }
            assertEquals(side, found)
        }
    }

    @Test
    fun aRugIsUnderAndATapPrefersWhatStands() {
        val rug = piece(FurnitureKind.RUG, 0.5, 0.5, 200, 140, 2, id = "1")
        val table = piece(FurnitureKind.TABLE, 0.5, 0.5, 100, 60, 75, id = "2")
        assertEquals(table, pieceAt(listOf(table, rug), size, 0.5, 0.5))
        assertEquals(rug, pieceAt(listOf(table, rug), size, 0.3, 0.5))
        assertNull(pieceAt(listOf(table, rug), size, 0.01, 0.01))
    }

    @Test
    fun furnitureGrowsInTheTurnedViewAndCanBeTapped() {
        val inside = mapOf(
            0 to solidsOf(newPiece(FurnitureKind.WARDROBE, "r"), whole, 4.0 / 3))
        assertTrue(scene(listOf(whole), 400.0, 300.0, 0.0, inside).faces
            .none { it.part == Part.SOLID })
        val drawn = scene(listOf(whole), 400.0, 300.0, 1.0, inside)
        val faces = drawn.faces.filter { it.part == Part.SOLID }
        assertTrue(faces.isNotEmpty() && faces.all { it.color.startsWith("#") })
        assertEquals(listOf(Part.EAST, Part.SOUTH), drawn.faces.takeLast(2).map { it.part })
        val top = faces.last().points
        assertEquals(0, floorAt(drawn, top.sumOf { it.x } / top.size, top.sumOf { it.y } / top.size))
    }

    @Test
    fun aRoomAloneIsDrawnAndItsPiecesAreTagged() {
        val drawn = roomScene(300, listOf(newPiece(FurnitureKind.SOFA, "r")), 400.0, 300.0, 1.0)
        assertTrue(drawn.faces.any { it.part == Part.SOLID && it.tag == 0 })
    }

    private fun seen(wall: Wall, y2: Double = 0.6, floor: Double? = null) =
        SeenPiece(wall, FurnitureKind.SOFA, "#607d8b", 0.1, 0.3, 0.3, y2, floor)

    @Test
    fun photoPositionsFollowTheWall() {
        val at = Wall.entries.map { pieceFromPhoto("r", seen(it)) }
        assertEquals(
            listOf(
                Triple(0.2, 0.1, 0), Triple(0.9, 0.2, 90),
                Triple(0.8, 0.9, 180), Triple(0.1, 0.8, 270),
            ),
            at.map { Triple(it.x, it.y, it.rotation) },
        )
        assertTrue(at.all { validPiece(it) })
        assertEquals("#607D8B", at[0].color)
        assertEquals(listOf(at[0], at[1]), withoutRepeats(listOf(at[0], at[0], at[1]), emptyList()))
    }

    @Test
    fun depthFollowsTheFloorLineOfEachPhoto() {
        fun away(y2: Double, floor: Double) =
            pieceFromPhoto("r", seen(Wall.NORTH, y2, floor)).y
        assertEquals(0.1, away(0.78, 0.75), 0.0)
        assertTrue(away(1.0, 0.75) > away(0.9, 0.75))
        assertTrue(away(0.9, 0.75) > away(0.9, 0.85))
    }

    @Test
    fun aRoomAlreadyOnThePlanIsRecognisedByItsPlace() {
        val room = PlanRect(0.0, 0.0, 0.5, 0.5)
        assertTrue(sameRoom(room, PlanRect(0.02, 0.01, 0.5, 0.5)))
        assertTrue(!sameRoom(room, PlanRect(0.5, 0.0, 0.5, 0.5)))
        val there = listOf(PlanRoom("1", "Kitchen", 0.0, 0.0, 0.5, 0.5))
        val found = listOf(
            SeenRoom("KITCHEN", 0.6, 0.6, 0.2, 0.2), SeenRoom("Room", 0.0, 0.0, 0.5, 0.5),
            SeenRoom("Hall", 0.6, 0.0, 0.2, 0.2),
        )
        assertEquals(listOf("Hall"), newRooms(found, there).map { it.name })
    }

    @Test
    fun theDemoPlanIsAPngOfTheRightSize() {
        val png = demoPlanPng(listOf(whole), 40, 30)
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), png.take(4).map { it.toInt() and 0xFF })
        assertEquals(40, png[19].toInt())
        assertEquals(30, png[23].toInt())
    }

    @Test
    fun devicesBelongToThePlanRoomWithTheSameName() {
        val rooms = listOf(PlanRoom("p", "Living Room", 0.0, 0.0, 1.0, 1.0))
        val found = devicesByRoom(
            rooms, listOf(HouseRoom("h", "living room")),
            listOf(PlanDevice("TV", "h", false), PlanDevice("Other", "x", false)),
        )
        assertEquals(listOf("TV"), found.getValue("p").map { it.label })
    }
}
