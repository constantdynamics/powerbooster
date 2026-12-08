package nl.constantdynamics.powerbooster.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.data.Style
import nl.constantdynamics.powerbooster.planner.Kind

/**
 * The colours of one style in light or dark. Category colours never carry meaning on their own: every category also
 * has its icon and its name.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    val bg: Color, val surf: Color, val surf2: Color, val ink: Color, val muted: Color, val line: Color,
    val acc: Color, val onAcc: Color, val acc2: Color,
    val nextBg: Color, val nextInk: Color, val nextMuted: Color, val nextBtn: Color, val nextBtnInk: Color, val nextGhost: Color,
    val coffee: Color, val water: Color, val tea: Color, val move: Color, val walk: Color,
    val track: Color, val chip: Color, val fab: Color, val fabInk: Color, val lateBg: Color, val lateLine: Color, val nav: Color,
    val good: Color, val warn: Color,
) {
    fun of(kind: Kind): Color = when (kind) {
        Kind.COFFEE -> coffee; Kind.WATER -> water; Kind.TEA -> tea; Kind.MOVEMENT -> move; Kind.WALK -> walk
    }
}

private fun c(hex: Long) = Color(hex)

object Palettes {
    val sunriseLight = Palette(
        false, c(0xFFFBF5EC), c(0xFFFFFFFF), c(0xFFF5EBDD), c(0xFF2B1D14), c(0xFF6B5A4E), c(0xFFEADBC8),
        c(0xFFC4410C), c(0xFFFFFFFF), c(0xFFF59F00),
        c(0xFFC4410C), c(0xFFFFFFFF), c(0xFFFFE3D3), c(0xFFFFFFFF), c(0xFF8F2D06), c(0x29FFFFFF),
        c(0xFF8A5A35), c(0xFF1C6DD0), c(0xFF2F8A4C), c(0xFFC4410C), c(0xFF0F7F74),
        c(0xFFEFE3D3), c(0xFFFFFFFF), c(0xFF2B1D14), c(0xFFFFFFFF), c(0xFFFFF1DC), c(0xFFF5C77E), c(0xFFFFFFFF),
        c(0xFF2F8A4C), c(0xFF9A5B00),
    )
    val sunriseDark = Palette(
        true, c(0xFF1A120D), c(0xFF251A13), c(0xFF31231A), c(0xFFF8ECE1), c(0xFFC9B4A3), c(0xFF3D2D22),
        c(0xFFFF8A4C), c(0xFF2A1206), c(0xFFFFB23F),
        c(0xFF8F2D06), c(0xFFFFFFFF), c(0xFFFFD2BC), c(0xFFFFFFFF), c(0xFF8F2D06), c(0x29FFFFFF),
        c(0xFFD9A273), c(0xFF74B3FF), c(0xFF86D39A), c(0xFFFF8F57), c(0xFF55D6C4),
        c(0xFF3D2D22), c(0xFF251A13), c(0xFFFF8A4C), c(0xFF2A1206), c(0xFF3A2516), c(0xFF7A4E22), c(0xFF1E150F),
        c(0xFF86D39A), c(0xFFFFC266),
    )
    val citrusLight = Palette(
        false, c(0xFFF2F5EC), c(0xFFFFFFFF), c(0xFFE7EDDD), c(0xFF132A24), c(0xFF4F635C), c(0xFFD9E2CF),
        c(0xFF132A24), c(0xFFD7F05A), c(0xFFFF6B4A),
        c(0xFF132A24), c(0xFFF4FBE6), c(0xFFB9CCC4), c(0xFFD7F05A), c(0xFF132A24), c(0x24D7F05A),
        c(0xFF7A4E2A), c(0xFF1764C4), c(0xFF2E7D46), c(0xFFD9432A), c(0xFF0E766C),
        c(0xFFE3EAD8), c(0xFFFFFFFF), c(0xFFD7F05A), c(0xFF132A24), c(0xFFFFE9E2), c(0xFFFFB4A1), c(0xFFFFFFFF),
        c(0xFF2E7D46), c(0xFFB23A1E),
    )
    val citrusDark = Palette(
        true, c(0xFF0D1A16), c(0xFF15241F), c(0xFF1D302A), c(0xFFF0F7E4), c(0xFFAFC2BA), c(0xFF2A3D36),
        c(0xFFD7F05A), c(0xFF132A24), c(0xFFFF8A6E),
        c(0xFF1D302A), c(0xFFF4FBE6), c(0xFFB9CCC4), c(0xFFD7F05A), c(0xFF132A24), c(0x24D7F05A),
        c(0xFFD6A57A), c(0xFF7DB6FF), c(0xFF8FD6A1), c(0xFFFF8A6E), c(0xFF5ED3C2),
        c(0xFF2A3D36), c(0xFF15241F), c(0xFFD7F05A), c(0xFF132A24), c(0xFF33231E), c(0xFF7A4536), c(0xFF101D19),
        c(0xFF8FD6A1), c(0xFFFFB199),
    )
    val glowDark = Palette(
        true, c(0xFF16110E), c(0xFF221A15), c(0xFF2D231C), c(0xFFF6ECE2), c(0xFFC2B2A3), c(0xFF3A2E25),
        c(0xFFFFB23F), c(0xFF1E150F), c(0xFFFF7A45),
        c(0xFF2D231C), c(0xFFF6ECE2), c(0xFFC2B2A3), c(0xFFFFB23F), c(0xFF1E150F), c(0x24FFB23F),
        c(0xFFD9A273), c(0xFF74B3FF), c(0xFF86D39A), c(0xFFFF8F57), c(0xFF55D6C4),
        c(0xFF3A2E25), c(0xFF221A15), c(0xFFFFB23F), c(0xFF1E150F), c(0xFF33241A), c(0xFF6B4A2C), c(0xFF1C1511),
        c(0xFF86D39A), c(0xFFFFC266),
    )
    val glowLight = Palette(
        false, c(0xFFFAF3EA), c(0xFFFFFFFF), c(0xFFF1E5D6), c(0xFF241A13), c(0xFF65564A), c(0xFFE6D6C3),
        c(0xFF9A4A00), c(0xFFFFFFFF), c(0xFFE0611F),
        c(0xFF2D231C), c(0xFFF6ECE2), c(0xFFC2B2A3), c(0xFFFFB23F), c(0xFF1E150F), c(0x24FFB23F),
        c(0xFF8A5A35), c(0xFF1C6DD0), c(0xFF2F8A4C), c(0xFFC24E14), c(0xFF0F7F74),
        c(0xFFECDFCF), c(0xFFFFFFFF), c(0xFF2D231C), c(0xFFFFB23F), c(0xFFFFF1DC), c(0xFFF5C77E), c(0xFFFFFFFF),
        c(0xFF2F8A4C), c(0xFF9A5B00),
    )

    fun of(style: Style, dark: Boolean): Palette = when (style) {
        Style.SUNRISE -> if (dark) sunriseDark else sunriseLight
        Style.CITRUS -> if (dark) citrusDark else citrusLight
        Style.GLOW -> if (dark) glowDark else glowLight
    }
}

val Outfit = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_medium, FontWeight.Medium),
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
    Font(R.font.outfit_bold, FontWeight.Bold),
)

private fun outfitTypography(): Typography {
    val base = Typography()
    fun TextStyle.o(weight: FontWeight? = null) = copy(fontFamily = Outfit, fontWeight = weight ?: fontWeight)
    return Typography(
        displayLarge = base.displayLarge.o(FontWeight.SemiBold),
        displayMedium = base.displayMedium.o(FontWeight.SemiBold),
        displaySmall = base.displaySmall.o(FontWeight.SemiBold),
        headlineLarge = base.headlineLarge.o(FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.o(FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.o(FontWeight.SemiBold).copy(fontSize = 26.sp, lineHeight = 32.sp),
        titleLarge = base.titleLarge.o(FontWeight.SemiBold),
        titleMedium = base.titleMedium.o(FontWeight.SemiBold),
        titleSmall = base.titleSmall.o(FontWeight.Medium),
        bodyLarge = base.bodyLarge.o(),
        bodyMedium = base.bodyMedium.o().copy(fontSize = 15.sp, lineHeight = 21.sp),
        bodySmall = base.bodySmall.o().copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.o(FontWeight.SemiBold).copy(fontSize = 15.sp),
        labelMedium = base.labelMedium.o(FontWeight.Medium).copy(fontSize = 13.sp),
        labelSmall = base.labelSmall.o(FontWeight.Medium),
    )
}

val LocalPalette = staticCompositionLocalOf { Palettes.sunriseLight }

object Pb {
    val colors: Palette @Composable get() = LocalPalette.current
}

@Composable
fun PowerBoosterTheme(style: Style, mode: Mode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        Mode.SYSTEM -> isSystemInDarkTheme()
        Mode.LIGHT -> false
        Mode.DARK -> true
    }
    val p = Palettes.of(style, dark)
    val scheme = if (dark) darkColorScheme(
        primary = p.acc, onPrimary = p.onAcc, secondary = p.acc2, background = p.bg, onBackground = p.ink,
        surface = p.surf, onSurface = p.ink, surfaceVariant = p.surf2, onSurfaceVariant = p.muted, outline = p.line,
        outlineVariant = p.line, surfaceContainer = p.surf, surfaceContainerHigh = p.surf2, surfaceContainerLow = p.surf,
        surfaceContainerHighest = p.surf2, surfaceContainerLowest = p.bg, error = p.warn,
    ) else lightColorScheme(
        primary = p.acc, onPrimary = p.onAcc, secondary = p.acc2, background = p.bg, onBackground = p.ink,
        surface = p.surf, onSurface = p.ink, surfaceVariant = p.surf2, onSurfaceVariant = p.muted, outline = p.line,
        outlineVariant = p.line, surfaceContainer = p.surf, surfaceContainerHigh = p.surf2, surfaceContainerLow = p.surf,
        surfaceContainerHighest = p.surf2, surfaceContainerLowest = p.bg, error = p.warn,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = outfitTypography(), content = content)
    }
}
