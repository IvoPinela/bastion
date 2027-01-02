package dev.bastion.app.domain.offline

import dev.bastion.app.domain.works.NewExpense
import java.math.BigDecimal
import java.time.LocalDate

/** An expense kept on the phone until the server has it. */
sealed interface PendingExpense {
    /** Made here and sent along, so that the server saves the expense only once. */
    val id: String
    val createdAt: Long
    /** Why the server did not take it; null while it is waiting to be sent. */
    val refused: String?
    /** The expense itself is on the server; only its files were refused. */
    val filesOnly: Boolean

    fun refusedWith(reason: String?, filesOnly: Boolean = false): PendingExpense
}

/** One payment typed on the home screen, for the personal budget. */
data class PendingSpending(
    override val id: String,
    override val createdAt: Long,
    val on: LocalDate,
    val amount: BigDecimal,
    val description: String,
    val category: String,
    override val refused: String? = null,
    override val filesOnly: Boolean = false,
) : PendingExpense {
    override fun refusedWith(reason: String?, filesOnly: Boolean) =
        copy(refused = reason, filesOnly = filesOnly)
}

/** An expense of the works of a house, with its files. */
data class PendingWorks(
    override val id: String,
    override val createdAt: Long,
    val houseId: String,
    val expense: NewExpense,
    override val refused: String? = null,
    override val filesOnly: Boolean = false,
) : PendingExpense {
    override fun refusedWith(reason: String?, filesOnly: Boolean) =
        copy(refused = reason, filesOnly = filesOnly)
}
