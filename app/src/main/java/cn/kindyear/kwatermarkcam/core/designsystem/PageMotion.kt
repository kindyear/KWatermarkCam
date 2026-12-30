package cn.kindyear.kwatermarkcam.core.designsystem

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val pageSlide = tween<IntOffset>(430, easing = Easing(::pushFraction))
internal val pageProgress = tween<Float>(430, easing = Easing(::pushFraction))

// Use the same spec during seek, cancellation and commit so lifting a finger cannot change
// geometry.
internal val backEasing = androidx.compose.animation.core.CubicBezierEasing(.25f, .32f, .5f, 1f)
internal const val BackDuration = 310
private val backSlide = tween<IntOffset>(BackDuration, easing = backEasing)
internal val returnEnter = slideInHorizontally(backSlide) { -it * 3 / 10 }
internal val returnExit = slideOutHorizontally(backSlide) { it }

internal fun pageChange(forward: Boolean): ContentTransform {
    val enter = if (forward) slideInHorizontally(pageSlide) { it } else returnEnter
    val exit = if (forward) slideOutHorizontally(pageSlide) { -it * 3 / 10 } else returnExit
    return ContentTransform(
        enter,
        exit,
        targetContentZIndex = if (forward) 1f else -1f,
        sizeTransform = null,
    )
}

/** Local detail pages follow the same gesture as NavHost. Commit navigation only on release. */
@Composable
internal fun <T> pageTransition(
    current: T,
    previous: T,
    canPop: Boolean,
    pop: () -> Unit,
): Transition<T> {
    val state = remember { SeekableTransitionState(current) }
    val transition = rememberTransition(state, label = "Page")
    val scope = rememberCoroutineScope()
    LaunchedEffect(current) {
        if (state.currentState != current || state.targetState != current) state.animateTo(current)
    }
    PredictiveBackHandler(enabled = canPop) { events ->
        try {
            events.collect { event -> state.seekTo(event.progress.coerceIn(0f, 1f), previous) }
            pop()
        } catch (cancelled: CancellationException) {
            scope.launch { state.animateTo(current) }
            throw cancelled
        }
    }
    return transition
}
