package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.ExpenseForm

class SaveDraftUseCase @Inject constructor(private val repository: WorksRepository) {
    operator fun invoke(form: ExpenseForm) = repository.saveDraft(form)
}
