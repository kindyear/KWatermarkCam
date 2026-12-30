package cn.kindyear.kwatermarkcam.core.designsystem

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import cn.kindyear.kwatermarkcam.R
import kotlin.math.roundToInt

@Composable
fun Glyph(id: Int, label: String? = null, size: Int = 21, tint: Color = LocalContentColor.current) =
    Icon(painterResource(id), label, Modifier.size(size.dp), tint)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageScaffold(
    title: String,
    back: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    SystemBarContrast()
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = back) {
                        Glyph(R.drawable.lucide_arrow_left, stringResource(R.string.back), 23)
                    }
                },
                actions = actions,
                expandedHeight = 58.dp,
            )
        },
        content = content,
    )
}

@Composable
fun JournalPage(
    title: String,
    back: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    PageScaffold(title, back, actions) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(scroll)
                .padding(16.dp, 10.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = content,
        )
    }
}

@Composable
fun SectionLabel(title: String) =
    Text(
        title,
        Modifier.padding(start = 5.dp, top = 16.dp, bottom = 3.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )

private val LocalInEntryGroup = staticCompositionLocalOf { false }

@Composable
fun EntryGroup(content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalInEntryGroup provides true) {
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
private fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val factor =
        animateFloatAsState(
            if (pressed) .975f else 1f,
            spring(dampingRatio = .82f, stiffness = if (pressed) 1100f else 480f),
            label = "Press",
        )
    return graphicsLayer {
        scaleX = factor.value
        scaleY = factor.value
    }
}

@Composable
fun Modifier.toolPress(enabled: Boolean, click: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressFeedback(source)
        .clip(CircleShape)
        .clickable(
            interactionSource = source,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = click,
        )
}

@Composable
fun Entry(
    icon: Int,
    title: String,
    hint: String = "",
    hero: Boolean = false,
    end: (@Composable () -> Unit)? = null,
    click: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        if (click == null) Modifier.fillMaxWidth()
        else Modifier.fillMaxWidth().pressFeedback(interaction),
        shape =
            when {
                hero -> MaterialTheme.shapes.extraLarge
                LocalInEntryGroup.current -> RoundedCornerShape(5.dp)
                else -> MaterialTheme.shapes.large
            },
        color = if (hero) colors.secondaryContainer else colors.surfaceContainer,
        contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.then(
                    if (click != null)
                        Modifier.clickable(
                            interactionSource = interaction,
                            indication = LocalIndication.current,
                            onClick = click,
                        )
                    else Modifier
                )
                .heightIn(min = if (hero) 102.dp else 62.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(if (hero) 52.dp else 36.dp)
                    .background(
                        if (hero) LocalAccent.current else colors.surfaceContainerHigh,
                        if (hero) MaterialTheme.shapes.large else RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(icon, size = if (hero) 26 else 20, tint = if (hero) Ink else colors.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style =
                        if (hero) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleMedium,
                )
                if (hint.isNotBlank())
                    Text(
                        hint,
                        Modifier.padding(top = 2.dp),
                        style =
                            if (hero) MaterialTheme.typography.bodyMedium
                            else MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
            }
            if (end != null) end()
            else if (click != null) Glyph(R.drawable.lucide_chevron_right, size = 17)
        }
    }
}

@Composable
fun Action(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fill: Color = LocalAccent.current,
    ink: Color = Ink,
    click: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = click,
        interactionSource = interaction,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp).pressFeedback(interaction),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun ToggleEntry(
    icon: Int,
    title: String,
    hint: String,
    checked: Boolean,
    enabled: Boolean = true,
    change: (Boolean) -> Unit,
) {
    Entry(
        icon,
        title,
        hint,
        end = {
            Switch(
                checked,
                change,
                enabled = enabled,
                colors =
                    SwitchDefaults.colors(
                        checkedTrackColor = LocalAccent.current,
                        checkedThumbColor = Ink,
                        uncheckedBorderColor = Color.Transparent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xff9da2a8),
                    ),
            )
        },
        click = if (enabled) ({ change(!checked) }) else null,
    )
}

