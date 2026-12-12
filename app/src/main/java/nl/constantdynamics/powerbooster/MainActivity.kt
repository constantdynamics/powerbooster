package nl.constantdynamics.powerbooster

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.data.Style
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.ui.ExerciseRequest
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.checkin.CheckInScreen
import nl.constantdynamics.powerbooster.ui.exercise.ExerciseScreen
import nl.constantdynamics.powerbooster.ui.home.HomeScreen
import nl.constantdynamics.powerbooster.ui.plan.PlanScreen
import nl.constantdynamics.powerbooster.ui.settings.Onboarding
import nl.constantdynamics.powerbooster.ui.settings.SettingsScreen
import nl.constantdynamics.powerbooster.ui.theme.Pb
import nl.constantdynamics.powerbooster.ui.theme.PowerBoosterTheme

class MainActivity : ComponentActivity() {
    companion object { const val EXTRA_MOMENT = "moment" }

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) takeMoment(intent)
        setContent {
            val prefs by vm.prefs.collectAsState()
            PowerBoosterTheme(prefs?.style ?: Style.SUNRISE, prefs?.mode ?: Mode.SYSTEM) {
                Box(Modifier.fillMaxSize().background(Pb.colors.bg)) {
                    prefs?.let { AppRoot(vm, it) }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.tick()
                while (true) {
                    vm.tabletSyncSoon()
                    delay(60_000)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeMoment(intent)
        vm.tick()
    }

    /** A tap on a reminder: its moment opens (an exercise with its film), once. */
    private fun takeMoment(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_MOMENT) ?: return
        intent.removeExtra(EXTRA_MOMENT)
        vm.openMoment.value = id
    }
}

private enum class Tab { TODAY, PLAN }

@Composable
fun AppRoot(vm: MainViewModel, prefs: AppPrefs) {
    if (!prefs.onboardingDone) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) { Onboarding(vm) }
        return
    }
    val today by vm.today.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var exercise by remember { mutableStateOf<ExerciseRequest?>(null) }
    // The full check-in only opens when asked for; the morning question itself is one tap on Vandaag or in the
    // notification.
    var checkIn by remember { mutableStateOf(false) }
    val plan = today?.plan

    // From a reminder: a movement moment with an exercise opens that exercise.
    val openMoment by vm.openMoment.collectAsState()
    LaunchedEffect(openMoment, plan != null) {
        val id = openMoment ?: return@LaunchedEffect
        val p = plan ?: return@LaunchedEffect
        vm.openMoment.value = null
        val m = p.moment(id) ?: return@LaunchedEffect
        val ex = m.exerciseId
        if (m.isOpen && m.kind == Kind.MOVEMENT && ex != null && vm.library[ex] != null) {
            settings = false
            checkIn = false
            exercise = ExerciseRequest(ex, momentId = id)
        }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            val undo = msg.undoMomentId
            val r = snackbar.showSnackbar(msg.text, actionLabel = if (undo != null) vm.texts.s(R.string.home_undo) else null, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed && undo != null) vm.undoDone(undo)
        }
    }

    when {
        exercise != null -> {
            BackHandler { exercise = null }
            Box(Modifier.fillMaxSize().safeDrawingPadding()) { ExerciseScreen(vm, exercise!!) { exercise = null } }
            return
        }
        settings -> {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) { SettingsScreen(vm) { settings = false } }
            SnackbarHost(snackbar)
            return
        }
        checkIn && plan != null -> {
            BackHandler { checkIn = false }
            Box(Modifier.fillMaxSize().safeDrawingPadding()) { CheckInScreen(vm) { checkIn = false } }
            return
        }
    }

    val c = Pb.colors
    Scaffold(
        containerColor = c.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = c.nav) {
                val colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = c.onAcc, selectedTextColor = c.ink, indicatorColor = c.acc,
                    unselectedIconColor = c.muted, unselectedTextColor = c.muted,
                )
                NavigationBarItem(tab == Tab.TODAY, { tab = Tab.TODAY }, { Icon(Ph.sun, null) }, label = { Text(stringResource(R.string.nav_today)) }, colors = colors)
                NavigationBarItem(tab == Tab.PLAN, { tab = Tab.PLAN }, { Icon(Ph.calendarDots, null) }, label = { Text(stringResource(R.string.nav_plan)) }, colors = colors)
                NavigationBarItem(false, { settings = true }, { Icon(Ph.gearSix, null) }, label = { Text(stringResource(R.string.nav_settings)) }, colors = colors)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.TODAY -> HomeScreen(vm, onExercise = { exercise = it }, onCheckIn = { checkIn = true }, onSettings = { settings = true })
                Tab.PLAN -> {
                    BackHandler { tab = Tab.TODAY }
                    PlanScreen(vm, onExercise = { exercise = it }, onCheckIn = { checkIn = true })
                }
            }
        }
    }
}
