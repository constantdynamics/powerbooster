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
    const val CHANNEL_MOMENTS = "moments"
    const val CHANNEL_MORNING = "morning"
    const val ID_MOMENT = 1001
    const val ID_MORNING = 1002

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MOMENTS, context.getString(R.string.channel_moments), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_moments_desc)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MORNING, context.getString(R.string.channel_morning), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_morning_desc)
        })
    }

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
            .setWhen(at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, 10, first.id))
            .addAction(0, context.getString(R.string.btn_done), action(context, ActionReceiver.DONE, 11, plan, ids2))
            .addAction(0, context.getString(R.string.btn_later), action(context, ActionReceiver.LATER, 12, plan, ids2))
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
            .setAutoCancel(true)
            .setContentIntent(openApp(context, 20))
            .setTimeoutAfter(4L * 60 * 60 * 1000)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_MORNING, n) }
    }

    fun cancelMoment(context: Context) = NotificationManagerCompat.from(context).cancel(ID_MOMENT)
    fun cancelMorning(context: Context) = NotificationManagerCompat.from(context).cancel(ID_MORNING)
}
