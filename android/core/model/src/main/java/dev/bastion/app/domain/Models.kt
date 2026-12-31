package dev.bastion.app.domain

import java.math.BigDecimal
import java.time.LocalDate

val ZERO: BigDecimal = BigDecimal.ZERO

data class House(val id: String, val name: String)

data class Tenant(
    val id: String?,
    val name: String,
    val start: LocalDate,
    val end: LocalDate? = null,
    val rent: BigDecimal = ZERO,
    val deposit: BigDecimal = ZERO,
    val depositReturned: BigDecimal = ZERO,
    val monthlyCosts: BigDecimal = ZERO,
    val unpaidMonths: Int = 0,
    val repairs: BigDecimal = ZERO,
    val note: String = "",
    val phone: String = "",
    val email: String = "",
)

data class Person(
    val id: String?,
    val tenantId: String,
    val name: String,
    val birthYear: Int = 0,
    val relation: String = "",
    val phone: String = "",
    val email: String = "",
) {
    fun age(today: LocalDate): Int? = if (birthYear == 0) null else today.year - birthYear
}

/** The wire names are the ones the API expects. */
enum class EventKind(val wire: String) {
    PAYMENT("payment"), REPAIR("repair"), CONTACT("contact"), NOTE("note")
}

enum class Cause(val wire: String) {
    NOT_SAID(""), WEAR("wear"), DAMAGE("damage"), ACCIDENT("accident"),
    BUILDING("building"), OTHER("other")
}

enum class Payer(val wire: String) {
    OWNER("owner"), TENANT("tenant"), DEPOSIT("deposit"), INSURANCE("insurance")
}

data class TenantEvent(
    val id: String?,
    val tenantId: String,
    val happened: LocalDate,
    val kind: EventKind,
    val amount: BigDecimal = ZERO,
    val detail: String = "",
    /** What broke or had to be done. */
    val item: String = "",
    val place: String = "",
    val cause: Cause = Cause.NOT_SAID,
    val paidBy: Payer = Payer.OWNER,
    val fixed: Boolean = true,
) {
    /** A repair paid from the deposit is still a cost: the deposit kept is income. */
    val costsOwner: Boolean
        get() = kind == EventKind.REPAIR && (paidBy == Payer.OWNER || paidBy == Payer.DEPOSIT)
}

enum class Phase(val wire: String) {
    BEFORE("before"), AFTER("after"), DEPOSIT("deposit"), CONTRACT("contract"),
    OTHER("other")
}

data class TenantFile(val id: String, val tenantId: String, val phase: Phase, val name: String)
