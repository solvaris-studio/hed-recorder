package app.hed.design

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG AA: 4.5 for text, 3 for shapes that carry a meaning. */
class ContrastTest {
    private fun ratio(a: Color, b: Color): Float {
        val x = a.compositeOver(b).luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return maxOf(x, y) / minOf(x, y)
    }

    private fun check(name: String, least: Float, on: Color, under: Color) = ratio(on, under).let { assertTrue("$name: $it", it >= least) }

    @Test fun `text and buttons can be read in every theme`() {
        // The colors of a real wallpaper cannot be checked here. These three use the plain schemes of Material in their place.
        val wallpaper = listOf(
            "light plain scheme" to light.from(lightColorScheme(), false), "dark plain scheme" to dark.from(darkColorScheme(), false),
            "black plain scheme" to black.from(darkColorScheme(), true),
        )
        for ((theme, c) in listOf("light" to light, "dark" to dark, "black" to black) + wallpaper) {
            for ((under, b) in listOf("background" to c.background, "deck" to c.deck)) {
                for ((what, t) in listOf("ink" to c.ink, "soft" to c.soft, "tape" to c.tape, "mark" to c.mark, "rec" to c.rec)) check("$theme $what on $under", 4.5f, t, b)
                check("$theme unplayed wave on $under", 3f, c.tape.copy(alpha = UNPLAYED), b)
            }
            check("$theme button", 4.5f, c.onRec, c.rec)
            check("$theme main button", 4.5f, c.background, c.tape)
            check("$theme wave", 3f, c.tape, c.deck)
            check("$theme head", 3f, c.rec, c.deck)
        }
    }
}
