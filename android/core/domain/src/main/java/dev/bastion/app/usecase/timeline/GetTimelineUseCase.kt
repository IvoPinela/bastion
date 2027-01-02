package dev.bastion.app.usecase.timeline

import dev.bastion.app.data.Repository
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.data.property.PropertyRepository
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.timeline.TimelineEntry
import dev.bastion.app.domain.timeline.buildTimeline
import java.time.LocalDate
import javax.inject.Inject

/** Everything that happened to one house, newest first. Reads only. */
class GetTimelineUseCase @Inject constructor(
    private val tenants: Repository,
    private val works: WorksRepository,
    private val property: PropertyRepository,
    private val finance: HouseFinanceRepository,
) {
    suspend operator fun invoke(
        house: House, today: LocalDate = LocalDate.now(),
    ): List<TimelineEntry> {
        // The invented works are made the first time the house is asked for.
        if (works.isDemo) works.house(house)
        return buildTimeline(
            today,
            expenses = works.expenses(house.id),
            payments = property.property(house.id).payments,
            loanChanges = property.loanChanges(house.id),
            condoWorks = finance.condoWorks(house.id),
            tenants = tenants.tenants(house.id),
            events = tenants.events(house.id),
            files = tenants.files(house.id),
        )
    }
}
