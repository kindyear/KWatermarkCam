package cn.kindyear.kwatermarkcam.feature.settings

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel

/** Keep the settings list and appearance layers only while this destination is alive. */
@Composable
internal fun SettingsStack(vm: CameraViewModel, back: () -> Unit, navigate: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var prepared by remember { mutableStateOf(open) }
    val sign =
        if (androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl) -1
        else 1
    val close = { open = false }
    val transition = pageTransition(open, false, open, close)
    val progress =
        transition.animateFloat(
            transitionSpec = {
                if (targetState) pageProgress else tween(BackDuration, easing = backEasing)
            },
            label = "Appearance",
        ) {
            if (it) 1f else 0f
        }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val fraction = progress.value
                    translationX = -sign * size.width * (if (fraction == 1f) 1f else .3f * fraction)
                }
                .then(if (open) Modifier.clearAndSetSemantics {} else Modifier)
        ) {
            CompositionLocalProvider(LocalPageActive provides !open) {
                SettingsScreen(vm, back) { route ->
                    if (!open) {
                        if (route == "appearance") {
                            prepared = true
                            open = true
                        } else navigate(route)
                    }
                }
            }
        }
        if (prepared || open) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = sign * size.width * (1f - progress.value) }
                    .then(if (!open) Modifier.clearAndSetSemantics {} else Modifier)
            ) {
                CompositionLocalProvider(LocalPageActive provides open) {
                    SettingsScreen(vm, close, "appearance", navigate)
                }
            }
        }
    }
}
