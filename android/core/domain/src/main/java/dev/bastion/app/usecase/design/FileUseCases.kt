package dev.bastion.app.usecase.design

import javax.inject.Inject
import dev.bastion.app.data.design.DesignRepository
import dev.bastion.app.domain.design.DesignException
import dev.bastion.app.domain.design.MAX_UPLOAD_BYTES
import dev.bastion.app.domain.design.Problem
import dev.bastion.app.domain.design.Wall

/** A file ready to send; [rendered] is the first page of a PDF drawn as PNG. */
class PlanFile(val name: String, val data: ByteArray, val rendered: ByteArray? = null)

class ImportPlanUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, file: PlanFile) {
        if (file.data.size > MAX_UPLOAD_BYTES) throw DesignException(Problem.TOO_LARGE)
        val rendered = file.rendered
        if (rendered == null) {
            repository.uploadPlan(houseId, file.name, file.data)
            return
        }
        val before = repository.planDocuments(houseId).map { it.id }.toSet()
        repository.uploadPlan(houseId, file.name, file.data)
        // The server usually draws the page itself; if it did not, send our drawing.
        val drawn = repository.planDocuments(houseId).any { it.id !in before && it.isImage }
        if (!drawn && rendered.size <= MAX_UPLOAD_BYTES) {
            repository.uploadPlan(houseId, file.name.substringBeforeLast('.') + ".png", rendered)
        }
    }
}

class AddPhotoUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, roomId: String, wall: Wall, file: PlanFile) {
        if (file.data.size > MAX_UPLOAD_BYTES) throw DesignException(Problem.TOO_LARGE)
        repository.addPhoto(houseId, roomId, wall, file.name, file.data)
    }
}

class DeletePhotoUseCase @Inject constructor(private val repository: DesignRepository) {
    suspend operator fun invoke(houseId: String, photoId: String) =
        repository.deletePhoto(houseId, photoId)
}
