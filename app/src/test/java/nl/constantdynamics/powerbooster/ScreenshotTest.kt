package nl.constantdynamics.powerbooster

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.graphics.Canvas
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.data.Style
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.ui.ExerciseRequest
import nl.constantdynamics.powerbooster.ui.checkin.CheckInScreen
import nl.constantdynamics.powerbooster.ui.exercise.ExerciseScreen
import nl.constantdynamics.powerbooster.ui.home.HomeScreen
import nl.constantdynamics.powerbooster.ui.plan.PlanScreen
import nl.constantdynamics.powerbooster.ui.settings.SettingsScreen
import nl.constantdynamics.powerbooster.ui.theme.Pb
import nl.constantdynamics.powerbooster.ui.theme.PowerBoosterTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the main screens to PNG files in build/screenshots, to look at the layout without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1500dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dir = File(System.getProperty("robolectric.screenshots.dir") ?: "build/screenshots").apply { mkdirs() }

    @org.junit.Before
    fun onlyWhenAsked() {
        // ./gradlew :app:testDebugUnitTest -Pscreenshots=true --tests '*ScreenshotTest*'
        org.junit.Assume.assumeTrue(System.getProperty("pb.screenshots") == "true")
    }

    private fun prepare(h: Int, m: Int, checkedIn: Boolean = true, done: List<String> = emptyList()): MainViewModel {
        AppClock.source = { at(h, m) }
        runBlocking {
            val c = app.container
            c.store.saveSettings(Settings())
            c.store.updatePrefs { AppPrefs(onboardingDone = true, safetySeen = true, updateCheck = false) }
            c.repo.ensureToday()
            c.repo.update { p, now ->
                var q = if (checkedIn) Planner.checkIn(p, null) else p
                done.forEach { id -> q.moment(id)?.time?.let { t -> q = Planner.markDone(q, id, t.plusMinutes(2)) } }
                Planner.rebalance(q, now)
            }
        }
        return MainViewModel(app)
    }

    private fun waitFor(cond: () -> Boolean) {
        repeat(300) { rule.waitForIdle(); if (cond()) return; Thread.sleep(10) }
    }

    private fun save(name: String) {
        rule.waitForIdle()
        // Drawn by hand: captureToImage waits on a clock that Robolectric holds still.
        val v = rule.activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val style = mutableStateOf(Style.SUNRISE)
    private val mode = mutableStateOf(Mode.LIGHT)

    private fun frame(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent {
        val s by style
        val md by mode
        PowerBoosterTheme(s, md) { Box(Modifier.fillMaxSize().background(Pb.colors.bg)) { content() } }
    }

    @Test
    fun home() {
        val vm = prepare(10, 12, done = listOf("water-wake", "coffee-1", "move-1"))
        frame { val p by vm.prefs.collectAsState(); if (p != null) HomeScreen(vm, {}, {}, {}) }
        waitFor { rule.onAllNodesWithText("VOLGEND MOMENT").fetchSemanticsNodes().isNotEmpty() }
        save("home-sunrise")
        style.value = Style.CITRUS; save("home-citrus")
        style.value = Style.GLOW; mode.value = Mode.DARK; save("home-glow-dark")
        style.value = Style.SUNRISE; save("home-sunrise-dark")
    }

    @Test
    fun planMorning() {
        val vm = prepare(7, 40, done = listOf("water-wake"))
        frame { PlanScreen(vm, onExercise = {}) }
        waitFor { rule.onAllNodesWithText("Wakker 07:00").fetchSemanticsNodes().isNotEmpty() }
        save("plan-morning")
    }

    @Test
    fun plan() {
        val vm = prepare(10, 12, done = listOf("water-wake", "coffee-1"))
        frame { PlanScreen(vm, onExercise = {}) }
        waitFor { rule.onAllNodesWithText("Dagplan").fetchSemanticsNodes().isNotEmpty() }
        save("plan")
    }

    @Test
    fun checkIn() {
        val vm = prepare(7, 20, checkedIn = false)
        frame { CheckInScreen(vm) {} }
        waitFor { rule.onAllNodesWithText("Hoi, lekker geslapen?").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Slecht geslapen").performClick()
        save("checkin-1")
        rule.onNodeWithText("Volgende").performClick()
        waitFor { rule.onAllNodesWithText("Start mijn dag", substring = true).fetchSemanticsNodes().isNotEmpty() }
        save("checkin-2")
    }

    @Test
    fun morning() {
        val vm = prepare(6, 50, checkedIn = false)
        frame { val p by vm.prefs.collectAsState(); if (p != null) HomeScreen(vm, {}, {}, {}) }
        waitFor { rule.onAllNodesWithText("Hoe heb je geslapen?").fetchSemanticsNodes().isNotEmpty() }
        save("home-morning")
    }

    /** The morning notification's own layouts, drawn on a plain card: an impression, not the real notification shade. */
    @Test
    fun morningNotification() {
        prepare(6, 50, checkedIn = false)
        frame {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFE9E4DE)).padding(12.dp)) {
                for (layout in listOf(R.layout.notif_sleep_small, R.layout.notif_sleep_pop, R.layout.notif_sleep_big)) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            android.widget.FrameLayout(ctx).apply {
                                setBackgroundColor(android.graphics.Color.WHITE)
                                setPadding(48, 32, 48, 32)
                                addView(android.widget.RemoteViews(ctx.packageName, layout).apply(ctx, this))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                }
            }
        }
        rule.waitForIdle()
        save("notification-morning")
    }

    @Test
    fun settings() {
        val vm = prepare(10, 12)
        frame { SettingsScreen(vm) {} }
        waitFor { rule.onAllNodesWithText("Instellingen").fetchSemanticsNodes().isNotEmpty() }
        save("settings")
    }

    @Test
    fun exercise() {
        val vm = prepare(10, 12)
        val m = vm.today.value?.plan?.moments?.first { it.exerciseId != null } ?: app.container.repo.today.value!!.plan.moments.first { it.exerciseId != null }
        frame { ExerciseScreen(vm, ExerciseRequest(m.exerciseId!!, momentId = m.id)) {} }
        waitFor { rule.onAllNodesWithText("Gedaan").fetchSemanticsNodes().isNotEmpty() }
        save("exercise")
    }
}
