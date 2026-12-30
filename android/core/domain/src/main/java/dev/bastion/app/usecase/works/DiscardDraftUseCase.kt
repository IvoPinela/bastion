package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.WorksRepository

class DiscardDraftUseCase(private val repository: WorksRepository) {
    operator fun invoke(formId: String) = repository.deleteDraft(formId)
}
