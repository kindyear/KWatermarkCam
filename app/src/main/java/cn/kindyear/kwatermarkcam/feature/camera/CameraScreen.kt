package cn.kindyear.kwatermarkcam.feature.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.*
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.camera.CameraController
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.core.storage.PhotoRepository
import cn.kindyear.kwatermarkcam.domain.model.*
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(vm: CameraViewModel, navigate: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ui by vm.ui.collectAsStateWithLifecycle()
    val capture by vm.capture.collectAsStateWithLifecycle()
    // Pinch zoom produces frequent values. Only a change of active stop affects the UI.
    val device = vm.camera.state.collectAsStateWithLifecycle()
    val hardware by
        remember(device) {
            derivedStateOf(structuralEqualityPolicy()) {
                val state = device.value
                state.copy(
                    zoom =
                        state.zoomStops.firstOrNull { kotlin.math.abs(it - state.zoom) < .05f }
                            ?: 0f
                )
            }
        }
    val enterpriseMode by vm.enterpriseState.collectAsStateWithLifecycle()
    cn.kindyear.kwatermarkcam.feature.settings.EnterpriseVersionDialog(enterpriseMode)
    val context = LocalContext.current
    var permission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    SystemBarContrast()
    var discardPending by remember { mutableStateOf(false) }
    var rebind by remember { mutableIntStateOf(0) }
    val cameraPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            permission = it
        }
    val permissionRefresh =
        cn.kindyear.kwatermarkcam.core.permissions.LocalPermissionRefresh.current
    LaunchedEffect(permissionRefresh) {
        permission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        vm.refreshLocation()
    }
    LifecycleResumeEffect(Unit) {
        permission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        vm.foreground(true)
        onPauseOrDispose { vm.foreground(false) }
    }
    var lensPicker by remember { mutableStateOf(false) }
    val issue by vm.enterpriseIssue.collectAsStateWithLifecycle()
    if (lensPicker)
        CameraLensSheet(hardware, { lensPicker = false }) {
            vm.camera.selectLens(it)
            lensPicker = false
        }

    if (!permission && capture.pending == null) {
        Column(
            Modifier.fillMaxSize()
                .background(colors.surface)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Entry(
                Art.lucide_camera,
                stringResource(R.string.journal_camera_needed),
                stringResource(R.string.journal_camera_purpose),
                hero = true,
            )
            Entry(
                Art.lucide_info,
                stringResource(R.string.journal_camera_denied),
                stringResource(R.string.camera_permission_body),
            )
            Entry(Art.lucide_image, stringResource(R.string.journal_camera_gallery)) {
                navigate("gallery")
            }
            Entry(Art.lucide_folder_open, stringResource(R.string.content_preset_label)) {
                navigate("preset-picker")
            }
            Entry(Art.lucide_settings, stringResource(R.string.settings)) { navigate("settings") }
            Action(stringResource(R.string.grant_camera)) {
                cameraPermission.launch(Manifest.permission.CAMERA)
            }
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + context.packageName),
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.open_settings))
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().background(colors.surface).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    vm.text(
                        "flash",
                        when (ui.settings.flash) {
                            "off" -> "on"
                            "on" -> "auto"
                            else -> "off"
                        },
                    )
                },
                enabled = hardware.hasFlash && !capture.controlsLocked,
            ) {
                when (ui.settings.flash) {
                    "on" -> Icon(Icons.Default.FlashOn, stringResource(R.string.flash_on))
                    "auto" -> Icon(Icons.Default.FlashAuto, stringResource(R.string.flash_auto))
                    else -> Glyph(Art.lucide_zap_off, stringResource(R.string.flash_off))
                }
            }
            TextButton(
                onClick = { vm.bool("wide", !ui.settings.wideAspect) },
                enabled = !capture.controlsLocked,
                contentPadding = PaddingValues(4.dp),
            ) {
                Text(
                    if (ui.settings.wideAspect) "16:9" else "4:3",
                    color = colors.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (enterpriseMode.enabled)
                Surface(
                    onClick = { navigate("enterprise") },
                    enabled = !capture.controlsLocked,
                    shape = CircleShape,
                    color = LocalAccent.current,
                    contentColor = Ink,
                    modifier = Modifier.weight(1f, false),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph(Art.lucide_building_2, size = 16, tint = Ink)
                        Text(stringResource(R.string.journal_camera_org_mode),
                            style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                }
            IconButton(
                onClick = { vm.bool("grid", !ui.settings.grid) },
                enabled = !capture.controlsLocked,
            ) {
                Glyph(
                    Art.lucide_grid_3x3,
                    stringResource(R.string.grid),
                    tint = if (ui.settings.grid) colors.primary else colors.onSurface,
                )
            }
            IconButton(onClick = { navigate("settings") }, enabled = !capture.controlsLocked) {
                Glyph(Art.lucide_settings, stringResource(R.string.settings))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val landscape =
                androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
            if (landscape)
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    PreviewArea(
                        vm,
                        ui,
                        capture,
                        hardware,
                        permission,
                        rebind,
                        navigate,
                        issue,
                        Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        rebind++
                    }
                    Column(
                        Modifier.width(236.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp)
                    ) {
                        CameraBottom(
                            vm,
                            ui,
                            capture,
                            hardware,
                            navigate,
                            issue == null,
                            { lensPicker = true },
                        )
                    }
                }
            else
                Column(Modifier.fillMaxSize()) {
                    PreviewArea(
                        vm,
                        ui,
                        capture,
                        hardware,
                        permission,
                        rebind,
                        navigate,
                        issue,
                        Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        rebind++
                    }
                }
        }
        // In landscape the controls are beside the preview, leaving the photo unobstructed.
        Box(Modifier.fillMaxWidth()) {
            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            if (
                configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            )
                CameraBottom(
                    vm,
                    ui,
                    capture,
                    hardware,
                    navigate,
                    issue == null,
                    { lensPicker = true },
                )
        }
        AnimatedVisibility(capture.pending != null && !capture.busy) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.recover_title),
                    Modifier.weight(1f),
                    color = colors.onSurface,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = vm::retrySave) { Text(stringResource(R.string.retry_save)) }
                if (
                    capture.pending?.id != capture.lastPhoto?.id &&
                        capture.pending?.let(vm.photoRepository::canDiscard) == true
                )
                    CameraIcon(
                        Icons.Default.DeleteOutline,
                        stringResource(R.string.pending_discard),
                    ) {
                        discardPending = true
                    }
            }
        }
        if (ui.dataError)
            TextButton(
                onClick = vm::loadData,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(stringResource(R.string.retry))
            }
    }
    val pending = capture.pending
    var showFailure by rememberSaveable(pending?.id) { mutableStateOf(true) }
    if (pending != null && !capture.busy && showFailure) {
        val recorded = capture.lastPhoto?.id == pending.id
        ModalBottomSheet(
            onDismissRequest = { showFailure = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val preview by
                    produceState<android.graphics.Bitmap?>(null, pending.id) {
                        value = vm.photoRepository.pendingPreview(pending)
                    }
                preview?.let {
                    Image(
                        it.asImageBitmap(),
                        null,
                        Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
                Entry(
                    Art.lucide_triangle_alert,
                    if (recorded) stringResource(R.string.journal_camera_published)
                    else stringResource(R.string.journal_camera_unsaved),
                    if (recorded) stringResource(R.string.journal_camera_record_retry)
                    else stringResource(R.string.journal_camera_retry_hint),
                )
                Action(stringResource(R.string.retry_save), click = vm::retrySave)
                if (!recorded && vm.photoRepository.canDiscard(pending))
                    TextButton(onClick = { discardPending = true }) {
                        Text(
                            stringResource(R.string.journal_camera_abandon),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
            }
        }
    }
    if (discardPending)
        Confirm(
            stringResource(R.string.pending_discard_title),
            stringResource(R.string.pending_discard_body),
            stringResource(R.string.journal_camera_abandon_action),
            { discardPending = false },
            Art.lucide_image,
        ) {
            vm.discardPending()
            discardPending = false
        }
}

@Composable
private fun PreviewArea(
    vm: CameraViewModel,
    ui: CameraUiState,
    capture: CaptureState,
    hardware: CameraController.State,
    permission: Boolean,
    rebind: Int,
    navigate: (String) -> Unit,
    issue: String?,
    modifier: Modifier,
    retry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val owner = androidx.activity.compose.LocalActivity.current as androidx.lifecycle.LifecycleOwner
    val view = remember {
        PreviewView(context).apply {
            keepScreenOn = true
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val lensSelection by vm.camera.requestedLens.collectAsStateWithLifecycle()
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(permission, hardware.ready, rebind, lensSelection) {
        timedOut = false
        if (permission && !hardware.ready) {
            delay(8000)
            timedOut = true
        }
    }
    var focus by remember { mutableStateOf<Offset?>(null) }
    val focusProgress = remember { Animatable(0f) }
    LaunchedEffect(focus) {
        if (focus != null) {
            focusProgress.snapTo(0f)
            focusProgress.animateTo(1f, tween(240))
            delay(490)
            focusProgress.animateTo(2f, tween(170))
            focus = null
        }
    }
    DisposableEffect(owner, size, ui.settings.frontCamera, permission, rebind, lensSelection) {
        if (permission && size.width > 0 && size.height > 0)
            vm.camera.bind(owner, view, ui.settings.frontCamera, ui.settings.flash, lensSelection)
        else if (!permission) vm.camera.unbind()
        onDispose { vm.camera.detach(view) }
    }
    LaunchedEffect(ui.settings.flash, hardware.hasFlash) { vm.camera.setFlash(ui.settings.flash) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val landscape =
            androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val ratio =
            if (ui.settings.wideAspect) (if (landscape) 16f / 9 else 9f / 16)
            else (if (landscape) 4f / 3 else 3f / 4)
        val width = min(maxWidth.value, maxHeight.value * ratio).dp
        Box(
            Modifier.width(width)
                .aspectRatio(ratio)
                .clip(androidx.compose.ui.graphics.RectangleShape)
                .onSizeChanged { size = it }
                .background(colors.surfaceContainerHighest)
        ) {
            if (permission) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                val currentBusy by rememberUpdatedState(capture.controlsLocked)
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(vm.camera) {
                            detectTapGestures { p ->
                                if (!currentBusy) {
                                    val mark = vm.watermark.value
                                    if (
                                        !vm.enterpriseState.value.enabled &&
                                            mark != null &&
                                            mark.visible &&
                                            mark.rows.isNotEmpty() &&
                                            vm.renderer
                                                .measure(size.width, size.height, mark)
                                                .bounds
                                                .contains(p.x, p.y)
                                    ) {
                                        vm.beginEditor(vm.ui.value.selectedPreset)
                                        navigate("editor")
                                    } else {
                                        vm.camera.focus(p.x, p.y)
                                        focus = p
                                    }
                                }
                            }
                        }
                        .pointerInput(vm.camera) {
                            detectTransformGestures { _, _, zoom, _ ->
                                if (!currentBusy && zoom != 1f)
                                    vm.camera.zoom(vm.camera.state.value.zoom * zoom)
                            }
                        }
                )
                if (ui.settings.grid)
                    Canvas(Modifier.fillMaxSize()) {
                        for (i in 1..2) {
                            drawLine(
                                Color.White.copy(alpha = .35f),
                                Offset(this.size.width * i / 3f, 0f),
                                Offset(this.size.width * i / 3f, this.size.height),
                            )
                            drawLine(
                                Color.White.copy(alpha = .35f),
                                Offset(0f, this.size.height * i / 3f),
                                Offset(this.size.width, this.size.height * i / 3f),
                            )
                        }
                    }
                WatermarkOverlay(vm)
                focus?.let { p ->
                    Canvas(Modifier.fillMaxSize()) {
                        val radius =
                            27.dp.toPx() *
                                (1f + .45f * (1f - focusProgress.value).coerceAtLeast(0f))
                        val opacity = (2f - focusProgress.value).coerceIn(0f, 1f)
                        drawCircle(
                            Color.White.copy(alpha = .8f * opacity),
                            radius,
                            p,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()),
                        )
                        drawCircle(
                            colors.primary.copy(alpha = opacity),
                            radius,
                            p,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                        )
                    }
                }
                if (hardware.error || (timedOut && !hardware.ready))
                    Surface(
                        Modifier.align(Alignment.Center),
                        color = colors.surfaceContainerHigh.copy(alpha = .95f),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Column(
                            Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                stringResource(R.string.camera_unavailable),
                                color = colors.onSurface,
                            )
                            Button(onClick = retry) { Text(stringResource(R.string.retry)) }
                            TextButton(
                                onClick = {
                                    vm.camera.resetLens()
                                    retry()
                                }
                            ) {
                                Text(stringResource(R.string.journal_camera_lens_reset))
                            }
                        }
                    }
                if (hardware.ready) {
                    val org by vm.enterpriseState.collectAsStateWithLifecycle()
                    Column(
                        Modifier.align(Alignment.TopCenter).padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box {
                            val stops =
                                remember(hardware.minZoom, hardware.maxZoom) { hardware.zoomStops }
                            val selected = stops.indexOf(hardware.zoom)
                            val cell =
                                with(LocalDensity.current) { maxOf(36.dp, 20.sp.toDp() * 1.8f) }
                            Box(
                                Modifier.clip(CircleShape)
                                    .background(Ink.copy(alpha = .68f), CircleShape)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(4.dp)
                            ) {
                                if (selected >= 0)
                                    Box(
                                        Modifier.size(cell)
                                            .movingLens(selected, compact = true)
                                            .background(LocalAccent.current, CircleShape)
                                    )
                                Row {
                                    stops.forEachIndexed { i, zoom ->
                                        val active = selected == i
                                        val desc = stringResource(R.string.zoom, zoom.toString())
                                        val text =
                                            remember(zoom) {
                                                String.format(Locale.ROOT, "%.1f", zoom)
                                                    .removeSuffix(".0")
                                            }
                                        Box(
                                            Modifier.size(cell)
                                                .clip(CircleShape)
                                                .clickable(enabled = !capture.controlsLocked) {
                                                    vm.camera.zoom(zoom)
                                                }
                                                .semantics { contentDescription = desc },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text + if (active) "×" else "",
                                                color = if (active) Ink else Color.White,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (hardware.zoom == 0f) ManualZoom(vm.camera)
                        val remaining by vm.offlineRemaining.collectAsStateWithLifecycle()
                        if (org.denied)
                            Text(
                                stringResource(R.string.enterprise_denied),
                                Modifier.background(Ink, MaterialTheme.shapes.small)
                                    .clickable { navigate("enterprise") }
                                    .padding(10.dp),
                                color = LocalAccent.current,
                            )
                        if (org.enabled && issue == null && remaining != null)
                            Text(
                                stringResource(R.string.offline_capacity, remaining ?: 0),
                                Modifier.background(Ink, CircleShape).padding(10.dp),
                                color = LocalAccent.current,
                            )
                        if (issue != null)
                            Surface(
                                onClick = { navigate("enterprise") },
                                modifier = Modifier.padding(top = 8.dp),
                                color = Ink.copy(.9f),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Text(issue, Modifier.padding(14.dp), color = LocalAccent.current)
                            }
                    }
                    if (!org.enabled)
                        IconButton(
                            onClick = { navigate("location") },
                            enabled = !capture.controlsLocked,
                            modifier =
                                Modifier.align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .background(Ink.copy(.46f), CircleShape),
                        ) {
                            Glyph(
                                Art.lucide_locate_fixed,
                                stringResource(R.string.journal_camera_location),
                                tint = Color.White,
                            )
                        }
                }
                ShutterFeedback(vm.camera)
            } else
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Default.CameraAlt, null, Modifier.size(56.dp), tint = colors.primary)
                    Text(
                        stringResource(R.string.camera_permission_title),
                        color = colors.onSurface,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    Text(
                        stringResource(R.string.camera_permission_body),
                        color = colors.onSurfaceVariant,
                    )
                }
        }
    }
}

@Composable
private fun ManualZoom(camera: CameraController) {
    val state = camera.state.collectAsStateWithLifecycle()
    val tenths by
        remember(state) { derivedStateOf { kotlin.math.round(state.value.zoom * 10).toInt() } }
    Text(
        String.format(Locale.ROOT, "%.1f×", tenths / 10f),
        Modifier.padding(top = 6.dp)
            .background(Ink.copy(alpha = .76f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun ShutterFeedback(camera: CameraController) {
    val flash = remember { Animatable(0f) }
    val sound = remember { runCatching { android.media.MediaActionSound() }.getOrNull() }
    DisposableEffect(sound) {
        runCatching { sound?.load(android.media.MediaActionSound.SHUTTER_CLICK) }
        onDispose { sound?.release() }
    }
    LaunchedEffect(camera) {
        camera.shutterEvents.collect {
            runCatching { sound?.play(android.media.MediaActionSound.SHUTTER_CLICK) }
            flash.snapTo(.33f)
            flash.animateTo(0f, tween(155))
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        if (flash.value > 0f) drawRect(Color.White, alpha = flash.value)
    }
}

@Composable
private fun CameraBottom(
    vm: CameraViewModel,
    ui: CameraUiState,
    capture: CaptureState,
    hardware: CameraController.State,
    navigate: (String) -> Unit,
    authorized: Boolean,
    lenses: () -> Unit,
) {
    val org by vm.enterpriseState.collectAsStateWithLifecycle()
    val free = !capture.controlsLocked
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.shapes.large,
                )
                .heightIn(min = 61.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (org.enabled) {
                val project = org.projects.firstOrNull { it.optString("id") == org.projectId }
                    ?.optString("name")?.takeIf { it.isNotBlank() }
                Row(
                    Modifier.weight(1f).heightIn(min = 60.dp)
                        .clickable(enabled = free) { navigate("enterprise/projects") }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(project ?: stringResource(R.string.journal_camera_project),
                            style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(listOf(org.displayName, org.department).filter { it.isNotBlank() }
                            .joinToString(" · ").ifBlank { org.company },
                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Glyph(Art.lucide_chevron_right, size = 16)
                }
                Surface(
                    onClick = { navigate("enterprise") }, enabled = free,
                    color = Color.Transparent,
                    modifier = Modifier.widthIn(min = 48.dp).height(56.dp),
                ) {
                    Column(Modifier.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Glyph(if (org.blocked > 0) Art.lucide_triangle_alert else if (org.pending > 0)
                            Art.lucide_cloud_upload else Art.lucide_cloud_check,
                            stringResource(R.string.journal_enterprise_sync), size = 18,
                            tint = if (org.blocked > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        Text(when {
                            org.blocked > 0 -> "异常 ${org.blocked}"
                            org.pending > 0 -> "待传 ${org.pending}"
                            else -> "已传 ${org.uploaded}"
                        }, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
                VerticalDivider(Modifier.height(32.dp))
                Tool(
                    Art.lucide_layers,
                    stringResource(R.string.journal_camera_mark),
                    Modifier.width(76.dp),
                    free,
                    true,
                    stringResource(R.string.journal_camera_enterprise_mark),
                ) {
                    navigate("enterprise/watermark")
                }
            } else {
                Tool(
                    Art.lucide_layers,
                    stringResource(R.string.journal_camera_templates),
                    Modifier.weight(1f),
                    free,
                ) {
                    navigate("templates")
                }
                VerticalDivider(Modifier.height(24.dp))
                Tool(
                    Art.lucide_pencil,
                    stringResource(R.string.journal_camera_edit),
                    Modifier.weight(1.45f),
                    free && ui.selectedPreset != null,
                    true,
                ) {
                    vm.beginEditor(ui.selectedPreset)
                    navigate("editor")
                }
                VerticalDivider(Modifier.height(24.dp))
                Tool(
                    Art.lucide_folder_open,
                    stringResource(R.string.journal_camera_presets_short),
                    Modifier.weight(1f),
                    free,
                    description = ui.selectedPreset?.name,
                ) {
                    navigate("preset-picker")
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PhotoThumbnail(
                capture.lastPhoto?.uri ?: ui.photos.firstOrNull()?.uri,
                vm.photoRepository,
                Modifier.size(52.dp).clip(MaterialTheme.shapes.medium).clickable(
                    enabled = !capture.busy
                ) {
                    navigate("gallery/latest")
                },
            )
            val ready =
                hardware.ready &&
                    authorized &&
                    capture.canShoot(org.enabled) &&
                    !ui.loading &&
                    !ui.dataError
            val label = stringResource(R.string.shutter)
            val shutter = remember { MutableInteractionSource() }
            val pressed by shutter.collectIsPressedAsState()
            val scale by
                animateFloatAsState(
                    if (pressed) .85f else 1f,
                    spring(dampingRatio = .74f, stiffness = if (pressed) 1250f else 480f),
                    label = "Shutter",
                )
            val color = if (ready || capture.busy) LocalAccent.current else Color.Gray
            Box(
                Modifier.size(82.dp)
                    .clip(CircleShape)
                    .border(3.dp, color, CircleShape)
                    .clickable(
                        interactionSource = shutter,
                        indication = null,
                        enabled = ready,
                        onClick = vm::shoot,
                    )
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(68.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .background(color, CircleShape)
                )
            }
            val multiple = hardware.lenses.count { it.front == hardware.front } > 1
            Box(
                Modifier.size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                    .combinedClickable(
                        enabled = free && (hardware.canSwitch || multiple),
                        onLongClickLabel = stringResource(R.string.camera_lenses),
                        onLongClick = if (multiple) lenses else null,
                        onClick = {
                            if (hardware.canSwitch) vm.bool("front", !hardware.front) else lenses()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val rotation =
                    animateFloatAsState(
                        if (hardware.front) 180f else 0f,
                        spring(.85f, 340f),
                        label = "Flip",
                    )
                Box(Modifier.graphicsLayer { rotationZ = rotation.value }) {
                    Glyph(
                        Art.lucide_switch_camera,
                        stringResource(R.string.switch_camera),
                        25,
                        if (hardware.canSwitch || multiple) MaterialTheme.colorScheme.onSurface
                        else Color.Gray,
                    )
                }
            }
        }
    }
}

@Composable
private fun Tool(
    icon: Int,
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    accent: Boolean = false,
    description: String? = null,
    click: () -> Unit,
) {
    Row(
        modifier.heightIn(min = 56.dp).toolPress(enabled, click),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(
            icon,
            description,
            19,
            if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun CameraIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    action: () -> Unit,
) {
    IconButton(onClick = action) { Icon(icon, description) }
}

@Composable
fun PhotoThumbnail(
    uri: String?,
    repository: PhotoRepository,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, uri) {
            value = uri?.let { repository.thumbnail(it) }
        }
    val label = description ?: stringResource(R.string.gallery)
    Box(modifier.background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (bitmap != null)
            Image(
                requireNotNull(bitmap).asImageBitmap(),
                label,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        else Icon(Icons.Default.PhotoLibrary, label, tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun LocationLine(
    location: LocationSnapshot,
    enabled: Boolean,
    display: LocationDisplay,
    request: () -> Unit,
    refresh: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val text =
        when (location.status) {
            LocationStatus.DISABLED -> stringResource(R.string.location_disabled)
            LocationStatus.PERMISSION_REQUIRED -> stringResource(R.string.location_permission)
            LocationStatus.SERVICES_OFF -> stringResource(R.string.location_off)
            LocationStatus.ACQUIRING -> stringResource(R.string.location_loading)
            LocationStatus.SUCCESS -> stringResource(R.string.location_success)
            LocationStatus.CACHED -> stringResource(R.string.location_success)
            LocationStatus.TIMEOUT -> stringResource(R.string.location_timeout)
            LocationStatus.FAILED -> stringResource(R.string.location_failed)
            LocationStatus.GEOCODING_FAILED -> stringResource(R.string.location_geocode_failed)
        }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.LocationOn, null, Modifier.size(14.dp), tint = colors.primary)
        val value =
            if (display == LocationDisplay.COORDINATES) location.coordinates()
            else location.address?.takeIf { it.isNotBlank() } ?: location.coordinates()
        val label =
            if (enabled && value != null)
                if (
                    location.status == LocationStatus.GEOCODING_FAILED &&
                        display != LocationDisplay.COORDINATES
                )
                    "$text · $value"
                else value
            else text
        Text(
            label,
            Modifier.weight(1f).padding(start = 6.dp),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        IconButton(
            onClick =
                if (!enabled || location.status == LocationStatus.PERMISSION_REQUIRED) request
                else refresh,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                if (!enabled) Icons.Default.AddLocationAlt else Icons.Default.Refresh,
                stringResource(R.string.location_refresh),
                Modifier.size(20.dp),
                tint = colors.onSurface,
            )
        }
    }
}

/** Dynamic clock changes invalidate only the overlay, keeping camera controls stable. */
@Composable
private fun WatermarkOverlay(vm: CameraViewModel) {
    val snapshot by vm.watermark.collectAsStateWithLifecycle()
    val enterprise by vm.enterpriseState.collectAsStateWithLifecycle()
    val scene by vm.cloudWatermark.collectAsStateWithLifecycle()
    Canvas(Modifier.fillMaxSize()) {
        if (enterprise.enabled) {
            scene?.let { cloud ->
                drawIntoCanvas {
                    cloud.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt())
                }
            }
        } else
            snapshot?.let { frozen ->
                drawIntoCanvas {
                    vm.renderer.draw(
                        it.nativeCanvas,
                        size.width.toInt(),
                        size.height.toInt(),
                        frozen,
                    )
                }
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CameraLensSheet(
    hardware: CameraController.State,
    dismiss: () -> Unit,
    select: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Text(
            stringResource(R.string.camera_lenses),
            Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            stringResource(R.string.camera_lenses_hint),
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 360.dp)
        ) {
            items(hardware.lenses.filter { it.front == hardware.front }.size) { index ->
                val lens = hardware.lenses.filter { it.front == hardware.front }[index]
                val unavailable = lens.id in hardware.unavailableLensIds
                ListItem(
                    headlineContent = {
                        Text(
                            stringResource(
                                if (lens.front) R.string.camera_lens_front
                                else if (lens.isDefault) R.string.camera_lens_main
                                else R.string.camera_lens_other
                            )
                        )
                    },
                    supportingContent = {
                        Text(
                            if (unavailable) stringResource(R.string.camera_lens_unavailable)
                            else
                                stringResource(
                                    R.string.camera_lens_view,
                                    String.format(Locale.ROOT, "%.1f", lens.intrinsicZoom),
                                )
                        )
                    },
                    leadingContent = { Icon(Icons.Default.CameraAlt, null) },
                    trailingContent = {
                        RadioButton(lens.id == hardware.activeLensId, null, enabled = !unavailable)
                    },
                    modifier = Modifier.clickable(enabled = !unavailable) { select(lens.id) },
                )
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}
