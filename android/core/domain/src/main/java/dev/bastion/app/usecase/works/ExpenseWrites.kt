package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.works.BadFileException
import dev.bastion.app.domain.works.NewExpense
import dev.bastion.app.domain.works.isUploadable

/** Refuses a file the server would refuse, before anything is written. */
internal fun checkFiles(expense: NewExpense) {
    expense.files.firstOrNull { !isUploadable(it.name, it.data.size) }
        ?.let { throw BadFileException(it.name) }
}

/** Creates the materials typed by name and puts their ids on the lines. */
internal suspend fun WorksRepository.withMaterials(houseId: String, expense: NewExpense): NewExpense =
    expense.copy(
        lines = expense.lines.map { line ->
            val name = line.newMaterial ?: return@map line
            line.copy(materialId = createMaterial(houseId, name).id, newMaterial = null)
        },
    )
