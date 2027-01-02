package dev.bastion.app.timeline

import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.TenantFile
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.timeline.TimelineType
import dev.bastion.app.domain.timeline.buildTimeline
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val today = LocalDate.of(2027, 1, 2)

    @Test
    fun recordsAreOrderedNewestFirst() {
        val tenant = Tenant("t", "Ana", LocalDate.of(2024, 2, 1), LocalDate.of(2026, 3, 31))
        val events = listOf(EventKind.REPAIR, EventKind.CONTACT, EventKind.NOTE).map {
            TenantEvent("e", "t", LocalDate.of(2025, 5, 1), it, item = "Tap", fixed = false)
        }
        val files = listOf(Phase.BEFORE, Phase.AFTER, Phase.CONTRACT)
            .map { TenantFile("f", "t", it, "a.jpg") }
        val work = CondoWork("w", "Roof", 2028, false, BigDecimal("1000"), BigDecimal("10"))

        val found = buildTimeline(today, condoWorks = listOf(work), tenants = listOf(tenant),
            events = events, files = files)

        assertEquals(
            listOf(TimelineType.CONDO_WORK, TimelineType.MOVED_OUT, TimelineType.PHOTOS_AFTER,
                TimelineType.REPAIR, TimelineType.MOVED_IN, TimelineType.PHOTOS_BEFORE),
            found.map { it.type },
        )
        assertTrue(found[0].planned)
        assertFalse(found[0].monthKnown)
        assertEquals(BigDecimal("100.00"), found[0].amount)
        assertTrue(found[3].openRepair)
    }
}
