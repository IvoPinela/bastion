package dev.bastion.app.data.offline

import dev.bastion.app.domain.offline.PendingExpense

/** How the screens save a new expense. Without an [owner] nothing is queued. */
class ExpenseSubmitter(
    private val sender: ExpenseSender,
    private val outbox: Outbox? = null,
    private val owner: String? = null,
) {
    /** True when the server has it, false when it waits on the phone for a connection. */
    suspend operator fun invoke(item: PendingExpense): Boolean {
        if (outbox == null || owner == null) {
            sender.send(item, allOrNothing = true)
            return true
        }
        return outbox.submit(owner, item, sender)
    }
}
