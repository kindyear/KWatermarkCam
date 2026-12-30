package cn.kindyear.kwatermarkcam.core.designsystem

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collect

/** Only the layer observes frame changes. The gesture and the labels keep their layout. */
@Composable
internal fun Modifier.movingLens(
    index: Int,
    touch: State<Float>? = null,
    compact: Boolean = false,
): Modifier {
    val target = rememberUpdatedState(index)
    val motion = remember { LensMotion(index.toFloat()) }
    val revision = remember { mutableIntStateOf(0) }
    val width = remember { floatArrayOf(if (compact) 36f else 108f) }
    LaunchedEffect(motion, touch) {
        val duration = currentCoroutineContext()[MotionDurationScale]
        // Wake only for a new goal. While already moving, sample the latest goal each frame.
        snapshotFlow {
                (touch?.value?.takeIf { it.isFinite() } ?: target.value.toFloat()) to
                    (touch?.value?.isFinite() == true)
            }
            .collect { (goal, held) ->
                if (goal == motion.x && motion.lift == (if (held) 1f else 0f)) return@collect
                var last = 0L
                do {
                    val moving = withFrameNanos { now ->
                        val finger = touch?.value ?: Float.NaN
                        val requested = if (finger.isFinite()) finger else target.value.toFloat()
                        val scale = duration?.scaleFactor ?: 1f
                        val seconds = if (last == 0L) 0f else (now - last) * 1e-9f
                        last = now
                        val active =
                            if (scale <= 0f) {
                                motion.reset(requested)
                                false
                            } else
                                motion.advance(
                                    requested,
                                    finger.isFinite(),
                                    width[0],
                                    seconds / scale,
                                )
                        revision.intValue++
                        active
                    }
                } while (moving)
            }
    }
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    return graphicsLayer {
        revision.intValue
        width[0] = size.width / density
        val raised = motion.lift
        val stretch = 1f + motion.stretch
        val dx = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
        translationX = dx * size.width * motion.x
        scaleX = (1f + raised * (if (compact) .09f else .14f)) * stretch
        scaleY = (1f + raised * (if (compact) .09f else .22f)) / stretch
    }
}
