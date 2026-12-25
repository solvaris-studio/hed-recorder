package app.hed.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Direction "tape": time is the backbone, every recording is a strip drawn to scale. */
@Immutable
data class HedColors(
    val background: Color, val ink: Color, val soft: Color, val tape: Color, val deck: Color,
    val mark: Color, val rec: Color, val onRec: Color,
)

internal val light = HedColors(
    Color(0xFFE8EEF0), Color(0xFF0F242C), Color(0xFF48606A), Color(0xFF0D5868), Color(0xFFD5E0E3),
    Color(0xFF8A4F00), Color(0xFFBA1D2B), Color.White,
)
internal val dark = HedColors(
    Color(0xFF0C1A20), Color(0xFFE6F0F2), Color(0xFF9DB3BB), Color(0xFF62C3D4), Color(0xFF16292F),
    Color(0xFFF3B340), Color(0xFFFF6B6E), Color(0xFF1C0507),
)

/** For a screen whose black pixels are off. */
internal val black = dark.copy(background = Color.Black, deck = Color(0xFF10212A))

/** The colors of the wallpaper. Recording stays red, and a marker stays orange. */
internal fun HedColors.from(s: ColorScheme, pure: Boolean) = copy(
    background = if (pure) Color.Black else s.surface, ink = s.onSurface, soft = s.onSurfaceVariant, tape = s.primary, deck = if (pure) s.surfaceContainer else s.surfaceContainerHigh,
)

private val local = staticCompositionLocalOf { light }
private val localLook = staticCompositionLocalOf { Look() }

object Hed {
    val colors: HedColors @Composable get() = local.current
    val look: Look @Composable get() = localLook.current
    val rubik = FontFamily(Font(R.font.rubik_regular, FontWeight.Normal), Font(R.font.rubik_bold, FontWeight.Bold))
    val buttonShape = RoundedCornerShape(14.dp)

    /** Digits of equal width, so a running clock does not shake. */
    val digits = TextStyle(fontFamily = rubik, fontFeatureSettings = "tnum")
}

@Composable
fun HedTheme(look: Look = Look(), darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val c = remember(look, darkTheme, LocalConfiguration.current) {
        val own = if (!darkTheme) light else if (look.black) black else dark
        if (!look.wallpaper) own else own.from(if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx), darkTheme && look.black)
    }
    val base = if (darkTheme) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.tape, onPrimary = c.background, background = c.background, onBackground = c.ink,
        surface = c.background, onSurface = c.ink, onSurfaceVariant = c.soft, surfaceVariant = c.deck,
        surfaceContainer = c.deck, surfaceContainerLow = c.background, surfaceContainerHigh = c.background, surfaceContainerHighest = c.deck,
        error = c.rec, onError = c.onRec, outline = c.soft, outlineVariant = c.deck,
        secondaryContainer = c.deck, onSecondaryContainer = c.ink,
        inverseSurface = c.ink, inverseOnSurface = c.background, inversePrimary = (if (darkTheme) light else dark).tape,
    )
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = Hed.rubik, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, textDirection = TextDirection.Content)
    val type = Typography(
        headlineMedium = style(26, 32, FontWeight.Bold),
        titleLarge = style(20, 26, FontWeight.Bold),
        titleMedium = style(17, 23, FontWeight.Bold),
        bodyLarge = style(17, 26),
        bodyMedium = style(15, 22),
        bodySmall = style(14, 20),
        labelLarge = style(18, 24, FontWeight.Bold),
        labelMedium = style(14, 18),
    )
    CompositionLocalProvider(local provides c, localLook provides look) {
        MaterialTheme(colorScheme = scheme, typography = type) { CompositionLocalProvider(LocalContentColor provides c.ink, content = content) }
    }
}
