package nl.constantdynamics.powerbooster.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import nl.constantdynamics.powerbooster.MainActivity
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.container
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.hm
import java.time.LocalDateTime

object Notifier {
    /** Pop-up channels: high importance so the notification shows on top with its buttons, but without sound or buzz. */
    const val CHANNEL_MOMENTS = "moments_popup"
    const val CHANNEL_MORNING = "morning_popup"
    /** The channels before version 1.2.0; a channel's importance cannot be raised, so they are replaced. */
    private val OLD_CHANNELS = listOf("moments", "morning")
    const val ID_MOMENT = 1001
    const val ID_MORNING = 1002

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
        val n = NotificationCompat.Builder(context, CHANNEL_MOMENTS)
            .setSmallIcon(R.drawable.ph_lightning)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(0)
            .setSound(null)
            .setVibrate(null)
            .setWhen(at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, 10, first.id))
            // Gedaan · 15 min later · Overslaan, right under the pop-up.
            .addAction(R.drawable.ph_check, context.getString(R.string.btn_done), action(context, ActionReceiver.DONE, 11, plan, ids2))
            .addAction(R.drawable.ph_clock, context.getString(R.string.btn_later_15), action(context, ActionReceiver.LATER, 12, plan, ids2))
            .addAction(R.drawable.ph_skip, context.getString(R.string.btn_skip), action(context, ActionReceiver.SKIP, 13, plan, ids2))
            .setTimeoutAfter(90L * 60 * 1000)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_MOMENT, n) }
    }

    fun showMorning(context: Context) {
        if (!allowed(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ph_lightning)
            .setContentTitle(context.getString(R.string.notif_morning_title))
            .setContentText(context.getString(R.string.notif_morning_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(0)
            .setSound(null)
            .setVibrate(null)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, 20))
            .setTimeoutAfter(4L * 60 * 60 * 1000)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_MORNING, n) }
    }

    fun cancelMoment(context: Context) = NotificationManagerCompat.from(context).cancel(ID_MOMENT)
    fun cancelMorning(context: Context) = NotificationManagerCompat.from(context).cancel(ID_MORNING)
}
