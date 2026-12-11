package nl.constantdynamics.powerbooster

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.notify.Notifier
import nl.constantdynamics.powerbooster.notify.Scheduler
import nl.constantdynamics.powerbooster.planner.Planner
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Ticked off or moved elsewhere (on Tep, in the app): the reminder on the phone goes by itself, without a sound
 * (Power Booster 1.4.0).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TabletReminderTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    @After
    fun resetClock() { AppClock.source = { LocalDateTime.now() } }

    private fun reminder(): Notification? = shadowOf(nm).getNotification(Notifier.ID_MOMENT)

    @Test
    fun aReminderGoesWhenItsMomentsAreDoneOrMoved() = runBlocking {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.createChannels(ctx)
        AppClock.source = { at(8, 0) }
        val repo = ctx.container.repo
        val plan = repo.ensureToday()
        val ids = listOf("water-wake", "coffee-1").filter { plan.moment(it)?.isOpen == true && plan.moment(it)?.time != null }
        assertEquals(2, ids.size, "two open moments to remind of")
        Notifier.showReminder(ctx, plan, ids, at(8, 0))
        assertNotNull(reminder())

        // One of them ticked off (as when Tep's "Gedaan" comes in): the reminder keeps the other, quietly.
        repo.update { p, now -> Planner.markDone(p, ids[0], now) }
        val left = assertNotNull(reminder(), "still one to go")
        assertEquals(listOf(ids[1]), left.extras.getStringArray("pb.shown.ids")?.toList())

        // The other one moved to later: nothing is left to remind of now.
        repo.update { p, now -> Planner.snooze(p, ids[1], 15, now) }
        assertNull(reminder(), "gone without a tap on the phone")
    }

    @Test
    fun aReminderForAnotherDayOrAMomentStillOpenIsKnown() = runBlocking {
        AppClock.source = { at(8, 0) }
        val plan = ctx.container.repo.ensureToday()
        val m = plan.moments.first { it.isOpen && it.time != null }
        assertEquals(listOf(m.id), Notifier.stillDue(plan, plan.date.toString(), listOf(m.id), listOf(m.time.toString())))
        assertEquals(emptyList(), Notifier.stillDue(plan, plan.date.minusDays(1).toString(), listOf(m.id), listOf(m.time.toString())))
        assertEquals(emptyList(), Notifier.stillDue(plan, plan.date.toString(), listOf(m.id), listOf(m.time!!.plusMinutes(15).toString())))
        assertEquals(emptyList(), Notifier.stillDue(plan, plan.date.toString(), listOf("no-such-moment"), listOf("")))
    }

    @Test
    fun tepIsAskedOftenWhileTheScreenIsOn() {
        assertEquals(10, Scheduler.tabletEverySec(awake = true, wifi = true))
        assertEquals(60, Scheduler.tabletEverySec(awake = false, wifi = true))
        assertEquals(180, Scheduler.tabletEverySec(awake = true, wifi = false))
        assertEquals(180, Scheduler.tabletEverySec(awake = false, wifi = false))
    }
}
