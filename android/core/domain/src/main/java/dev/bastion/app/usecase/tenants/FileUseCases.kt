package dev.bastion.app.usecase.tenants

import javax.inject.Inject
import dev.bastion.app.data.Repository
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.TenantFile

class GetTenantFilesUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, tenantId: String): List<TenantFile> =
        repository.files(houseId).filter { it.tenantId == tenantId }
}

class AddTenantFileUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(
        houseId: String, tenantId: String, phase: Phase, name: String, data: ByteArray,
    ) = repository.addFile(houseId, tenantId, phase, name, data)
}

/** A short-lived address of the file, or null when there is none to open (demo). */
class GetTenantFileUrlUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, fileId: String): String? =
        repository.fileUrl(houseId, fileId)
}

class DeleteTenantFileUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, fileId: String) =
        repository.deleteFile(houseId, fileId)
}
