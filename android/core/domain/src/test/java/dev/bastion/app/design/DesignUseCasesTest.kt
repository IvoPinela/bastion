package dev.bastion.app.design

import dev.bastion.app.data.demoText
import dev.bastion.app.data.design.DemoDesignRepository
import dev.bastion.app.domain.design.DesignException
import dev.bastion.app.domain.design.PlanRoom
import dev.bastion.app.domain.design.Problem
import dev.bastion.app.domain.design.Wall
import dev.bastion.app.usecase.design.ConfirmFurnitureUseCase
import dev.bastion.app.usecase.design.ConfirmRoomsUseCase
import dev.bastion.app.usecase.design.DeleteRoomUseCase
import dev.bastion.app.usecase.design.ImportPlanUseCase
import dev.bastion.app.usecase.design.LoadPlanImageUseCase
import dev.bastion.app.usecase.design.PlanFile
import dev.bastion.app.usecase.design.RestoreRoomUseCase
import dev.bastion.app.usecase.design.SaveRoomUseCase
import dev.bastion.app.usecase.design.SuggestFurnitureUseCase
import dev.bastion.app.usecase.design.SuggestRoomsUseCase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignUseCasesTest {
    private val repository = DemoDesignRepository()

    private fun problem(block: suspend () -> Unit): Problem? = try {
        runBlocking { block() }
        null
    } catch (e: DesignException) {
        e.problem
    }

    @Test
    fun aRoomNeedsANameAndMustStayInThePlan() {
        val save = SaveRoomUseCase(repository)
        assertEquals(Problem.NAME_MISSING,
            problem { save("h", PlanRoom(null, " ", 0.0, 0.0, 1.0, 1.0)) })
        assertEquals(Problem.OUTSIDE,
            problem { save("h", PlanRoom(null, "A", 0.6, 0.0, 0.5, 1.0)) })
    }

    @Test
    fun aDeletedRoomComesBackWithItsRecordsAndFurniture() = runBlocking {
        val room = repository.plan("h").rooms.first { it.name == demoText("Kitchen") }
        val deleted = DeleteRoomUseCase(repository)("h", room)
        assertTrue(repository.plan("h").rooms.none { it.name == demoText("Kitchen") })
        RestoreRoomUseCase(repository)("h", deleted)
        val again = repository.plan("h").rooms.first { it.name == demoText("Kitchen") }
        assertEquals(room.widthCm, again.widthCm)
        assertEquals(deleted.items.size, repository.plan("h").inRoom(again.id!!).size)
        assertEquals(deleted.pieces.size,
            repository.furniture("h").count { it.roomId == again.id })
    }

    @Test
    fun aRoomWithPhotosIsNotDeleted() {
        val room = runBlocking {
            repository.addPhoto("h", "kitchen", Wall.NORTH, "a.jpg", byteArrayOf(1))
            repository.plan("h").rooms.first { it.id == "kitchen" }
        }
        assertEquals(Problem.PHOTOS_FIRST,
            problem { DeleteRoomUseCase(repository)("h", room) })
    }

    @Test
    fun suggestionsAreSavedOnlyWhenConfirmed() = runBlocking {
        val rooms = SuggestRoomsUseCase(repository)("h", "demo-plan")
        assertEquals(listOf(demoText("Balcony")), rooms.map { it.name })
        assertEquals(5, repository.plan("h").rooms.size)
        ConfirmRoomsUseCase(repository)("h", rooms)
        assertEquals(6, repository.plan("h").rooms.size)

        val before = repository.furniture("h").size
        val pieces = SuggestFurnitureUseCase(repository)("h", "hall")
        assertTrue(pieces.isNotEmpty())
        assertEquals(before, repository.furniture("h").size)
        ConfirmFurnitureUseCase(repository)("h", pieces)
        assertEquals(before + pieces.size, repository.furniture("h").size)
    }

    @Test
    fun aPdfGetsOurDrawingWhenTheServerMakesNone() = runBlocking {
        ImportPlanUseCase(repository)("h", PlanFile("plan.pdf", byteArrayOf(1), byteArrayOf(2)))
        val image = LoadPlanImageUseCase(repository)("h")!!
        assertTrue(!image.isPdf)
        assertEquals(2, image.data.single().toInt())
    }
}
