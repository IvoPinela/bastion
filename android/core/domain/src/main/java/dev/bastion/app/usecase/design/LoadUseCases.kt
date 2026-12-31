package dev.bastion.app.usecase.design

import javax.inject.Inject
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.design.HouseRoom
import dev.bastion.app.domain.design.Piece
import dev.bastion.app.domain.design.Plan
import dev.bastion.app.domain.design.PlanDevice
import dev.bastion.app.domain.design.PlanImage
import dev.bastion.app.domain.design.RoomPhoto

data class Design(
    val plan: Plan,
    val pieces: List<Piece>,
    val photos: List<RoomPhoto>,
    val houseRooms: List<HouseRoom>,
    val devices: List<PlanDevice>,
    /** True when furniture or photos could not be read. */
    val partial: Boolean,
)

class LoadDesignUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String): Design {
        val plan = repository.plan(houseId)
        var partial = false
        // The plan is still useful without the rest.
        suspend fun <T> optional(essential: Boolean, read: suspend () -> List<T>): List<T> = try {
            read()
        } catch (e: RepositoryException) {
            if (essential) partial = true
            emptyList()
        }
        val pieces = optional(true) { repository.furniture(houseId) }
        val photos = optional(true) { repository.photos(houseId) }
        val rooms = optional(false) { repository.houseRooms(houseId) }
        val devices = optional(false) { repository.devices(houseId) }
        return Design(plan, pieces, photos, rooms, devices, partial)
    }
}

/** The newest floor plan that can be drawn; a PDF only when there is no picture. */
class LoadPlanImageUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String): PlanImage? {
        val documents = repository.planDocuments(houseId)
        val picture = documents.lastOrNull { it.isImage }
        val shown = picture ?: documents.lastOrNull { it.isPdf } ?: return null
        val data = repository.documentData(houseId, shown.id) ?: return null
        return PlanImage(data, shown.isPdf, picture?.id)
    }
}

class LoadPhotoUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, photoId: String): ByteArray? =
        repository.photoData(houseId, photoId)
}
