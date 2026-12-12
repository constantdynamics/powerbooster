package nl.constantdynamics.powerbooster.ui.exercise

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The pictures of a film, drawn on the UI thread. An AnimatedImageDrawable normally moves on its own on the
 * RenderThread, but in an ImageView inside Compose it stood still on its first picture. Drawn on a canvas of its own
 * (in software), it shows the picture that is due and says when the next one is ([due]), so the screen can ask for
 * it then.
 */
internal class FilmFrames(private val drawable: Drawable) {
    val width = drawable.intrinsicWidth.coerceAtLeast(1)
    val height = drawable.intrinsicHeight.coerceAtLeast(1)
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    val image: ImageBitmap = bitmap.asImageBitmap()
    val moves: Boolean get() = drawable is Animatable

    /** When the next picture is due (SystemClock.uptimeMillis); 0 until the film has said. */
    @Volatile var due = 0L
        private set

    // Held here: a drawable keeps only a weak reference to its callback.
    private val callback = object : Drawable.Callback {
        override fun invalidateDrawable(who: Drawable) {}
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { due = `when` }
        override fun unscheduleDrawable(who: Drawable, what: Runnable) {}
    }

    init {
        drawable.setBounds(0, 0, width, height)
        drawable.callback = callback
    }

    fun start() { (drawable as? Animatable)?.start() }

    fun stop() { (drawable as? Animatable)?.stop() }

    /** Draws the picture that is due now. */
    fun render(): ImageBitmap {
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        drawable.draw(canvas)
        return image
    }
}

/** [drawable] as large as fits in [modifier]'s box, centred; moving if it is a film. */
@Composable
internal fun FilmImage(drawable: Drawable, modifier: Modifier = Modifier) {
    val frames = remember(drawable) { FilmFrames(drawable) }
    var shown by remember(frames) { mutableLongStateOf(0L) }
    DisposableEffect(frames) {
        frames.start()
        onDispose { frames.stop() }
    }
    // Each frame of the screen: once the next picture is due, draw again. Pauses with the app.
    if (frames.moves) LaunchedEffect(frames) {
        while (true) withFrameMillis { now -> if (now >= frames.due) shown = now }
    }
    Canvas(modifier) {
        shown // read here, so a new picture redraws only this
        val image = frames.render()
        val scale = min(size.width / frames.width, size.height / frames.height)
        val w = (frames.width * scale).roundToInt()
        val h = (frames.height * scale).roundToInt()
        drawImage(
            image,
            dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
            dstSize = IntSize(w, h),
            filterQuality = FilterQuality.Medium,
        )
    }
}
