package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.domain.works.Expense
import dev.bastion.app.domain.works.LineKind
import dev.bastion.app.domain.works.filterExpenses

class FilterExpensesUseCase @Inject constructor() {
    operator fun invoke(works: Works, query: String, roomId: String?, kind: LineKind?): List<Expense> =
        filterExpenses(works.expenses, works.rooms, works.materials, query, roomId, kind)
}
