package dev.bastion.app.ui.finance

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.statement.StatementInbox
import dev.bastion.app.data.statement.StatementScheduler
import dev.bastion.app.domain.House
import dev.bastion.app.usecase.finance.*
import dev.bastion.feature.finance.R
import dev.bastion.testing.SeededViewModels
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "My money" and the spending section. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MoneyScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val folder = TemporaryFolder()

    private val house = House("demo-house", "Demo")

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show(openSpending: Boolean = false) {
        val budgets = DemoBudgetRepository()
        val inbox = StatementInbox(folder.root, object : StatementScheduler {
            override fun schedule() = Unit
            override fun cancel() = Unit
        })
        val owner = SeededViewModels()
        owner.seed("finance-money-${house.id}") {
            MoneyViewModel(
                LoadMoneyUseCase(budgets, DemoHouseFinanceRepository()),
                EditMonthUseCase(budgets), UpdateBalancesUseCase(budgets),
                AddCertificateUseCase(budgets), DeleteCertificateUseCase(budgets),
                SetSaveRateUseCase(budgets), ConfirmSalaryUseCase(budgets),
                AddPaymentUseCase(budgets), DeletePaymentUseCase(budgets),
                SimulateGoalUseCase(), SimulateEuriborRiseUseCase(),
                SimulateRoomRentUseCase(), SimulateAmortiseUseCase(),
                SaveInvestmentUseCase(budgets), DeleteInvestmentUseCase(budgets),
                ImportStatementUseCase(budgets), ChangeMovementUseCase(budgets),
                SaveLimitsUseCase(budgets),
                BackgroundStatementUseCase(inbox, SessionManager()),
                house.id,
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                MoneyScreen(house, openSpending)
            }
        }
        compose.waitForIdle()
    }

    @Test fun everySectionOpens() {
        show()
        listOf(
            R.string.finance_section_accounts, R.string.finance_section_invest,
            R.string.finance_section_spending, R.string.finance_section_salary,
            R.string.finance_section_simulate, R.string.finance_section_dates,
            R.string.finance_section_month,
        ).forEach {
            val tab = compose.onNode(hasText(text(it)) and isSelectable())
            tab.performScrollTo().performClick()
            compose.waitForIdle()
            tab.assertIsSelected()
        }
    }

    @Test fun spendingShowsWhereTheMoneyWent() {
        show(openSpending = true)
        compose.onNodeWithText(text(R.string.finance_where_went)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.finance_from_bank)).performScrollTo()
            .assertIsDisplayed()
    }
}
