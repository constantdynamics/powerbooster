package nl.constantdynamics.powerbooster

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import nl.constantdynamics.powerbooster.data.AppDb
import nl.constantdynamics.powerbooster.data.Repository
import nl.constantdynamics.powerbooster.data.Store
import nl.constantdynamics.powerbooster.notify.Notifier
import nl.constantdynamics.powerbooster.notify.Scheduler
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.tablet.TabletSync
import nl.constantdynamics.powerbooster.widget.PowerWidget

class PowerBoosterApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifier.createChannels(this)
        runCatching { Scheduler.ensurePeriodicRefresh(this) }
    }
}

/** The app's shared objects. One per process. */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store = Store(context)
    val db: AppDb = AppDb.open(context)
    val library: ExerciseLibrary by lazy { ExerciseLibrary.bundled() }
    val repo: Repository by lazy { Repository(store, db, library).also { r -> wire(r) } }
    /** The link with Tep on the tablet (docs/TEP.md). */
    val tablet = TabletSync(context, scope, { repo }, { library })

    private fun wire(r: Repository) {
        r.afterChange = { plan ->
            // Reminders and widget always follow the stored plan.
            scope.launch { Scheduler.schedule(context, plan, r.settingsNow(), r.prefsNow()) }
            scope.launch { runCatching { PowerWidget.refresh(context) } }
            tablet.requestSoon()
            // The morning question goes once the day has started, wherever that happened: app, tablet or by itself.
            if (plan.checkedIn) runCatching { Notifier.cancelMorning(context) }
            // So does a reminder for what was ticked off or moved, for example on Tep.
            runCatching { Notifier.dropClosed(context, plan) }
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as PowerBoosterApp).container
