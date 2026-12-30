package cn.kindyear.kwatermarkcam.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xff111315)
val Panel = Color(0xff292c30)
val Paper = Color(0xfff4f5f6)
val Accents =
    listOf(
        Color(0xffffda47),
        Color(0xff82bfff),
        Color(0xff71dec3),
        Color(0xffff9c79),
        Color(0xffc6a6ff),
        Color(0xffff9ebc),
    )
private val appShapes =
    Shapes(
        RoundedCornerShape(8.dp),
        RoundedCornerShape(12.dp),
        RoundedCornerShape(15.dp),
        RoundedCornerShape(20.dp),
        RoundedCornerShape(26.dp),
    )
private val appTypography =
    Typography(
        titleLarge =
            androidx.compose.ui.text.TextStyle(
                fontSize = 18.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
            ),
        titleMedium =
            androidx.compose.ui.text.TextStyle(
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
            ),
    )
val LocalAccent = staticCompositionLocalOf { Accents.first() }

/** Keep light accent fills distinct from readable text and focus colors. */
@Composable
fun accentColor(dynamic: Boolean, index: Int): Color =
    if (dynamic && Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(LocalContext.current).primary
    else Accents.getOrElse(index) { Accents.first() }

@Composable
fun WatermarkTheme(
    mode: String = "system",
    dynamic: Boolean = false,
    index: Int = 0,
    content: @Composable () -> Unit,
) {
    val dark =
        when (mode) {
            "light" -> false
            "dark" -> true
            else -> isSystemInDarkTheme()
        }
    val accent = accentColor(dynamic, index)
    val context = LocalContext.current
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val base =
        remember(dark, dynamic, context, config) {
            if (dynamic && Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark)
                darkColorScheme(
                    surface = Ink,
                    background = Ink,
                    onSurface = Color.White,
                    onBackground = Color.White,
                    surfaceContainerLowest = Panel,
                    surfaceContainer = Panel,
                    surfaceContainerLow = Panel,
                    surfaceContainerHigh = Color(0xff35383c),
                    surfaceContainerHighest = Color(0xff414449),
                    onSurfaceVariant = Color(0xffbcbfc4),
                    outlineVariant = Color(0xff474a4e),
                    error = Color(0xffff9189),
                )
            else
                lightColorScheme(
                    surface = Paper,
                    background = Paper,
                    onSurface = Ink,
                    onBackground = Ink,
                    surfaceContainerLowest = Color.White,
                    surfaceContainer = Color.White,
                    surfaceContainerLow = Color.White,
                    surfaceContainerHigh = Color.White,
                    surfaceContainerHighest = Color(0xffe6e8ea),
                    onSurfaceVariant = Color(0xff656a70),
                    outlineVariant = Color(0xffdadde1),
                    error = Color(0xffb52d29),
                )
        }
    val container = base.surfaceContainer
    val colors =
        remember(base, accent, dark) {
            base.copy(
                surfaceContainerHigh = lerp(container, accent, if (dark) .14f else .09f),
                primary = if (dark) accent else lerp(accent, Ink, .62f),
                onPrimary = if (dark) Ink else Color.White,
                primaryContainer = accent,
                onPrimaryContainer = Ink,
                secondaryContainer = lerp(container, accent, if (dark) .20f else .32f),
                onSecondaryContainer = base.onSurface,
                secondary = if (dark) accent else Ink,
                onSecondary = if (dark) Ink else Color.White,
            )
        }
    CompositionLocalProvider(LocalAccent provides accent) {
        MaterialTheme(colors, appShapes, appTypography, content = content)
    }
}

@Composable
fun ViewfinderTheme(content: @Composable () -> Unit) {
    val a = LocalAccent.current
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                surface = Ink,
                background = Ink,
                onSurface = Color.White,
                onBackground = Color.White,
                surfaceContainerLow = Ink,
                surfaceContainer = Panel,
                surfaceContainerHigh = Panel,
                surfaceContainerHighest = Panel,
                primary = a,
                onPrimary = Ink,
                primaryContainer = a,
                onPrimaryContainer = Ink,
                secondaryContainer = a,
                onSecondaryContainer = Ink,
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
