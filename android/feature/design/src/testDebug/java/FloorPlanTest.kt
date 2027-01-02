package dev.bastion.app.ui.design

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.design.DemoDesignRepository
import dev.bastion.app.domain.House
import dev.bastion.feature.design.R
import dev.bastion.testing.SeededViewModels
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PORTRAIT = "w360dp-h800dp-port-xhdpi"
private const val LANDSCAPE = "w800dp-h360dp-land-xhdpi"

/** The drawing must stay large: it once was tiny on a screen wider than tall. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloorPlanTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show() {
        val session = AppSession()
        val house = House("demo-house", "Demo")
        val owner = SeededViewModels()
        owner.seed("design-${session.hashCode()}-${house.id}") {
            DesignViewModel(
                compose.activity.applicationContext,
                DesignActions(DemoDesignRepository()),
                house.id,
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                DesignScreen(session, house, onBack = {})
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(PLAN_TAG).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun plan(): DpRect = compose.onNodeWithTag(PLAN_TAG).getUnclippedBoundsInRoot()

    private fun button(id: Int) = compose.onNodeWithText(text(id))

    private fun checkPortrait() {
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val drawing = plan()
        compose.onNodeWithTag(PLAN_TAG).assertIsDisplayed()
        assertTrue("narrow: $drawing", drawing.width > screen.width * 0.8f)
        assertTrue("short: $drawing", drawing.height > screen.height * 0.25f)
    }

    private fun checkLandscape() {
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val drawing = plan()
        compose.onNodeWithTag(PLAN_TAG).assertIsDisplayed()
        assertTrue("narrow: $drawing", drawing.width > screen.width * 0.3f)
        assertTrue("short: $drawing", drawing.height > screen.height * 0.5f)
    }

    private fun turn3d() {
        button(R.string.design_show_3d).performScrollTo().performClick()
        compose.waitForIdle()
        button(R.string.design_show_flat).assertExists()
    }

    @Test @Config(qualifiers = PORTRAIT)
    fun portraitPutsTheButtonsUnderALargePlan() {
        show()
        checkPortrait()
        val below = button(R.string.design_show_3d).getUnclippedBoundsInRoot()
        assertTrue(below.top >= plan().bottom)
        turn3d()
        checkPortrait()
    }

    @Test @Config(qualifiers = LANDSCAPE)
    fun landscapePutsTheButtonsBesideALargePlan() {
        show()
        checkLandscape()
        val beside = button(R.string.design_show_3d).getUnclippedBoundsInRoot()
        assertTrue(beside.left >= plan().right)
        turn3d()
        checkLandscape()
    }
}
