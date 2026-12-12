package nl.constantdynamics.powerbooster

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.data.Style
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.settings.TargetsEditor
import nl.constantdynamics.powerbooster.ui.theme.PowerBoosterTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime
import kotlin.test.assertTrue

/** Real text measuring, on a narrow phone with larger letters. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi", fontScale = 1.3f)
class TimeFieldTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun aTimeWithALongNoteKeepsItsLabelAndTime() {
        // "Naar buiten vanaf" with its explanation: the label stays on one line and the time stays on screen to tap.
        val t = Texts(app.resources, app.container.library)
        val s = Settings().copy(outdoorFrom = mapOf(DayType.PAPA to LocalTime.of(14, 0)))
        rule.setContent {
            PowerBoosterTheme(Style.SUNRISE, Mode.DARK) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) { TargetsEditor(s, t) {} }
            }
        }
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val label = rule.onNodeWithText("Naar buiten vanaf", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val time = rule.onNodeWithText("14:00", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(label.right - label.left > 100.dp && label.bottom - label.top < 40.dp, "label on one line: $label")
        assertTrue(time.right - time.left > 50.dp && time.right <= root.right, "time on screen: $time")
        rule.onNodeWithText("Naar buiten vanaf", substring = true).performScrollTo().performClick()
        rule.onNodeWithText("Oké").assertExists()
    }
}
