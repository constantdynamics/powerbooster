package nl.constantdynamics.powerbooster

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.notify.ActionReceiver
import nl.constantdynamics.powerbooster.notify.Notifier
import nl.constantdynamics.powerbooster.notify.Scheduler
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.SleepQuality
import nl.constantdynamics.powerbooster.planner.Status
import org.junit.After
import java.time.LocalDateTime
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A reminder is a silent pop-up with Gedaan · 15 min later · Overslaan right under it. The morning question has five
 * faces in the notification itself; a tap starts the day.
 */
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
        val quiet = assertNotNull(nm.getNotificationChannel(Notifier.CHANNEL_MORNING_QUIET))
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, quiet.importance, "in the list and on the lock screen, but no pop-up")
        assertNull(quiet.sound)
        assertTrue(!quiet.shouldVibrate())
    }

    @After
    fun resetClock() { AppClock.source = { LocalDateTime.now() } }

    private fun waitUntil(cond: () -> Boolean) {
        repeat(100) { if (cond()) return; Thread.sleep(20) }
    }

    @Test
    fun theMorningQuestionWaitsQuietlyThenPopsUpWithItsFaces() = runBlocking {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(ctx)
        AppClock.source = { at(6, 0) }
        val plan = ctx.container.repo.ensureToday()
        Notifier.showMorning(ctx, plan, popup = false, now = at(6, 0))
        val quiet = shadowOf(nm).getNotification(Notifier.ID_MORNING)
        assertEquals(Notifier.CHANNEL_MORNING_QUIET, quiet.channelId)
        assertEquals(Notification.VISIBILITY_PUBLIC, quiet.visibility, "answerable from the lock screen")
        assertNotNull(quiet.contentView, "the faces are in the collapsed notification itself")
        assertNotNull(quiet.bigContentView)
        assertNotNull(quiet.headsUpContentView)
        assertEquals(4 * 3600_000L, quiet.timeoutAfter, "gone when the day starts by itself at 10:00")

        Notifier.showMorning(ctx, plan, popup = true, now = at(7, 0))
        val popup = shadowOf(nm).getNotification(Notifier.ID_MORNING)
        assertEquals(Notifier.CHANNEL_MORNING, popup.channelId)
        assertEquals(1, shadowOf(nm).allNotifications.size)

        // Not after the day has started.
        nm.cancelAll()
        Notifier.showMorning(ctx, Planner.checkIn(plan, null), popup = true, now = at(7, 0))
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test
    fun aTapOnAFaceIsTheTimeYouGotUpAndStartsTheDay() = runBlocking {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(ctx)
        AppClock.source = { at(6, 42) }
        val repo = ctx.container.repo
        val plan = repo.ensureToday()
        Notifier.showMorning(ctx, plan, popup = false, now = at(6, 42))

        val tap = Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.SLEEP)
            .putExtra(ActionReceiver.EXTRA_SCORE, 2).putExtra(Scheduler.EXTRA_DATE, plan.date.toString())
        ActionReceiver().onReceive(ctx, tap)
        waitUntil { shadowOf(nm).getNotification(Notifier.ID_DAY_READY) != null }
        val started = repo.today.value!!.plan
        assertTrue(started.checkedIn)
        assertEquals(at(6, 40), started.anchors.wake, "the tap, rounded to 5 minutes")
        assertEquals(2, started.sleepScore)
        assertEquals(SleepQuality.BAD, started.sleep)
        assertEquals(DayType.HOME, started.dayType, "the kind of day follows the settings")

        waitUntil { shadowOf(nm).getNotification(Notifier.ID_MORNING) == null }
        assertNull(shadowOf(nm).getNotification(Notifier.ID_MORNING), "the question made way")
        val ready = assertNotNull(shadowOf(nm).getNotification(Notifier.ID_DAY_READY))
        assertEquals("Op sinds 06:40 · je dag staat klaar", ready.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(ready.extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("06:45"), "${ready.extras.getCharSequence(Notification.EXTRA_TEXT)}")

        // A second tap (an old notification) changes nothing.
        AppClock.source = { at(7, 30) }
        ActionReceiver().onReceive(ctx, tap.putExtra(ActionReceiver.EXTRA_SCORE, 5))
        Thread.sleep(200)
        assertEquals(2, repo.today.value!!.plan.sleepScore)
        assertEquals(at(6, 40), repo.today.value!!.plan.anchors.wake)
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
