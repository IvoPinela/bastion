package dev.bastion.app.domain

import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.CATEGORIES
import dev.bastion.app.domain.finance.billSpent
import dev.bastion.app.domain.finance.limitOf
import dev.bastion.app.domain.finance.spending
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth

/** What the owner can turn on and off. [wire] is the name it is kept under. */
enum class NotifyKind(val wire: String) {
    RENT("rent"), IMI("imi"), INSURANCE("insurance"), LIMITS("limits"),
    DEADLINES("deadlines"), NETWORK("network"), HOMES("homes"), STATEMENTS("statements"),
}

private const val SOON_DAYS = 7L
private const val INSURANCE_DAYS = 30L
private val NEARLY = BigDecimal("0.8")
private val INSURANCE = Regex("""\b(insurance|seguro)""")

/** An insurance with an end date, or a reminder the owner named after one. */
fun notifyKind(alert: DueAlert): NotifyKind = when (alert.kind) {
    "rent" -> NotifyKind.RENT
    "imi" -> NotifyKind.IMI
    "insurance" -> NotifyKind.INSURANCE
    "reminder" -> {
        val words = Normalizer.normalize(alert.subject, Normalizer.Form.NFD).lowercase()
        if (INSURANCE.containsMatchIn(words)) NotifyKind.INSURANCE else NotifyKind.DEADLINES
    }
    else -> NotifyKind.DEADLINES
}

/** Insurance is told earlier, to leave time to renew it or change company. */
fun dueSoon(alert: DueAlert, today: LocalDate): Boolean = alert.due <=
    today.plusDays(if (notifyKind(alert) == NotifyKind.INSURANCE) INSURANCE_DAYS else SOON_DAYS)

/** A limit or allowance of which [percent] is gone. */
data class NearLimit(val category: String, val percent: Int)

fun nearlySpent(budget: Budget, month: YearMonth): List<NearLimit> {
    val stamp = month.toString()
    val byCategory = spending(budget, stamp).toMap()
    return budget.limits.map { it.category }.distinct().mapNotNull { category ->
        val limit = limitOf(budget, category)?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
        val spent = if (category in CATEGORIES) byCategory[category] ?: BigDecimal.ZERO
        else billSpent(budget, stamp, category)
        if (spent < limit * NEARLY) return@mapNotNull null
        NearLimit(category, (spent * BigDecimal(100)).divide(limit, 0, RoundingMode.DOWN).toInt())
    }
}

/** Something that could be told; [key] is the same for as long as it is the same news. */
data class Candidate(val key: String, val kind: NotifyKind)

data class Told(val show: Set<String>, val remember: Set<String>)

/**
 * Each key is shown once. A kind that is off is not counted as told. Keys under [unread]
 * belong to what could not be (or was not) read this time, so they are kept as they were.
 */
fun decide(
    candidates: List<Candidate>,
    seen: Set<String>,
    on: Set<NotifyKind>,
    unread: Collection<String> = emptyList(),
): Told {
    val show = candidates.filter { it.kind in on && it.key !in seen }.map { it.key }.toSet()
    val current = candidates.map { it.key }.filter { it in seen || it in show }
    val kept = seen.filter { key -> unread.any(key::startsWith) }
    return Told(show, current.toSet() + kept)
}
