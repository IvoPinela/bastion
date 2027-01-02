package dev.bastion.app.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.DemoAgendaRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.offline.ExpenseSubmitter
import dev.bastion.app.data.offline.budgetRepository
import dev.bastion.app.data.offline.expenseSender
import dev.bastion.app.data.security.securityRepository
import dev.bastion.app.domain.House
import dev.bastion.app.usecase.AddSpendingUseCase
import dev.bastion.app.usecase.BackupUseCase
import dev.bastion.app.usecase.GetDueAlertsUseCase
import dev.bastion.app.usecase.GetHousesUseCase
import dev.bastion.app.usecase.GetSummaryUseCase
import dev.bastion.app.usecase.finance.LoadMoneyUseCase
import dev.bastion.app.usecase.security.GetNetworkUseCase
import dev.bastion.feature.home.R
import dev.bastion.testing.SeededViewModels
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val session = AppSession()
    private var opened: Area? = null

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show() {
        val owner = SeededViewModels()
        val agenda = DemoAgendaRepository()
        owner.seed("home-1") {
            HomeViewModel(
                GetHousesUseCase(session.tenants),
                BackupUseCase(agenda),
                GetSummaryUseCase(
                    LoadMoneyUseCase(session.budgetRepository(), DemoHouseFinanceRepository()),
                    GetDueAlertsUseCase(agenda),
                    GetNetworkUseCase(session.securityRepository()),
                ),
                AddSpendingUseCase(
                    ExpenseSubmitter(session.expenseSender()), session.budgetRepository(),
                ),
            )
        }
        compose.setContent {
            var house by remember { mutableStateOf<House?>(null) }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                HomeScreen(1, house, { house = it }, { opened = it }, {})
            }
        }
        compose.waitForIdle()
    }

    private fun scrollTo(label: String) =
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(label, substring = true))

    @Test fun showsTheHouseAndEveryArea() {
        show()
        val house = runBlocking { session.tenants.houses() }.first()
        compose.onNodeWithText(house.name).assertIsDisplayed()
        Area.entries.forEach {
            scrollTo(text(it.title))
            compose.onNodeWithText(text(it.title)).assertIsDisplayed()
        }
    }

    @Test fun anAreaOpens() {
        show()
        scrollTo(text(Area.DESIGN.title))
        compose.onNodeWithText(text(Area.DESIGN.title)).performClick()
        assertEquals(Area.DESIGN, opened)
    }

    // Under Robolectric a text field in a dialog never lets Compose go idle on a
    // screen as narrow as a phone.
    @Test @Config(qualifiers = "w800dp-h1600dp-mdpi")
    fun theSummaryOpensTheQuickExpense() {
        show()
        scrollTo(text(R.string.home_add_expense))
        compose.onNodeWithText(text(R.string.home_add_expense), substring = true).performClick()
        compose.onNodeWithText(text(R.string.home_amount)).assertIsDisplayed()
    }
}
