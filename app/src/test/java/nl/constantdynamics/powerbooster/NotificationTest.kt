package nl.constantdynamics.powerbooster

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.notify.ActionReceiver
import nl.constantdynamics.powerbooster.notify.Notifier
import nl.constantdynamics.powerbooster.notify.Scheduler
import nl.constantdynamics.powerbooster.planner.Status
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A reminder is a silent pop-up with Gedaan · 15 min later · Overslaan right under it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    @Test
    fun silentPopupChannelsReplaceTheOldOnes() {
        nm.createNotificationChannel(android.app.NotificationChannel("moments", "old", NotificationManager.IMPORTANCE_DEFAULT))
        Notifier.createChannels(ctx)
        assertNull(nm.getNotificationChannel("moments"), "the old channel is gone")
        for (id in listOf(Notifier.CHANNEL_MOMENTS, Notifier.CHANNEL_MORNING)) {
            val ch = assertNotNull(nm.getNotificationChannel(id))
            assertEquals(NotificationManager.IMPORTANCE_HIGH, ch.importance, id)
            assertNull(ch.sound, "$id makes no sound")
            assertTrue(!ch.shouldVibrate(), "$id does not buzz")
        }
    }

    @Test
    fun reminderHasThreeButtonsAndTheyWork() = runBlocking {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AppClock.source = { at(7, 0) }
        val repo = ctx.container.repo
        val plan = repo.ensureToday()
        val m = plan.moments.first { it.isOpen && it.time != null }
        Notifier.showReminder(ctx, plan, listOf(m.id), m.time!!)
        val n = shadowOf(nm).allNotifications.single()
        assertEquals(Notifier.CHANNEL_MOMENTS, n.channelId)
        assertEquals(listOf("Gedaan", "15 min later", "Overslaan"), n.actions.map { it.title.toString() })

        // Overslaan, straight from the notification.
        val skip = Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.SKIP)
            .putExtra(Scheduler.EXTRA_IDS, arrayOf(m.id)).putExtra(Scheduler.EXTRA_DATE, plan.date.toString())
        ActionReceiver().onReceive(ctx, skip)
        repeat(50) { if (repo.today.value?.plan?.moment(m.id)?.status != Status.SKIPPED) Thread.sleep(20) }
        assertEquals(Status.SKIPPED, repo.today.value!!.plan.moment(m.id)!!.status)
        AppClock.source = { java.time.LocalDateTime.now() }
    }
}
