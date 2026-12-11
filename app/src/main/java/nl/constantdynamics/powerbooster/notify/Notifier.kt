package nl.constantdynamics.powerbooster.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import nl.constantdynamics.powerbooster.MainActivity
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.container
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Morning
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.exercise.Films
import java.time.LocalDateTime

object Notifier {
    /** Pop-up channels: high importance so the notification shows on top with its buttons, but without sound or buzz. */
    const val CHANNEL_MOMENTS = "moments_popup"
    const val CHANNEL_MORNING = "morning_popup"
    /** The morning question before the wake time: in the list and on the lock screen, but no pop-up and no sound. */
    const val CHANNEL_MORNING_QUIET = "morning_quiet"
    /** The channels before version 1.2.0; a channel's importance cannot be raised, so they are replaced. */
    private val OLD_CHANNELS = listOf("moments", "morning")
    const val ID_MOMENT = 1001
    /** What a reminder is about, kept in the notification itself: see [dropClosed]. */
    private const val SHOWN_DATE = "pb.shown.date"
    private const val SHOWN_IDS = "pb.shown.ids"
    private const val SHOWN_TIMES = "pb.shown.times"
    const val ID_MORNING = 1002
    const val ID_DAY_READY = 1003

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        OLD_CHANNELS.forEach { runCatching { nm.deleteNotificationChannel(it) } }
        fun silentPopup(id: String, name: Int, desc: Int) = NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(desc)
            setSound(null, null)
            enableVibration(false)
            vibrationPattern = null
            enableLights(false)
        }
        nm.createNotificationChannel(silentPopup(CHANNEL_MOMENTS, R.string.channel_moments, R.string.channel_moments_desc))
        nm.createNotificationChannel(silentPopup(CHANNEL_MORNING, R.string.channel_morning, R.string.channel_morning_desc))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MORNING_QUIET, context.getString(R.string.channel_morning_quiet), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_morning_quiet_desc)
            setSound(null, null)
            enableVibration(false)
            vibrationPattern = null
            enableLights(false)
        })
    }

    /** The system screen for this app's notifications, where the pop-up style can be set. */
    fun settingsIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun allowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun openApp(context: Context, rc: Int, momentId: String? = null): PendingIntent =
        PendingIntent.getActivity(context, rc, Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            momentId?.let { putExtra(MainActivity.EXTRA_MOMENT, it) }
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(context: Context, action: String, rc: Int, plan: DayPlan, ids: List<String>): PendingIntent =
        PendingIntent.getBroadcast(context, rc, Intent(context, ActionReceiver::class.java).setAction(action).apply {
            putExtra(Scheduler.EXTRA_IDS, ids.toTypedArray())
            putExtra(Scheduler.EXTRA_DATE, plan.date.toString())
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun showReminder(context: Context, plan: DayPlan, ids: List<String>, at: LocalDateTime) {
        if (!allowed(context)) return
        val moments = ids.mapNotNull { plan.moment(it) }.filter { it.isOpen && it.time != null }
        if (moments.isEmpty()) return
        val t = Texts(context.resources, context.container.library)
        val first = moments.first()
        val time = hm(first.time!!)
        val title = if (moments.size == 1) context.getString(R.string.notif_title, time, t.title(first, plan))
        else context.getString(R.string.notif_bundle_title, time, moments.size)
        val text = if (moments.size == 1) t.nudge(first, plan) else moments.joinToString(", ") { t.title(it, plan) }
        val ids2 = moments.map { it.id }
        // One exercise with a film: its still under the text; a tap opens the exercise with the film running.
        val still = first.exerciseId?.takeIf { moments.size == 1 && first.kind == Kind.MOVEMENT && Films.has(context, it) }
            ?.let { Films.wide(context, it) }
        val n = NotificationCompat.Builder(context, CHANNEL_MOMENTS)
            .setSmallIcon(R.drawable.ph_lightning)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(
                if (still != null) NotificationCompat.BigPictureStyle().bigPicture(still).setSummaryText(text)
                else NotificationCompat.BigTextStyle().bigText(text),
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(0)
            .setSound(null)
            .setVibrate(null)
            .setWhen(at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, 10, first.id))
            // With its buttons on the lock screen too: they work without unlocking.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Gedaan · 15 min later · Overslaan, right under the pop-up.
            .addAction(R.drawable.ph_check, context.getString(R.string.btn_done), action(context, ActionReceiver.DONE, 11, plan, ids2))
            .addAction(R.drawable.ph_clock, context.getString(R.string.btn_later_15), action(context, ActionReceiver.LATER, 12, plan, ids2))
            .addAction(R.drawable.ph_skip, context.getString(R.string.btn_skip), action(context, ActionReceiver.SKIP, 13, plan, ids2))
            .setTimeoutAfter(90L * 60 * 1000)
            .addExtras(android.os.Bundle().apply {
                putString(SHOWN_DATE, plan.date.toString())
                putStringArray(SHOWN_IDS, ids2.toTypedArray())
                putStringArray(SHOWN_TIMES, moments.map { it.time.toString() }.toTypedArray())
            })
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_MOMENT, n) }
    }

    /**
     * After every change of the plan: a reminder for moments that are done (or skipped, or moved to another time)
     * goes away without a sound, wherever that happened: on Tep, in the app or by itself. A reminder for several
     * moments keeps the ones still due. Reminders from before 1.4.0 carry no ids and stay as they are.
     */
    fun dropClosed(context: Context, plan: DayPlan) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val shown = runCatching { nm.activeNotifications }.getOrNull()?.firstOrNull { it.id == ID_MOMENT } ?: return
        val x = shown.notification.extras
        val ids = x.getStringArray(SHOWN_IDS)?.toList() ?: return
        val times = x.getStringArray(SHOWN_TIMES)?.toList().orEmpty()
        val keep = stillDue(plan, x.getString(SHOWN_DATE), ids, times)
        when {
            keep.isEmpty() -> cancelMoment(context)
            keep.size < ids.size -> {
                val at = java.time.Instant.ofEpochMilli(shown.notification.`when`).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                showReminder(context, plan, keep, at)
            }
        }
    }

    /** Of the moments a reminder showed (with the times it showed them for), those that still need it. */
    internal fun stillDue(plan: DayPlan, date: String?, ids: List<String>, times: List<String>): List<String> {
        if (date != plan.date.toString()) return emptyList()
        return ids.filterIndexed { i, id ->
            val m = plan.moment(id)
            m != null && m.isOpen && m.time?.toString() == times.getOrNull(i)
        }
    }

    /** One tap on a face: how you slept, and the moment of the tap is the time you got up. */
    private fun sleepAnswer(context: Context, plan: DayPlan, score: Int): PendingIntent =
        PendingIntent.getBroadcast(context, 30 + score, Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.SLEEP).apply {
            putExtra(ActionReceiver.EXTRA_SCORE, score)
            putExtra(Scheduler.EXTRA_DATE, plan.date.toString())
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private val FACES = intArrayOf(R.id.sleep_1, R.id.sleep_2, R.id.sleep_3, R.id.sleep_4, R.id.sleep_5)

    private fun sleepViews(context: Context, plan: DayPlan, layout: Int) = RemoteViews(context.packageName, layout).apply {
        Morning.SCORES.forEach { score -> setOnClickPendingIntent(FACES[score - 1], sleepAnswer(context, plan, score)) }
    }

    /**
     * "Hoe heb je geslapen?" with five faces right in the notification, also when it is collapsed and on the lock
     * screen. [popup]: at the wake time, as a pop-up; before that quietly in the list. It goes away by itself when
     * the day starts without an answer ([Morning.deadline]).
     */
    fun showMorning(context: Context, plan: DayPlan, popup: Boolean, now: LocalDateTime) {
        if (!allowed(context) || !Morning.asking(plan, now)) return
        val left = java.time.Duration.between(now, Morning.deadline(plan)).toMillis()
        val big = sleepViews(context, plan, R.layout.notif_sleep_big)
        // Collapsed (48dp, also on the lock screen), as a pop-up, and expanded with a word under each face.
        val n = NotificationCompat.Builder(context, if (popup) CHANNEL_MORNING else CHANNEL_MORNING_QUIET)
            .setSmallIcon(R.drawable.ph_lightning)
            .setContentTitle(context.getString(R.string.notif_morning_title))
            .setContentText(context.getString(R.string.notif_morning_text))
            .setSubText(context.getString(R.string.notif_morning_sub))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(sleepViews(context, plan, R.layout.notif_sleep_small))
            .setCustomBigContentView(big)
            .setCustomHeadsUpContentView(sleepViews(context, plan, R.layout.notif_sleep_pop))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (popup) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(0)
            .setSound(null)
            .setVibrate(null)
            .setShowWhen(false)
            .setContentIntent(openApp(context, 20))
            .setTimeoutAfter(left)
            .build()
        val nm = NotificationManagerCompat.from(context)
        // From the quiet list to a pop-up: post it anew, so it shows on top instead of only being updated.
        if (popup) runCatching { nm.cancel(ID_MORNING) }
        runCatching { nm.notify(ID_MORNING, n) }
    }

    /** After the tap: the question makes way for the start of the day. */
    fun showDayReady(context: Context, plan: DayPlan, now: LocalDateTime) {
        cancelMorning(context)
        if (!allowed(context)) return
        val t = Texts(context.resources, context.container.library)
        val next = plan.timed.filter { it.isOpen && it.time != null && it.time!! >= now.minusMinutes(1) }
        val lines = next.map { context.getString(R.string.notif_day_ready_line, hm(it.time!!), t.title(it, plan)) }
        val text = lines.take(3).joinToString(" · ")
        val n = NotificationCompat.Builder(context, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ph_lightning)
            .setContentTitle(context.getString(R.string.notif_day_ready_title, hm(plan.anchors.wake)))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.take(8).joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(0)
            .setSound(null)
            .setVibrate(null)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, 21))
            .setTimeoutAfter(60L * 60 * 1000)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_DAY_READY, n) }
    }

    fun cancelMoment(context: Context) = NotificationManagerCompat.from(context).cancel(ID_MOMENT)
    fun cancelMorning(context: Context) = NotificationManagerCompat.from(context).cancel(ID_MORNING)
}
