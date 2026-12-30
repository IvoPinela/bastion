package dev.bastion.app

import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.gaps
import dev.bastion.app.domain.result
import dev.bastion.app.domain.tenantOn
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RulesTest {
    private fun day(month: Int, day: Int) = LocalDate.of(2025, month, day)
    private val tenants = listOf(
        Tenant("a", "A", day(1, 1), day(3, 31), rent = "800".toBigDecimal()),
        Tenant("b", "B", day(4, 11), day(6, 30)),
    )

    @Test fun breaksAndWhoWasThere() {
        val today = day(7, 5)
        assertEquals(listOf(10, 5), gaps(tenants, today).map { it.days })
        assertEquals("B", tenantOn(tenants, day(4, 11), today)?.name)
        assertNull(tenantOn(tenants, day(4, 1), today))
    }

    @Test fun monthsAndRentCollected() {
        val r = result(tenants[0], day(7, 5))
        assertEquals(3, r.months)
        assertEquals("2400".toBigDecimal(), r.collected)
    }
}
