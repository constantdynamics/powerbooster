package nl.constantdynamics.powerbooster.notify

import nl.constantdynamics.powerbooster.AppClock
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import nl.constantdynamics.powerbooster.container
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.Morning
import nl.constantdynamics.powerbooster.planner.Reminders
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.widget.PowerWidget
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Alarms for reminders, the morning message and moments the widget should change. Only the next one of each is
 * set; when it fires, the next is set from the plan as it is then. Everything is derived from the stored plan, so a
 * reboot, a new time zone or a clock change only needs [schedule] again.
 */
object Scheduler {
    const val ACTION_REMIND = "nl.constantdynamics.powerbooster.REMIND"
    const val ACTION_MORNING = "nl.constantdynamics.powerbooster.MORNING"
    const val ACTION_TICK = "nl.constantdynamics.powerbooster.TICK"
    const val ACTION_TABLET = "nl.constantdynamics.powerbooster.TABLET"
    const val EXTRA_IDS = "ids"
    const val EXTRA_DATE = "date"
    const val EXTRA_AT = "at"
    const val EXTRA_STAGE = "stage"

    private const val RC_REMIND = 1
    private const val RC_MORNING = 2
    private const val RC_TICK = 3
    private const val RC_TABLET = 4

    fun schedule(context: Context, plan: DayPlan, settings: Settings, prefs: AppPrefs, now: LocalDateTime = AppClock.now()) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        cancel(context, am, ACTION_REMIND, RC_REMIND)
        cancel(context, am, ACTION_MORNING, RC_MORNING)
        cancel(context, am, ACTION_TICK, RC_TICK)
        cancel(context, am, ACTION_TABLET, RC_TABLET)
        if (!prefs.onboardingDone) return

        if (prefs.notificationsOn) {
            Reminders.plan(plan, settings.notifyLeadMin, now).firstOrNull { it.at > now }?.let { r ->
                set(context, am, r.at, ACTION_REMIND, RC_REMIND) {
                    putExtra(EXTRA_IDS, r.momentIds.toTypedArray())
                    putExtra(EXTRA_DATE, plan.date.toString())
                    putExtra(EXTRA_AT, r.at.toString())
                }
            }
        }

        if (prefs.morningOn) {
            // "Hoe heb je geslapen?": quietly an hour before the wake time, as a pop-up at the wake time; today's while
            // the day has not started, otherwise tomorrow's.
            val d = plan.date.plusDays(1)
            Morning.next(plan, d.atTime(settings.wake.on(d.dayOfWeek)), now)?.let { (at, stage) ->
                set(context, am, at, ACTION_MORNING, RC_MORNING) {
                    putExtra(EXTRA_DATE, at.toLocalDate().toString())
                    putExtra(EXTRA_STAGE, stage.name)
                }
            }
        }

        // The widget changes when a moment comes close, and when a missed one moves on.
        val lead = settings.notifyLeadMin.toLong()
        val grace = plan.rules.missGraceMin.toLong() + 1
        val tick = plan.moments.filter { it.isOpen && it.time != null }
            .flatMap { listOf(it.time!!.minusMinutes(lead), it.time!!.plusMinutes(grace)) }
            .plus(plan.anchors.bed.plusMinutes(61))
            .filter { it > now }
            .minOrNull()
        if (tick != null) set(context, am, tick, ACTION_TICK, RC_TICK, exact = false) {}

        // With a tablet: while a moment is at hand, keep asking Tep whether it was ticked off there, so the reminder
        // goes soon after a tap on the tablet (see tabletEverySec).
        val atHand = prefs.tablet != null && plan.moments.any {
            it.isOpen && it.time != null && now >= it.time!!.minusMinutes(lead) && now <= it.time!!.plusMinutes(grace)
        }
        if (atHand) {
            val awake = runCatching { context.getSystemService(PowerManager::class.java)?.isInteractive }.getOrNull() == true
            val wifi = runCatching { onWifi(context) }.getOrDefault(false)
            // Screen on: a plain exact alarm (one "while idle" fires at most about once a minute).
            set(context, am, now.plusSeconds(tabletEverySec(awake, wifi)), ACTION_TABLET, RC_TABLET, whileIdle = !awake) {}
        }
    }

    /**
     * How soon to ask Tep again while a moment is at hand (Power Booster 1.4.0): every 10 seconds while the screen is
     * on and the phone is on wifi, every minute while the screen is off (a sleeping phone may wait longer), and every
     * 3 minutes away from wifi, where Tep cannot be reached anyway.
     */
    internal fun tabletEverySec(awake: Boolean, wifi: Boolean): Long = when {
        !wifi -> 180
        awake -> 10
        else -> 60
    }

    private fun onWifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun intent(context: Context, action: String) = Intent(context, AlarmReceiver::class.java).setAction(action)

    private fun cancel(context: Context, am: AlarmManager, action: String, rc: Int) {
        PendingIntent.getBroadcast(context, rc, intent(context, action), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            ?.let { am.cancel(it); it.cancel() }
    }

    private fun set(
        context: Context, am: AlarmManager, at: LocalDateTime, action: String, rc: Int, exact: Boolean = true,
        whileIdle: Boolean = true, extras: Intent.() -> Unit,
    ) {
        val pi = PendingIntent.getBroadcast(context, rc, intent(context, action).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        when {
            exact && canExact && !whileIdle -> am.setExact(AlarmManager.RTC_WAKEUP, millis, pi)
            exact && canExact -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
            else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        }
    }

    /** A safety net: every 15 minutes the plan follows the clock and the widget is refreshed, even if an alarm was lost. */
    fun ensurePeriodicRefresh(context: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Re-reads the plan and sets the alarms again (after boot, an update or a clock change). */
    suspend fun refresh(context: Context) {
        val repo = context.container.repo
        val plan = repo.ensureToday()
        schedule(context, plan, repo.settingsNow(), repo.prefsNow())
        runCatching { PowerWidget.refresh(context) }
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Scheduler.refresh(applicationContext)
        runCatching { applicationContext.container.tablet.sync() }
        return Result.success()
    }
}
