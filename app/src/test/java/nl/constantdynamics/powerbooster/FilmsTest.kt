package nl.constantdynamics.powerbooster

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.constantdynamics.powerbooster.ui.exercise.Films
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilmsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun everyMovementExerciseHasAFilmAndItsStills() {
        // Breathing and eyes, and the children's games, have none.
        val movement = LIB.all.filter { it.isPhysical && !it.kids }.map { it.id }.toSet()
        assertEquals(movement, Films.ids(ctx))
        movement.forEach { id ->
            assertNotNull(Films.still(ctx, id), "$id still")
            val wide = assertNotNull(Films.wide(ctx, id), "$id wide")
            assertEquals(2 * wide.height, wide.width, "$id wide is 2:1")
        }
    }

    @Test
    fun tepFetchesTheFilmFromTheRelease() {
        assertEquals("https://github.com/constantdynamics/powerbooster/releases/download/oefenfilms-1/rups.webp", Films.tepUrl("rups"))
    }
}
