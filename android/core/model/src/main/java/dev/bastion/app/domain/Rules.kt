package dev.bastion.app.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The same figures as client/logic/tenants.py: change both together. */
data class Result(val months: Int, val collected: BigDecimal, val kept: BigDecimal,
                  val costs: BigDecimal) {
    val profit: BigDecimal get() = collected + kept - costs
}

/** One colour per tenant, telling them apart. None is red, which means empty. */
val TENANT_COLOURS = longArrayOf(
    0xFF2E86DE, 0xFFF39C12, 0xFF8E44AD, 0xFF16A085, 0xFFC2185B, 0xFF6D4C41, 0xFF546E7A,
)

/** Whole months, counting a last part of 15 days or more. */
fun monthsBetween(start: LocalDate, end: LocalDate): Int {
    if (end < start) return 0
    var months = (end.year - start.year) * 12 + end.monthValue - start.monthValue
    var days = end.dayOfMonth - start.dayOfMonth
    if (days < 0) {
        months -= 1
        days += 30
    }
    return maxOf(months + if (days >= 15) 1 else 0, 0)
}

fun result(tenant: Tenant, today: LocalDate, events: List<TenantEvent> = emptyList()): Result {
    val months = monthsBetween(tenant.start, minOf(tenant.end ?: today, today))
    val paid = maxOf(months - tenant.unpaidMonths, 0)
    val kept = if (tenant.end != null) (tenant.deposit - tenant.depositReturned).max(ZERO) else ZERO
    val repairs = events.filter { it.tenantId == tenant.id && it.costsOwner }
        .fold(ZERO) { sum, e -> sum + e.amount }
    val costs = tenant.monthlyCosts * months.toBigDecimal() + tenant.repairs + repairs
    return Result(months, tenant.rent * paid.toBigDecimal(), kept, costs)
}

/** Stable by order of arrival, so a tenant keeps the colour when others come. */
fun colours(tenants: List<Tenant>): Map<String, Long> =
    tenants.sortedWith(compareBy<Tenant>({ it.start }, { it.name }))
        .mapIndexed { i, t -> t.id.orEmpty() to TENANT_COLOURS[i % TENANT_COLOURS.size] }
        .toMap()

/** Who had the home on a day. The newest one wins on a changeover day. */
fun tenantOn(tenants: List<Tenant>, day: LocalDate, today: LocalDate): Tenant? =
    tenants.filter { day >= it.start && day <= (it.end ?: today) }.maxByOrNull { it.start }

data class Gap(val first: LocalDate, val last: LocalDate) {
    val days: Int get() = ChronoUnit.DAYS.between(first, last).toInt() + 1
}

/** Each break, from the first tenant until today. */
fun gaps(tenants: List<Tenant>, today: LocalDate): List<Gap> {
    if (tenants.isEmpty()) return emptyList()
    val found = mutableListOf<Gap>()
    var free = tenants.minOf { it.start }
    for (t in tenants.sortedBy { it.start }) {
        if (t.start > free) found += Gap(free, minOf(t.start.minusDays(1), today))
        free = maxOf(free, (t.end ?: today).plusDays(1))
    }
    if (free <= today) found += Gap(free, today)
    return found.filter { it.first <= it.last }
}
