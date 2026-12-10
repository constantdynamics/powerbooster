package nl.constantdynamics.powerbooster

import android.app.Application
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.data.Style
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.PlanRequest
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Progress
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.plan.Timeline
import nl.constantdynamics.powerbooster.ui.theme.PowerBoosterTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class UiTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun prepare(time: LocalDateTime, checkedIn: Boolean) {
        AppClock.source = { time }
        runBlocking {
            val c = app.container
            c.store.saveSettings(Settings())
            c.store.updatePrefs { AppPrefs(onboardingDone = true, safetySeen = true, updateCheck = false) }
            c.repo.ensureToday()
            if (checkedIn) c.repo.update { p, _ -> Planner.checkIn(p, null) }
        }
    }

    private fun show(vm: MainViewModel) = rule.setContent {
        PowerBoosterTheme(Style.SUNRISE, Mode.LIGHT) {
            val prefs by vm.prefs.collectAsState()
            prefs?.let { AppRoot(vm, it) }
        }
    }

    /** Lets the main thread run (Robolectric pauses it) until [cond] holds. */
    private fun waitFor(cond: () -> Boolean) {
        repeat(400) {
            rule.waitForIdle()
            if (cond()) return
            Thread.sleep(10)
        }
        throw AssertionError("condition not met")
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Before
    fun reset() { AppClock.source = { LocalDateTime.now() } }

    @Test
    fun oneTapOnAFaceStartsTheDay() {
        prepare(at(6, 42), checkedIn = false)
        val vm = MainViewModel(app)
        show(vm)
        waitFor { shows("Hoe heb je geslapen?") }
        rule.onNodeWithContentDescription("Lekker geslapen").performClick()
        waitFor { vm.today.value?.plan?.checkedIn == true }
        val plan = vm.today.value!!.plan
        assertEquals(at(6, 40), plan.anchors.wake, "the tap is the time you got up")
        assertEquals(4, plan.sleepScore)
        waitFor { shows("VOLGEND MOMENT") }
        assertFalse(shows("Hoe heb je geslapen?"))
    }

    @Test
    fun theFullCheckInOnlyOpensWhenAskedFor() {
        prepare(at(7, 20), checkedIn = false)
        val vm = MainViewModel(app)
        show(vm)
        waitFor { shows("Hoe heb je geslapen?") }
        assertFalse(shows("Hoi, lekker geslapen?"), "no check-in screen that has to be clicked away")
        rule.onNodeWithText("Meer invullen").performClick()
        waitFor { shows("Hoi, lekker geslapen?") }
        rule.onNodeWithContentDescription("Slecht geslapen").performClick()
        rule.onNodeWithText("Volgende").performClick()
        waitFor { shows("Start mijn dag") }
        rule.onNodeWithText("Start mijn dag", substring = true).performClick()
        waitFor { vm.today.value?.plan?.checkedIn == true }
        assertEquals(2, vm.today.value!!.plan.sleepScore)
        waitFor { shows("VOLGEND MOMENT") }
    }

    @Test
    fun checkingOffCountsAtOnce() {
        prepare(at(8, 20), checkedIn = true)
        val vm = MainViewModel(app)
        show(vm)
        waitFor { shows("VOLGEND MOMENT") }
        val before = Progress.of(vm.today.value!!.plan).momentsDone
        rule.onAllNodesWithText("Gedaan").onFirst().performClick()
        waitFor { Progress.of(vm.today.value!!.plan).momentsDone == before + 1 }
    }

    @Test
    fun draggingABlockMovesItAndThePlanFollows() {
        val plan: DayPlan = Planner.generate(PlanRequest(at(0).toLocalDate(), Settings(), ZoneId.of("Europe/Amsterdam"), LIB))
        var moved: Pair<String, LocalDateTime>? = null
        val texts = Texts(app.resources, LIB)
        rule.setContent {
            PowerBoosterTheme(Style.SUNRISE, Mode.LIGHT) {
                Timeline(
                    plan = plan, now = null, texts = texts,
                    preview = { id, t -> Planner.move(plan, id, t, null) },
                    onMove = { id, t -> moved = id to t },
                    onTap = {}, onBusyTap = {}, scroll = rememberScrollState(),
                )
            }
        }
        val block = rule.onNode(hasContentDescription("Koffie 1 om 08:30", substring = true))
        block.performTouchInput {
            down(center)
            advanceEventTime(1000)
            repeat(10) { moveBy(Offset(0f, 30f)); advanceEventTime(16) }
            up()
        }
        rule.waitForIdle()
        val m = moved
        assertEquals("coffee-1", m?.first)
        assertTrue(m!!.second > at(8, 30), "moved later: ${m.second}")
        assertEquals(0, m.second.minute % 5, "times snap to 5 minutes")
    }
}
