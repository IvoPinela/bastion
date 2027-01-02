package dev.bastion.app.timeline

import dev.bastion.app.data.DemoRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.property.DemoPropertyRepository
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.domain.timeline.TimelineKind
import dev.bastion.app.usecase.timeline.GetTimelineUseCase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class GetTimelineUseCaseTest {
    @Test
    fun theDemoHasEveryKindNewestFirst() = runBlocking {
        val tenants = DemoRepository()
        val timeline = GetTimelineUseCase(
            tenants, DemoWorksRepository(), DemoPropertyRepository(), DemoHouseFinanceRepository(),
        )

        val found = timeline(tenants.houses().first())

        assertEquals(TimelineKind.entries.toSet(), found.map { it.type.kind }.toSet())
        assertEquals(found.map { it.date }.sortedDescending(), found.map { it.date })
    }
}
