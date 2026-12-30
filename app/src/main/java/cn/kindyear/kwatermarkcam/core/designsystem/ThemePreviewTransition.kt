package cn.kindyear.kwatermarkcam.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer

/** Retain only the settings preview's previous display list while blending into a new palette. */
@Composable
fun ThemePreviewTransition(
    mode: String,
    dynamic: Boolean,
    index: Int,
    content: @Composable () -> Unit,
) {
    val layer = rememberGraphicsLayer()
    val alpha = remember(mode, dynamic, index) { Animatable(if (layer.size.width > 0) 1f else 0f) }
    LaunchedEffect(alpha) { if (alpha.value > 0f) alpha.animateTo(0f, tween(190)) }
    Box(
        Modifier.drawWithContent {
            if (
                alpha.value == 0f ||
                    layer.size.width != size.width.toInt() ||
                    layer.size.height != size.height.toInt()
            ) {
                layer.alpha = 1f
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else {
                drawContent()
                layer.alpha = alpha.value
                drawLayer(layer)
            }
        }
    ) {
        content()
    }
}