@Composable
fun Segments(labels: List<String>, selected: Int, change: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (labels.isEmpty()) return
    val rtl =
        androidx.compose.ui.platform.LocalLayoutDirection.current ==
            androidx.compose.ui.unit.LayoutDirection.Rtl
    val drag = remember(labels.size, rtl) { mutableFloatStateOf(Float.NaN) }
    val commit by rememberUpdatedState(change)
    val current by rememberUpdatedState(selected.coerceIn(labels.indices))
    Box(Modifier.fillMaxWidth().graphicsLayer()) {
        Box(Modifier.matchParentSize().background(colors.surfaceContainerHighest, CircleShape))
        Box(
            Modifier.fillMaxWidth().padding(4.dp).pointerInput(labels.size, rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cell = size.width.toFloat() / labels.size
                    if (cell <= 0f) return@awaitEachGesture
                    val sign = if (rtl) -1f else 1f
                    val origin = current.toFloat()
                    val under = (if (rtl) size.width - down.position.x else down.position.x) / cell
                    if (under.toInt() != current) return@awaitEachGesture
                    val reach = 12.dp.toPx() / cell
                    fun follow(x: Float) {
                        drag.floatValue =
                            (origin + sign * (x - down.position.x) / cell).coerceIn(
                                -reach,
                                labels.lastIndex + reach,
                            )
                    }
                    drag.floatValue = origin
                    try {
                        val first =
                            awaitHorizontalTouchSlopOrCancellation(down.id) { event, _ ->
                                follow(event.position.x)
                                event.consume()
                            } ?: return@awaitEachGesture
                        val released =
                            horizontalDrag(first.id) {
                                follow(it.position.x)
                                it.consume()
                            }
                        if (released) {
                            val next = drag.floatValue.roundToInt().coerceIn(labels.indices)
                            if (next != current) commit(next)
                        }
                    } finally {
                        drag.floatValue = Float.NaN
                    }
                }
            }
        ) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth(1f / labels.size)
                        .movingLens(current, drag)
                        .background(colors.surfaceContainer, CircleShape)
                )
            }
            Row(
                Modifier.fillMaxWidth().selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labels.forEachIndexed { i, s ->
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    val ink =
                        animateFloatAsState(
                            if (i != selected && pressed) .28f else 1f,
                            spring(1f, 169f),
                            label = "Lens label",
                        )
                    Box(
                        Modifier.weight(1f)
                            .clip(CircleShape)
                            .selectable(
                                selected = selected == i,
                                interactionSource = source,
                                indication = null,
                                role = Role.RadioButton,
                                onClick = { change(i) },
                            )
                            .heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            s,
                            Modifier.graphicsLayer { alpha = ink.value },
                            style = MaterialTheme.typography.titleSmall,
                            color = if (i == selected) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Close the overlay before mutating the underlying list or leaving an editor. */
@Composable
fun Confirm(
    title: String,
    body: String,
    accept: String,
    dismiss: () -> Unit,
    icon: Int = R.drawable.lucide_trash_2,
    reset: Boolean = false,
    confirm: () -> Unit,
) {
    val transition = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf(false) }
    fun close(ok: Boolean) {
        if (!closing) {
            accepted = ok
            closing = true
            transition.targetState = false
        }
    }
    LaunchedEffect(closing, transition.isIdle) {
        if (closing && transition.isIdle) {
            if (accepted) confirm() else dismiss()
        }
    }
    Dialog(onDismissRequest = { close(false) }) {
        AnimatedVisibility(
            transition,
            enter =
                fadeIn(tween(175)) +
                    scaleIn(spring(dampingRatio = 1f, stiffness = 525f), initialScale = 1.16f),
            exit = fadeOut(tween(155)),
        ) {
            val c = MaterialTheme.colorScheme
            Column(
                Modifier.widthIn(max = 368.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(c.surfaceContainer, MaterialTheme.shapes.extraLarge)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(42.dp)
                            .background(
                                if (reset) LocalAccent.current.copy(alpha = .24f)
                                else c.errorContainer,
                                MaterialTheme.shapes.small,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(icon, tint = if (reset) c.primary else c.error)
                    }
                    Text(title, style = MaterialTheme.typography.titleLarge, color = c.onSurface)
                }
                Text(body, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Action(
                        stringResource(R.string.cancel),
                        modifier = Modifier.weight(1f),
                        fill = c.surfaceContainerHighest,
                        ink = c.onSurface,
                    ) {
                        close(false)
                    }
                    Action(
                        accept,
                        modifier = Modifier.weight(1f),
                        fill = if (reset) LocalAccent.current else c.error,
                        ink = if (reset) Ink else c.onError,
                    ) {
                        close(true)
                    }
                }
            }
        }
    }
}

internal val LocalPageActive = compositionLocalOf { true }

/** The currently resumed surface owns system icon contrast, including unsaved theme previews. */
@Composable
fun SystemBarContrast() {
    if (!LocalPageActive.current) return
    val host = LocalActivity.current ?: return
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.surface.luminance() > .5f
    androidx.lifecycle.compose.LifecycleResumeEffect(host, light) {
        WindowCompat.getInsetsController(host.window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        onPauseOrDispose {}
    }
}
