package app

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import app.res.*
import org.jetbrains.compose.resources.Font

/* JARVIS's design, with the values of its globals.css: dark only, one step lighter for each layer. */
object C {
    val canvas = Color(0xFF090909)
    val card = Color(0xFF141414)
    val raised = Color(0xFF1C1C1C)
    val hover = Color(0xFF262626)
    val line = Color(0xFF262626)
    val soft = Color(0xFF1A1A1A)
    val ink = Color.White
    val muted = Color(0xFF999999)
    val link = Color(0xFF0099FF)
    val good = Color(0xFF22C55E)
    val warn = Color(0xFFFF7A3D)
    val bad = Color(0xFFFF5577)
    val violet = Color(0xFF6A4CF5)
    val magenta = Color(0xFFD44DF0)

    /** Floating controls: see-through over the pictures of Tools, solid everywhere else. */
    val chrome = Color(0xB82E2E2E)
    val pill = Color(0xFF303030)
    val shade = Color(0xB3000000)
}

/** A slow start-free curve that all of JARVIS's movements share. */
val EASE = CubicBezierEasing(.22f, .9f, .28f, 1f)

/** The coloured cards. The light comes from the top right corner. */
enum class Tone(private vararg val stops: Pair<Float, Color>) {
    VIOLET(0f to Color(0xFF6A4CF5), .4f to Color(0xFF4A30C4), 1f to Color(0xFF1D1258)),
    CORAL(0f to Color(0xFFFF5577), .4f to Color(0xFFA82A45), 1f to Color(0xFF460F1C));

    val brush: Brush = object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            // An ellipse of 120% × 140%, drawn as a circle that fits the longer side.
            val radius = maxOf(size.width * 1.2f, size.height * 1.4f).coerceAtLeast(1f)
            return RadialGradientShader(Offset(size.width, 0f), radius, stops.map { it.second }, stops.map { it.first })
        }
    }
}

@Immutable
class Type(body: FontFamily, display: FontFamily, mono: FontFamily, private val joined: Boolean) {
    private fun space(em: Float): TextUnit = if (joined) 0.em else em.em

    /** Page titles. Use [pageTitle] for the size that fits the window. */
    val hero = TextStyle(C.ink, 85.sp, FontWeight.Medium, fontFamily = display, letterSpacing = space(-.05f), lineHeight = 81.sp)
    val heading = hero.copy(fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = space(-.031f))
    val group = hero.copy(fontSize = 24.sp, lineHeight = 31.sp, letterSpacing = space(-.01f))
    val title = TextStyle(C.ink, 22.sp, FontWeight.Bold, fontFamily = body, fontFeatureSettings = INTER, letterSpacing = space(-.036f), lineHeight = 26.4.sp)
    val body = TextStyle(C.ink, 15.sp, FontWeight.Normal, fontFamily = body, fontFeatureSettings = INTER, letterSpacing = space(-.01f), lineHeight = if (joined) 22.sp else 19.5.sp)
    val large = this.body.copy(fontSize = 18.sp, lineHeight = 23.4.sp)
    val strong = this.body.copy(fontWeight = FontWeight.Medium)
    val row = this.body.copy(fontSize = 14.sp, lineHeight = 19.6.sp)
    val small = this.body.copy(fontSize = 13.sp, lineHeight = 15.6.sp)
    val button = this.body.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val code = TextStyle(C.ink, 13.5.sp, fontFamily = mono, lineHeight = 19.sp)

    fun pageTitle(window: Dp) = (window.value * .11f).coerceIn(44f, 85f).let { hero.copy(fontSize = it.sp, lineHeight = (it * .95f).sp) }
}

/** The letter shapes that JARVIS chose from Inter. */
private const val INTER = "\"cv01\", \"cv05\", \"cv09\", \"cv11\", \"ss03\", \"ss07\", \"dlig\""

private val LocalType = staticCompositionLocalOf<Type> { error("no theme") }
val T: Type @Composable @ReadOnlyComposable get() = LocalType.current

/** Width of the window. */
val LocalWindow = compositionLocalOf { 1280.dp }

@Composable
private fun variable(font: org.jetbrains.compose.resources.FontResource) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(font, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val body = variable(Res.font.inter)
    val display = variable(Res.font.mona_sans)
    val mono = FontFamily(Font(Res.font.plex_mono))
    val type = remember(body, display, mono, joinedScript) { Type(body, display, mono, joinedScript) }
    val colors = darkColorScheme(
        primary = C.ink, onPrimary = Color.Black, background = C.canvas, onBackground = C.ink, surface = C.card, onSurface = C.ink,
        surfaceVariant = C.raised, onSurfaceVariant = C.muted, surfaceContainer = C.raised, surfaceContainerHigh = C.raised, surfaceContainerHighest = C.raised,
        outline = C.line, outlineVariant = C.line, error = C.bad, secondaryContainer = C.hover, onSecondaryContainer = C.ink,
    )
    CompositionLocalProvider(
        LocalType provides type, LocalTextSelectionColors provides TextSelectionColors(C.link, C.link.copy(alpha = .4f)),
        LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography.copy(bodyLarge = type.body, bodyMedium = type.body, labelLarge = type.button), content = content)
    }
}

val gap = 15.dp
