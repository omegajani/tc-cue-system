package com.qlyst.shared.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qlyst.shared.Cue
import com.qlyst.shared.res.Res
import com.qlyst.shared.res.lexend
import org.jetbrains.compose.resources.Font

/** Farben der bisherigen iOS-App (Systemfarben im dunklen Modus). */
internal object Colors {
    val orange = Color(0xFFFF9F0A)
    val green = Color(0xFF30D158)
    val yellow = Color(0xFFFFD60A)
    val red = Color(0xFFFF453A)
    val teal = Color(0xFF40CBE0)
    val blue = Color(0xFF0A84FF)
    val secondary = Color(0xFF9A9AA2)
    val card = Color(0xFF1D1D21)
}

internal val Cue.uiColor: Color get() = parseColor(color)

private fun parseColor(hex: String): Color {
    val value = hex.trim().removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16) ?: return Colors.orange
    return Color(0xFF000000 or value)
}

private val LocalLexend = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

@Composable
internal fun QLystTheme(content: @Composable () -> Unit) {
    val lexend = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
            Font(Res.font.lexend, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
        },
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Colors.orange, onPrimary = Color.Black,
            background = Color.Black, surface = Color.Black, surfaceContainer = Colors.card,
            secondaryContainer = Color(0xFF40260C), onSecondaryContainer = Colors.orange,
            onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Colors.secondary,
            error = Colors.red,
        ),
    ) {
        CompositionLocalProvider(
            LocalLexend provides lexend,
            LocalTextStyle provides TextStyle(fontFamily = lexend, color = Color.White),
            content = content,
        )
    }
}

/** Text in der Hausschrift. */
@Composable
internal fun Label(
    text: String,
    size: Int,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    color: Color = Color.White,
    maxLines: Int = Int.MAX_VALUE,
    tracking: Double = 0.0,
    align: TextAlign? = null,
    strike: Boolean = false,
) = Text(
    text, modifier, color = color, fontSize = size.sp, fontWeight = weight, fontFamily = LocalLexend.current,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis, letterSpacing = tracking.sp, textAlign = align,
    lineHeight = (size * 1.28).sp, textDecoration = if (strike) TextDecoration.LineThrough else null,
)

/** Timecodes und Zähler: feste Ziffernbreite, damit nichts springt. */
@Composable
internal fun Mono(
    text: String, size: Int, modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Medium, color: Color = Color.White,
) = Text(
    text, modifier, color = color, fontSize = size.sp, fontWeight = weight,
    fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false,
)

internal fun Modifier.card(radius: Dp, fill: Color = Colors.card, border: Color? = null): Modifier {
    val shape = RoundedCornerShape(radius)
    val filled = background(fill, shape)
    return if (border == null) filled else filled.border(BorderStroke(1.dp, border), shape)
}

/** Material Symbols (Apache 2.0). Nur die gebrauchten, statt der ganzen Sammlung. */
internal object Icons {
    val ear = icon("M17,20c-0.29,0 -0.56,-0.06 -0.76,-0.15 -0.71,-0.37 -1.21,-0.88 -1.71,-2.38 -0.51,-1.56 -1.47,-2.29 -2.39,-3 -0.79,-0.61 -1.61,-1.24 -2.32,-2.53C9.29,10.98 9,9.93 9,9c0,-2.8 2.2,-5 5,-5s5,2.2 5,5h2c0,-3.93 -3.07,-7 -7,-7S7,5.07 7,9c0,1.26 0.38,2.65 1.07,3.9 0.91,1.65 1.98,2.48 2.85,3.15 0.81,0.62 1.39,1.07 1.71,2.05 0.6,1.82 1.37,2.84 2.73,3.55 0.51,0.23 1.07,0.35 1.64,0.35 2.21,0 4,-1.79 4,-4h-2c0,1.1 -0.9,2 -2,2zM7.64,2.64L6.22,1.22C4.23,3.21 3,5.96 3,9s1.23,5.79 3.22,7.78l1.41,-1.41C6.01,13.74 5,11.49 5,9s1.01,-4.74 2.64,-6.36zM11.5,9c0,1.38 1.12,2.5 2.5,2.5s2.5,-1.12 2.5,-2.5 -1.12,-2.5 -2.5,-2.5 -2.5,1.12 -2.5,2.5z")
    val checked = icon("M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM10,17l-5,-5 1.41,-1.41L10,14.17l7.59,-7.59L19,8l-9,9z")
    val unchecked = icon("M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z")
    val expand = icon("M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z")
    val live = icon("M7.76,16.24C6.67,15.16 6,13.66 6,12s0.67,-3.16 1.76,-4.24l1.42,1.42C8.45,9.9 8,10.9 8,12c0,1.1 0.45,2.1 1.17,2.83L7.76,16.24zM16.24,16.24C17.33,15.16 18,13.66 18,12s-0.67,-3.16 -1.76,-4.24l-1.42,1.42C15.55,9.9 16,10.9 16,12c0,1.1 -0.45,2.1 -1.17,2.83L16.24,16.24zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2s2,-0.9 2,-2S13.1,10 12,10zM20,12c0,2.21 -0.9,4.21 -2.35,5.65l1.42,1.42C20.88,17.26 22,14.76 22,12s-1.12,-5.26 -2.93,-7.07l-1.42,1.42C19.1,7.79 20,9.79 20,12zM6.35,6.35L4.93,4.93C3.12,6.74 2,9.24 2,12s1.12,5.26 2.93,7.07l1.42,-1.42C4.9,16.21 4,14.21 4,12S4.9,7.79 6.35,6.35z")
    val settings = icon("M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94 0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z")

    private fun icon(path: String) = ImageVector.Builder("", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.White)).build()
}
