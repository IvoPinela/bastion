package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository

class DiscardDraftUseCase @Inject constructor(private val repository: WorksRepository) {
    operator fun invoke(formId: String) = repository.deleteDraft(formId)
}
