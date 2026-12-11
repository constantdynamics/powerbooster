package nl.constantdynamics.powerbooster.notify

import nl.constantdynamics.powerbooster.AppClock
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.constantdynamics.powerbooster.container
import nl.constantdynamics.powerbooster.planner.Morning
import nl.constantdynamics.powerbooster.planner.Planner
import java.time.LocalDateTime

/** Runs [block] off the main thread while keeping the broadcast alive. */
private fun BroadcastReceiver.async(context: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    context.container.scope.launch {
        try { block() } finally { pending.finish() }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = async(context) {
        val repo = context.container.repo
        // First hear from Tep: what was ticked off on the tablet needs no reminder on the phone. The quick asks while a
        // moment is at hand only try the address that worked; the others also look for Tep in the network.
        if (intent.action != Scheduler.ACTION_MORNING && repo.prefsNow().tablet != null) {
            withTimeoutOrNull(6_000) { context.container.tablet.sync(allowDiscovery = intent.action != Scheduler.ACTION_TABLET) }
        }
        val plan = repo.ensureToday()
        when (intent.action) {
            Scheduler.ACTION_REMIND -> {
                val ids = intent.getStringArrayExtra(Scheduler.EXTRA_IDS)?.toList().orEmpty()
                val at = intent.getStringExtra(Scheduler.EXTRA_AT)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: AppClock.now()
                if (intent.getStringExtra(Scheduler.EXTRA_DATE) == plan.date.toString()) Notifier.showReminder(context, plan, ids, at)
            }
            Scheduler.ACTION_MORNING -> {
                // A quiet alarm that came late (the phone was asleep) is a pop-up after all.
                val now = AppClock.now()
                val popup = intent.getStringExtra(Scheduler.EXTRA_STAGE) == Morning.Stage.POPUP.name || now >= plan.anchors.wake
                Notifier.showMorning(context, plan, popup, now)
            }
        }
        Scheduler.refresh(context)
    }
}

/**
 * "Gedaan", "15 min later" and "Overslaan" straight from the notification, without opening the app; and the answer
 * to "Hoe heb je geslapen?", which starts the day.
 */
class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DONE = "nl.constantdynamics.powerbooster.DONE"
        const val LATER = "nl.constantdynamics.powerbooster.LATER"
        const val SKIP = "nl.constantdynamics.powerbooster.SKIP"
        const val SLEEP = "nl.constantdynamics.powerbooster.SLEEP"
        const val EXTRA_SCORE = "score"
    }

    override fun onReceive(context: Context, intent: Intent) = async(context) {
        val date = intent.getStringExtra(Scheduler.EXTRA_DATE)
        val repo = context.container.repo
        if (intent.action == SLEEP) {
            val score = intent.getIntExtra(EXTRA_SCORE, 0)
            val before = repo.ensureToday()
            // An old notification, or the day already started (in the app, or by itself): only tidy up.
            if (score !in Morning.SCORES || before.date.toString() != date || before.checkedIn) {
                Notifier.cancelMorning(context)
                return@async
            }
            val plan = repo.quickCheckIn(score)
            Notifier.showDayReady(context, plan, AppClock.now())
            return@async
        }
        val ids = intent.getStringArrayExtra(Scheduler.EXTRA_IDS)?.toList().orEmpty()
        repo.update { plan, now ->
            if (plan.date.toString() != date) plan
            else when (intent.action) {
                DONE -> ids.fold(plan) { p, id -> if (p.moment(id)?.isOpen == true) Planner.markDone(p, id, now) else p }
                LATER -> ids.fold(plan) { p, id -> if (p.moment(id)?.isOpen == true) Planner.snooze(p, id, 15, now) else p }
                SKIP -> ids.fold(plan) { p, id -> if (p.moment(id)?.isOpen == true) Planner.skip(p, id, now) else p }
                else -> plan
            }
        }
        Notifier.cancelMoment(context)
    }
}

/** After a reboot, an app update or a change of clock or time zone: set everything again. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = async(context) {
        Scheduler.refresh(context)
    }
}
