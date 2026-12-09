package nl.constantdynamics.powerbooster.notify

import nl.constantdynamics.powerbooster.AppClock
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.constantdynamics.powerbooster.container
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
        // First hear from Tep: what was ticked off on the tablet needs no reminder on the phone.
        if (intent.action != Scheduler.ACTION_MORNING && repo.prefsNow().tablet != null) {
            withTimeoutOrNull(6_000) { context.container.tablet.sync() }
        }
        val plan = repo.ensureToday()
        when (intent.action) {
            Scheduler.ACTION_REMIND -> {
                val ids = intent.getStringArrayExtra(Scheduler.EXTRA_IDS)?.toList().orEmpty()
                val at = intent.getStringExtra(Scheduler.EXTRA_AT)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: AppClock.now()
                if (intent.getStringExtra(Scheduler.EXTRA_DATE) == plan.date.toString()) Notifier.showReminder(context, plan, ids, at)
            }
            Scheduler.ACTION_MORNING -> if (!plan.checkedIn) Notifier.showMorning(context)
        }
        Scheduler.refresh(context)
    }
}

/** "Gedaan", "15 min later" and "Overslaan" straight from the notification, without opening the app. */
class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DONE = "nl.constantdynamics.powerbooster.DONE"
        const val LATER = "nl.constantdynamics.powerbooster.LATER"
        const val SKIP = "nl.constantdynamics.powerbooster.SKIP"
    }

    override fun onReceive(context: Context, intent: Intent) = async(context) {
        val ids = intent.getStringArrayExtra(Scheduler.EXTRA_IDS)?.toList().orEmpty()
        val date = intent.getStringExtra(Scheduler.EXTRA_DATE)
        val repo = context.container.repo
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
