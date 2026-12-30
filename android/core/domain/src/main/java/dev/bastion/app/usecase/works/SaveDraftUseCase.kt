package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.ExpenseForm

class SaveDraftUseCase(private val repository: WorksRepository) {
    operator fun invoke(form: ExpenseForm) = repository.saveDraft(form)
}
