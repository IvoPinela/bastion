package dev.bastion.app.design

import dev.bastion.app.domain.design.*
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as the desktop's tests of logic/plan.py. */
class GeometryTest {
    private val whole = PlanRect(0.0, 0.0, 1.0, 1.0)

    @Test
    fun twoTapsInAnyOrderMakeARoomInsideThePlan() {
        assertEquals(
            PlanRect(0.25, 0.25, 0.5, 0.5),
            rectFromTaps(Pt(300.0, 150.0), Pt(100.0, 50.0), 400.0, 200.0),
        )
        assertEquals(whole, rectFromTaps(Pt(-10.0, -10.0), Pt(500.0, 500.0), 400.0, 200.0))
        assertNull(rectFromTaps(Pt(100.0, 50.0), Pt(102.0, 150.0), 400.0, 200.0))
        assertNull(rectFromTaps(Pt(0.0, 0.0), Pt(1.0, 1.0), 0.0, 0.0))
    }

    @Test
    fun clampedRoomsNeverLeaveThePlan() {
        val cases = listOf(
            listOf(0.9, 0.9, 0.5, 0.5), listOf(-1.0, 2.0, 0.0, 9.0),
            listOf(0.33335, 0.66665, 0.66666, 0.33333),
        )
        for ((x, y, w, h) in cases) {
            val r = clampRect(x, y, w, h)
            assertTrue(r.x >= 0 && r.y >= 0 && r.w > 0 && r.h > 0)
            assertTrue(round4(r.x + r.w) <= 1 && round4(r.y + r.h) <= 1)
        }
    }

    @Test
    fun theSmallestRoomUnderAPointWins() {
        val rects = listOf(whole, PlanRect(0.4, 0.4, 0.2, 0.2))
        assertEquals(1, roomAt(rects, 0.5, 0.5))
        assertEquals(0, roomAt(rects, 0.1, 0.1))
        assertNull(roomAt(rects.drop(1), 0.1, 0.1))
    }

    @Test
    fun roomsArePaintedFromFarToNear() {
        val order = drawOrder(listOf(
            PlanRect(0.5, 0.5, 0.2, 0.2), PlanRect(0.0, 0.0, 1.0, 0.5),
            PlanRect(0.0, 0.5, 0.2, 0.2),
        ))
        assertEquals(1, order.first())
        assertEquals(listOf(0, 1, 2), order.sorted())
    }

    @Test
    fun theFlatViewMatchesTheImageExactly() {
        val flat = scene(listOf(PlanRect(0.25, 0.5, 0.5, 0.25)), 400.0, 200.0, 0.0)
        val floor = flat.faces.single()
        assertEquals(Part.FLOOR, floor.part)
        assertEquals(
            listOf(Pt(100.0, 100.0), Pt(300.0, 100.0), Pt(300.0, 150.0), Pt(100.0, 150.0)),
            floor.points,
        )
        assertEquals(listOf(Label(0, 200.0, 125.0)), flat.labels)
    }

    @Test
    fun theTurnedViewHasWallsAndStaysInTheFrame() {
        val rects = listOf(PlanRect(0.0, 0.0, 0.5, 1.0), PlanRect(0.5, 0.0, 0.5, 1.0))
        val faces = scene(rects, 400.0, 300.0, 1.0).faces
        assertEquals(10, faces.size)
        for (p in faces.flatMap { it.points }) {
            assertTrue(p.x in 0.0..400.0 && p.y in 0.0..300.0)
        }
    }

    /** Numbers printed by the desktop's scene() for the same input. */
    @Test
    fun aTurnedFurnishedPlanIsProjectedAsOnTheDesktop() {
        val rects = listOf(
            PlanRect(0.0, 0.0, 0.5, 0.5), PlanRect(0.5, 0.0, 0.5, 1.0),
            PlanRect(0.0, 0.5, 0.5, 0.5),
        )
        val table = Piece(null, "r", FurnitureKind.TABLE, 0.5, 0.5, 140, 85, 75, 90, "#A1794F")
        val drawn = scene(
            rects, 400.0, 300.0, 0.8,
            mapOf(0 to solidsOf(table, rects[0], 4.0 / 3, 400)), yaw = 0.7,
        )
        assertEquals(34, drawn.faces.size)
        assertEquals(
            listOf(Part.FLOOR, Part.WEST, Part.NORTH, Part.SHADOW), drawn.faces.take(4).map { it.part })
        fun check(face: Face, vararg expected: Double) {
            face.points.forEachIndexed { i, p ->
                assertEquals(expected[2 * i], p.x, 1e-5)
                assertEquals(expected[2 * i + 1], p.y, 1e-5)
            }
        }
        check(drawn.faces.first(), 251.206389, 46.93961, 310.450212, 141.190458,
            200.0, 169.627493, 140.756177, 75.376645)
        assertEquals(Part.SOUTH, drawn.faces.last().part)
        assertEquals(1, drawn.faces.last().room)
        check(drawn.faces.last(), 148.793611, 292.315376, 89.549788, 198.064528,
            89.549788, 186.615157, 148.793611, 280.866005)
        assertEquals(listOf(0, 2, 1), drawn.labels.map { it.room })
        assertEquals(229.520759, drawn.labels[0].x, 1e-5)
        assertEquals(136.23923, drawn.labels[0].y, 1e-5)
    }

