package dev.bastion.app.usecase.works

import javax.inject.Inject
import dev.bastion.app.data.offline.ExpenseSubmitter
import dev.bastion.app.domain.offline.PendingWorks
import dev.bastion.app.domain.works.NewExpense
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Saves the expense with its files, or nothing. Without a connection it is kept on the
 * phone and sent later: then the answer is false.
 */
class AddExpenseUseCase @Inject constructor(private val submit: ExpenseSubmitter) {
    // Not cancellable: leaving the screen must not leave half an expense behind.
    suspend operator fun invoke(houseId: String, expense: NewExpense): Boolean =
        withContext(NonCancellable) {
            checkFiles(expense)
            submit(
                PendingWorks(
                    UUID.randomUUID().toString(), System.currentTimeMillis(), houseId, expense,
                ),
            )
        }
}
