package dev.bastion.app.data.offline

import dev.bastion.app.data.AppSession
import dev.bastion.app.data.finance.ApiBudgetRepository
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.works.ApiWorksRepository
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.data.works.WorksRepository

/** The repositories of the session, the same for the screens and for sending later. */
fun AppSession.worksRepository(): WorksRepository = keep("works") {
    client?.let { ApiWorksRepository(it) } ?: DemoWorksRepository()
}

fun AppSession.budgetRepository(): BudgetRepository = keep("finance-budget") {
    client?.let { ApiBudgetRepository(it) } ?: DemoBudgetRepository()
}

fun AppSession.expenseSender() = ExpenseSender(worksRepository(), budgetRepository())
