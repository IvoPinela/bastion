package dev.bastion.app.ui.home

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.WidgetFigure
import dev.bastion.app.domain.finance.spending
import dev.bastion.app.usecase.AddSpendingUseCase
import dev.bastion.feature.home.R
import java.math.BigDecimal
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class QuickExpenseViewModel @Inject constructor(
    private val addSpending: AddSpendingUseCase,
) : ViewModel() {
    private var saving = false

    /**
     * [done] gets the spending of the month after saving (null if not known), whether
     * the server already has the expense, or why it failed.
     */
    fun save(amount: BigDecimal, what: String, category: String,
             done: (BigDecimal?, Boolean, String?) -> Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                val saved = addSpending(amount, what, category)
                val spent = saved.budget?.let { budget ->
                    spending(budget, YearMonth.now().toString())
                        .fold(BigDecimal.ZERO) { sum, row -> sum + row.second }
                }
                done(spent, saved.sent, null)
            } catch (e: RepositoryException) {
                done(null, false, e.message.orEmpty())
            } finally {
                saving = false
            }
        }
    }
}

/** The expense dialog on its own, over whatever screen is open (the widget's button). */
@Composable
fun QuickExpense(sessionKey: Int, onSaved: () -> Unit, onClose: () -> Unit) {
    val model = hiltViewModel<QuickExpenseViewModel>(key = "quick-$sessionKey")
    val context = LocalContext.current.applicationContext
    ExpenseDialog(onClose = onClose) { amount, what, category ->
        model.save(amount, what, category) { spent, sent, error ->
            if (error == null) {
                spent?.let { WidgetFigure(context).save(it) }
                val done = if (sent) R.string.home_expense_saved else R.string.home_expense_pending
                Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
                onSaved()
                onClose()
            } else {
                // The dialog stays, with what was typed.
                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            }
        }
    }
}
