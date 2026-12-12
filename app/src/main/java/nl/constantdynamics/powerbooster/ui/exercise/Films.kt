package nl.constantdynamics.powerbooster.ui.exercise

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The exercise films: a figure doing the exercise, made for this app (tools/oefenfilms). Built in as
 * assets/oefenfilms/<id>.webp (animated, on a dark stage), with <id>-still.webp (the same size, one telling moment)
 * and <id>-wide.webp (2:1, for the notification). Tep fetches its own version, without a backdrop, once from the
 * GitHub release [RELEASE] (docs/TEP.md, `film`).
 */
object Films {
    const val DIR = "oefenfilms"
    /** Where Tep finds <id>.webp. A new set of films gets a new tag, so Tep fetches it again. */
    const val RELEASE = "https://github.com/constantdynamics/powerbooster/releases/download/oefenfilms-1/"
    /** Width / height of a film. */
    const val ASPECT = 480f / 540f

    @Volatile private var known: Set<String>? = null

    /** The exercises that have a film. */
    fun ids(context: Context): Set<String> = known ?: runCatching {
        context.assets.list(DIR).orEmpty()
            .filter { it.endsWith(".webp") && !it.endsWith("-still.webp") && !it.endsWith("-wide.webp") }
            .map { it.removeSuffix(".webp") }.toSet()
    }.getOrDefault(emptySet()).also { known = it }

    fun has(context: Context, id: String?): Boolean = id != null && id in ids(context)

    /** The film Tep shows for this exercise. */
    fun tepUrl(id: String): String = "$RELEASE$id.webp"

    /** The 2:1 still under a reminder. */
    fun wide(context: Context, id: String): Bitmap? = bitmap(context, "$DIR/$id-wide.webp")

    fun still(context: Context, id: String): Bitmap? = bitmap(context, "$DIR/$id-still.webp")

    private fun bitmap(context: Context, path: String): Bitmap? =
        runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

    /** Off when the phone's animations are switched off (Toegankelijkheid): then the still shows. */
    fun motion(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

    /** The film itself on Android 9 and later with animations on, else the still. */
    internal fun load(context: Context, id: String): Drawable? = runCatching {
        if (Build.VERSION.SDK_INT >= 28 && motion(context)) {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets, "$DIR/$id.webp"))
        } else {
            still(context, id)?.let { BitmapDrawable(context.resources, it) }
        }
    }.getOrNull()
}

/** The film of [id], looping, in a rounded frame of the film's own shape. */
@Composable
fun ExerciseFilm(id: String, description: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val drawable by produceState<Drawable?>(null, id) { value = withContext(Dispatchers.IO) { Films.load(context, id) } }
    DisposableEffect(drawable) {
        onDispose { if (Build.VERSION.SDK_INT >= 28) (drawable as? AnimatedImageDrawable)?.stop() }
    }
    Box(
        modifier.aspectRatio(Films.ASPECT).clip(RoundedCornerShape(20.dp)).background(Color(0xFF1A1310))
            .semantics { contentDescription = description },
    ) {
        val d = drawable
        if (d != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                update = { iv ->
                    if (iv.drawable !== d) {
                        iv.setImageDrawable(d)
                        if (Build.VERSION.SDK_INT >= 28) (d as? AnimatedImageDrawable)?.start()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
