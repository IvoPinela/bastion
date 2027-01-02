package dev.bastion.app.ui.works

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bastion.app.data.offline.ExpenseSender
import dev.bastion.app.data.offline.ExpenseSubmitter
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.data.property.DemoPropertyRepository
import dev.bastion.app.data.works.DemoInvoiceReader
import dev.bastion.app.data.works.DemoWorksRepository
import dev.bastion.app.data.works.WorksRepository
import dev.bastion.app.domain.House
import dev.bastion.app.domain.works.Field
import dev.bastion.app.domain.works.FieldKey
import dev.bastion.app.usecase.property.AddCostUseCase
import dev.bastion.app.usecase.property.LookupPostalCodeUseCase
import dev.bastion.app.usecase.property.SaveProfileUseCase
import dev.bastion.app.usecase.works.*
import dev.bastion.feature.works.R
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/*
 * Under Robolectric a text field in a dialog never lets Compose go idle on a screen as
 * narrow as a phone, so the tests that open one use a large screen.
 */
private const val DIALOG_SCREEN = "w800dp-h1600dp-mdpi"

/** The dialog for a new house and the form of a new expense. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorksFormsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val house = House("demo-house", "Demo")
    private val created = mutableListOf<Pair<String, BigDecimal>>()
    private val demo = DemoWorksRepository()
    private val repository = object : WorksRepository by demo {
        override suspend fun createHouse(name: String, budget: BigDecimal): String {
            created += name to budget
            return ""
        }
    }

    private fun text(id: Int) = compose.activity.getString(id)

    private fun model(): WorksViewModel {
        val property = DemoPropertyRepository()
        val submit = ExpenseSubmitter(ExpenseSender(repository, DemoBudgetRepository()))
        return WorksViewModel(
            repository, GetWorksUseCase(repository), CreateHouseUseCase(repository),
            SaveProfileUseCase(property), AddCostUseCase(property),
            LookupPostalCodeUseCase(property), UpdateHouseUseCase(repository),
            AddRoomUseCase(repository), EditRoomUseCase(repository),
            DeleteRoomUseCase(repository), FilterExpensesUseCase(),
            AddExpenseUseCase(submit), EditExpenseUseCase(repository),
            DeleteExpenseUseCase(repository), GetAttachmentUrlUseCase(repository),
            SaveDraftUseCase(repository), DiscardDraftUseCase(repository),
            ReadInvoiceUseCase(DemoInvoiceReader()), house,
        )
    }

    private fun show(content: @Composable (WorksViewModel, WorksState) -> Unit): WorksViewModel {
        val model = model()
        compose.setContent {
            val state by model.state.collectAsStateWithLifecycle()
            content(model, state)
        }
        compose.waitForIdle()
        return model
    }

    private fun newHouse() = show { model, state ->
        if (state.dialog != null) NewHouseDialog(model, state, null)
    }.also {
        compose.runOnUiThread { it.ask(Dialog.HouseEdit(create = true)) }
        compose.waitForIdle()
    }

    private fun newExpense() = show { model, state ->
        val works = state.works
        val form = state.form
        if (works != null && form != null) {
            ExpenseFormScreen(model, state, works, form, SnackbarHostState())
        }
    }.also {
        compose.runOnUiThread { it.addNew() }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = DIALOG_SCREEN)
    fun newHouseWithoutANameStaysOpen() {
        val model = newHouse()
        compose.onNodeWithText(text(R.string.works_house_save)).performClick()
        compose.onNodeWithText(text(R.string.works_new_house)).assertIsDisplayed()
        assertTrue(created.isEmpty())
        assertTrue(model.state.value.dialog != null)
    }

    @Test @Config(qualifiers = DIALOG_SCREEN)
    fun newHouseIsSaved() {
        val model = newHouse()
        compose.onNodeWithText(text(R.string.works_house_name)).performTextInput("Test house")
        compose.onNodeWithText(text(R.string.works_house_budget)).performTextInput("1500")
        compose.onNodeWithText(text(R.string.works_house_postal)).assertExists()
        compose.onNodeWithText(text(R.string.works_house_condominium)).performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText(text(R.string.works_house_save)).performClick()
        compose.waitForIdle()
        assertEquals("Test house", created.single().first)
        assertEquals(0, BigDecimal("1500").compareTo(created.single().second))
        assertNull(model.state.value.dialog)
    }

    @Test fun emptyExpenseShowsWhatIsMissing() {
        val model = newExpense()
        compose.onNodeWithText(text(R.string.works_save_expense)).performClick()
        compose.waitForIdle()
        assertTrue(FieldKey(Field.SUPPLIER) in model.state.value.errors)
        compose.onNodeWithText(text(R.string.works_error_supplier), useUnmergedTree = true)
            .assertExists()
        compose.onNodeWithText(text(R.string.works_error_amount), useUnmergedTree = true)
            .assertExists()
    }

    @Test fun filledExpenseIsSaved() {
        val model = newExpense()
        val before = runBlocking { demo.expenses(house.id).size }
        compose.onNodeWithText(text(R.string.works_supplier)).performTextInput("Test supplier")
        compose.onNodeWithText(text(R.string.works_amount)).performScrollTo()
            .performTextInput("12.50")
        compose.onNodeWithText(text(R.string.works_save_expense)).performClick()
        compose.waitForIdle()
        assertNull(model.state.value.form)
        assertEquals(before + 1, runBlocking { demo.expenses(house.id).size })
    }
}