    @Test
    fun frameKeepsTheProportions() {
        assertEquals(600 to 300, frameSize(2.0, 600.0, 500.0))
        assertEquals(250 to 500, frameSize(0.5, 600.0, 500.0))
    }

    private fun box(x0: Double, y0: Double, x1: Double, y1: Double, z0: Double = 0.0,
                    z1: Double = 1.0, flat: Boolean = false) =
        Solid(listOf(Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1)), z0, z1, "#808080", flat)

    @Test
    fun farSolidsArePaintedFirst() {
        val near = box(0.6, 0.1, 0.8, 0.3)
        val far = box(0.1, 0.1, 0.5, 0.9)
        assertEquals(listOf(1, 0), solidOrder(listOf(near, far)))
        val top = box(0.1, 0.1, 0.5, 0.5, 0.9, 1.0)
        val leg = box(0.1, 0.1, 0.2, 0.2, 0.0, 0.9)
        assertEquals(listOf(1, 0), solidOrder(listOf(top, leg)))
        assertEquals(listOf(1, 0), solidOrder(
            listOf(box(0.5, 0.5, 0.9, 0.9), box(0.0, 0.0, 1.0, 1.0, flat = true))))
    }

    @Test
    fun turningByHandKeepsTheHouseInPlaceAndInTheFrame() {
        val rects = listOf(PlanRect(0.0, 0.0, 0.6, 1.0), PlanRect(0.59, 0.0, 0.41, 1.0))
        val middles = (0 until 36).map { step ->
            val drawn = scene(rects, 400.0, 300.0, 1.0, yaw = step * 0.175, steady = true)
            val points = drawn.faces.filter { it.part == Part.FLOOR }.flatMap { it.points }
            assertTrue(drawn.faces.flatMap { it.points }.all {
                it.x in 0.0..400.0 && it.y in 0.0..300.0
            })
            Pt((points.maxOf { it.x } + points.minOf { it.x }) / 2,
                (points.maxOf { it.y } + points.minOf { it.y }) / 2)
        }
        assertTrue(middles.all { abs(it.x - 200) < 1 && abs(it.y - middles[0].y) < 1 })
    }

    @Test
    fun wallsWithARoomBehindThemAreLow() {
        val rects = listOf(
            PlanRect(0.0, 0.0, 0.5, 0.5), PlanRect(0.0, 0.5, 0.5, 0.5),
            PlanRect(0.5, 0.0, 0.5, 1.0),
        )
        assertTrue(wallHidden(rects, 1, Part.NORTH))
        assertTrue(!wallHidden(rects, 0, Part.NORTH))
        assertTrue(wallHidden(rects, 2, Part.WEST))
        assertTrue(!wallHidden(rects, 0, Part.WEST))
    }

    @Test
    fun colourShadingAndTheBounce() {
        assertEquals("#404040", shade("#808080", 0.5))
        assertEquals("#FFFFFF", shade("#000000", 2.0))
        assertEquals(0.0, backOut(0.0), 0.0)
        assertEquals(1.0, backOut(1.0), 0.0)
        assertTrue((0..100).maxOf { backOut(it / 100.0) } > 1)
    }

    @Test
    fun draggingMovesAndResizesInsideThePlan() {
        val room = PlanRect(0.2, 0.2, 0.4, 0.4)
        assertEquals(PlanRect(0.6, 0.0, 0.4, 0.4), dragRoom(room, Handle.MOVE, 0.9, -0.9))
        assertEquals(PlanRect(0.2, 0.2, 0.8, 0.5), dragRoom(room, Handle.BOTTOM_RIGHT, 0.9, 0.1))
        assertEquals(PlanRect(0.58, 0.3, 0.02, 0.3), dragRoom(room, Handle.TOP_LEFT, 0.9, 0.1))
        assertEquals(Handle.MOVE, handleAt(room, 160.0, 120.0, 400.0, 300.0, 24.0))
        assertEquals(Handle.TOP_LEFT, handleAt(room, 75.0, 55.0, 400.0, 300.0, 24.0))
        assertNull(handleAt(room, 390.0, 290.0, 400.0, 300.0, 24.0))
    }

    @Test
    fun zoomingNeverLeavesAGap() {
        val zoomed = Viewport().transformed(200.0, 150.0, 0.0, 0.0, 2.0, 400.0, 300.0)
        assertEquals(Viewport(2.0, -200.0, -150.0), zoomed)
        assertEquals(Pt(200.0, 150.0), zoomed.toContent(200.0, 150.0))
        assertEquals(Viewport(2.0, 0.0, -300.0),
            zoomed.transformed(0.0, 0.0, 999.0, -999.0, 1.0, 400.0, 300.0))
        assertEquals(Viewport(), zoomed.transformed(0.0, 0.0, 0.0, 0.0, 0.1, 400.0, 300.0))
    }
}
