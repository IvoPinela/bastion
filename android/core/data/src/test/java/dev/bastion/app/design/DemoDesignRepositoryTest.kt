package dev.bastion.app.design

import dev.bastion.app.data.design.DemoDesignRepository
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.validPiece
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoDesignRepositoryTest {
    @Test
    fun theDemoHouseIsDrawnAndFurnished() = runBlocking {
        val repository = DemoDesignRepository()
        val rooms = repository.plan("h").rooms
        assertEquals(5, rooms.size)
        val pieces = repository.furniture("h")
        assertTrue(pieces.all { validPiece(it) })
        assertEquals(rooms.map { it.id }.toSet(), pieces.map { it.roomId }.toSet())
        val document = repository.planDocuments("h").single()
        assertTrue(document.isImage)
        assertTrue(repository.documentData("h", document.id)!!.isNotEmpty())
    }

    @Test
    fun renamingARoomKeepsItsColours() = runBlocking {
        val repository = DemoDesignRepository()
        val room = repository.plan("h").rooms.first()
        val saved = repository.saveRoom(
            "h", PlanRoom(room.id, "Other", room.x, room.y, room.w, room.h))
        assertEquals(room.wallColor, saved.wallColor)
        assertEquals(room.widthCm, saved.widthCm)
    }
}
