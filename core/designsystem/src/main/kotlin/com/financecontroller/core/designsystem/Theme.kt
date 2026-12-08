package com.financecontroller.core.designsystem

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One UI dark palette: pitch-black canvas, tone-on-tone cards, Samsung accent blue. */
object OneUi {
    val Black = Color(0xFF000000)
    val Background = Color(0xFF0B0C0E)
    val Surface = Color(0xFF18191D)
    val SurfaceHigh = Color(0xFF22242A)
    /** The lifted panel under the entry buttons on Home: a shade above the black background. */
    val Sheet = Color(0xFF111216)
    val Outline = Color(0xFF2C2F36)
    val Accent = Color(0xFF2D7BFF)
    val OnSurface = Color(0xFFF2F3F5)
    val OnSurfaceDim = Color(0xFF9BA1AB)
    val Positive = Color(0xFF36C28B)
    val Negative = Color(0xFFFF5C5C)
    val Warning = Color(0xFFFFB547)
    val Impulse = Color(0xFFFF4F9A)

    val CardRadius: Dp = 26.dp
    val CardShape: Shape = squircle(CardRadius)
    val ChipShape: Shape = squircle(18.dp)
}

/**
 * Continuous-curvature corner in the One UI style: the curve starts earlier than a circular arc
 * of the same radius and eases into the straight edge.
 */
fun squircle(radius: Dp): Shape = SquircleShape(radius)

private class SquircleShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }
        val reach = minOf(r * 1.28f, size.minDimension / 2f)
        val handle = reach * 0.62f
        val path = Path().apply {
            moveTo(reach, 0f)
            lineTo(size.width - reach, 0f)
            cubicTo(size.width - reach + handle, 0f, size.width, reach - handle, size.width, reach)
            lineTo(size.width, size.height - reach)
            cubicTo(size.width, size.height - reach + handle, size.width - reach + handle, size.height, size.width - reach, size.height)
            lineTo(reach, size.height)
            cubicTo(reach - handle, size.height, 0f, size.height - reach + handle, 0f, size.height - reach)
            lineTo(0f, reach)
            cubicTo(0f, reach - handle, reach - handle, 0f, reach, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}

private fun oneUiColors(accent: Color): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = Color.White,
    primaryContainer = accent.copy(alpha = 0.22f),
    onPrimaryContainer = OneUi.OnSurface,
    secondary = accent,
    onSecondary = Color.White,
    secondaryContainer = OneUi.SurfaceHigh,
    onSecondaryContainer = OneUi.OnSurface,
    background = OneUi.Black,
    onBackground = OneUi.OnSurface,
    surface = OneUi.Surface,
    onSurface = OneUi.OnSurface,
    surfaceVariant = OneUi.SurfaceHigh,
    onSurfaceVariant = OneUi.OnSurfaceDim,
    surfaceContainer = OneUi.Surface,
    surfaceContainerHigh = OneUi.SurfaceHigh,
    surfaceContainerHighest = OneUi.SurfaceHigh,
    surfaceContainerLow = OneUi.Background,
    surfaceContainerLowest = OneUi.Black,
    outline = OneUi.Outline,
    outlineVariant = OneUi.Outline,
    error = OneUi.Negative,
    onError = Color.White,
)

private val oneUiTypography = Typography(
    displayLarge = TextStyle(fontSize = 52.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
    displayMedium = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun FinanceTheme(dynamicAccent: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val accent = if (dynamicAccent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context).primary
    } else {
        OneUi.Accent
    }
    MaterialTheme(
        colorScheme = oneUiColors(accent),
        typography = oneUiTypography,
        shapes = Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            large = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(30.dp),
        ),
        content = content,
    )
}
