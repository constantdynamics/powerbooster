package nl.constantdynamics.powerbooster

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import android.graphics.ImageDecoder
import android.os.SystemClock
import androidx.compose.ui.graphics.asAndroidBitmap
import nl.constantdynamics.powerbooster.ui.exercise.FilmFrames
import nl.constantdynamics.powerbooster.ui.exercise.Films
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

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

    @Test
    fun theFilmMovesOnByItself() {
        // Drawn the way the screens draw it: each time a picture is due, the next one shows.
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.assets, "${Films.DIR}/spreidsprongen.webp"))
        val frames = FilmFrames(drawable)
        assertTrue(frames.moves)
        assertEquals(480 to 540, frames.width to frames.height)
        frames.start()
        val first = frames.render().asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        assertEquals(0xFF, android.graphics.Color.alpha(first.getPixel(240, 270)), "the first picture is drawn")
        assertTrue(frames.due > SystemClock.uptimeMillis(), "the film says when its next picture is due")
        Thread.sleep(300) // six pictures at 20 a second
        val later = frames.render().asAndroidBitmap()
        assertFalse(first.sameAs(later), "a later picture differs from the first")
        frames.stop()
    }
}
