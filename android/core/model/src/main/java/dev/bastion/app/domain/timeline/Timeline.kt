package dev.bastion.app.domain.timeline

import dev.bastion.app.domain.EventKind
import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantEvent
import dev.bastion.app.domain.TenantFile
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.property.LoanChange
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.works.Expense
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/*
 * The history of a house, built from records the app already has. The same rules as
 * client/logic/timeline.py: change both together.
 */

/** What the screen filters by, in the order of the chips. */
enum class TimelineKind { WORKS, PAYMENTS, CONDOMINIUM, TENANTS, REPAIRS, PHOTOS }

enum class TimelineType(val kind: TimelineKind) {
    EXPENSE(TimelineKind.WORKS),
    PAYMENT(TimelineKind.PAYMENTS),
    LOAN_CHANGE(TimelineKind.PAYMENTS),
    RENT(TimelineKind.PAYMENTS),
    CONDO_WORK(TimelineKind.CONDOMINIUM),
    MOVED_IN(TimelineKind.TENANTS),
    MOVED_OUT(TimelineKind.TENANTS),
    REPAIR(TimelineKind.REPAIRS),
    PHOTOS_BEFORE(TimelineKind.PHOTOS),
    PHOTOS_AFTER(TimelineKind.PHOTOS),
}

data class TimelineEntry(
    val date: LocalDate,
    val type: TimelineType,
    /** Supplier, payment, work, tenant or thing repaired; empty when there is no name. */
    val subject: String = "",
    val detail: String = "",
    val amount: BigDecimal? = null,
    val tenantId: String? = null,
    /** Not done yet, or a date still to come. */
    val planned: Boolean = false,
    val openRepair: Boolean = false,
    val monthKnown: Boolean = true,
    val dayKnown: Boolean = true,
    val photos: Int = 0,
    val oldRate: BigDecimal? = null,
    val newRate: BigDecimal? = null,
)

private val HUNDRED = BigDecimal(100)

/** Newest first. */
fun buildTimeline(
    today: LocalDate,
    expenses: List<Expense> = emptyList(),
    payments: List<Payment> = emptyList(),
    loanChanges: List<LoanChange> = emptyList(),
    condoWorks: List<CondoWork> = emptyList(),
    tenants: List<Tenant> = emptyList(),
    events: List<TenantEvent> = emptyList(),
    files: List<TenantFile> = emptyList(),
): List<TimelineEntry> {
    val found = mutableListOf<TimelineEntry>()
    expenses.forEach { e ->
        val what = e.lines.map { it.description }.filter { it.isNotEmpty() }.joinToString(", ")
        found += TimelineEntry(e.spentOn, TimelineType.EXPENSE, e.supplier,
            what.ifEmpty { e.note.orEmpty() }, e.total)
    }
    payments.forEach {
        found += TimelineEntry(it.paidOn, TimelineType.PAYMENT, it.description,
            amount = it.amount, planned = it.paidOn > today)
    }
    loanChanges.forEach {
        found += TimelineEntry(it.onDate, TimelineType.LOAN_CHANGE, planned = it.onDate > today,
            oldRate = it.previousRate, newRate = it.annualRate)
    }
    condoWorks.forEach {
        found += TimelineEntry(
            LocalDate.of(it.year, if (it.month == 0) 1 else it.month, 1), TimelineType.CONDO_WORK,
            it.title, amount = (it.totalCost * it.shareRate).divide(HUNDRED, 2, RoundingMode.HALF_EVEN),
            planned = !it.done, monthKnown = it.month != 0, dayKnown = false,
        )
    }
    val named = tenants.mapNotNull { t -> t.id?.let { it to t } }.toMap()
    named.forEach { (id, t) ->
        found += TimelineEntry(t.start, TimelineType.MOVED_IN, t.name,
            amount = t.rent.takeIf { it.signum() != 0 }, tenantId = id, planned = t.start > today)
        t.end?.let {
            found += TimelineEntry(it, TimelineType.MOVED_OUT, t.name, tenantId = id,
                planned = it > today)
        }
    }
    events.forEach { e ->
        val name = named[e.tenantId]?.name ?: return@forEach
        val amount = e.amount.takeIf { it.signum() != 0 }
        if (e.kind == EventKind.PAYMENT) {
            found += TimelineEntry(e.happened, TimelineType.RENT, name, e.detail, amount,
                e.tenantId)
        } else if (e.kind == EventKind.REPAIR) {
            found += TimelineEntry(e.happened, TimelineType.REPAIR, e.item.ifEmpty { name },
                listOf(e.place, e.detail).filter { it.isNotEmpty() }.joinToString(" · "),
                amount, e.tenantId, openRepair = !e.fixed)
        }
    }
    named.forEach { (id, t) ->
        listOf(Phase.BEFORE to TimelineType.PHOTOS_BEFORE, Phase.AFTER to TimelineType.PHOTOS_AFTER)
            .forEach { (phase, type) ->
                val count = files.count { it.tenantId == id && it.phase == phase }
                if (count > 0) {
                    // Files carry no date of their own: before goes with the move in,
                    // after with the move out.
                    val on = if (phase == Phase.AFTER) t.end ?: t.start else t.start
                    found += TimelineEntry(on, type, t.name, tenantId = id, photos = count)
                }
            }
    }
    // Stable: records of the same day keep the order above.
    return found.sortedByDescending { it.date }
}
