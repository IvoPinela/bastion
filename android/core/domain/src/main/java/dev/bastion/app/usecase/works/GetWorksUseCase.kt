package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.works.Expense
import dev.bastion.app.domain.works.ExpenseForm
import dev.bastion.app.domain.works.Material
import dev.bastion.app.domain.works.Room
import dev.bastion.app.domain.works.Summary
import dev.bastion.app.domain.works.WorksHouse
import dev.bastion.app.domain.works.summarise

/** Everything the works screens show about one house. */
data class Works(
    val house: WorksHouse,
    val rooms: List<Room>,
    val materials: List<Material>,
    /** Newest first. */
    val expenses: List<Expense>,
    val drafts: List<ExpenseForm>,
    val summary: Summary,
)

class GetWorksUseCase @Inject constructor(private val repository: WorksRepository) {
    suspend operator fun invoke(house: House): Works {
        val found = repository.house(house)
        val rooms = repository.rooms(house.id)
        val materials = repository.materials(house.id)
        val expenses = repository.expenses(house.id)
        return Works(
            found, rooms, materials, expenses, repository.drafts(house.id),
            summarise(found.budget, rooms, expenses),
        )
    }
}
