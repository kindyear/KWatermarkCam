package cn.kindyear.kwatermarkcam.feature.gallery

import android.content.ClipData
import android.content.Intent
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.core.designsystem.PageScaffold
import cn.kindyear.kwatermarkcam.core.storage.*
import cn.kindyear.kwatermarkcam.domain.model.PhotoRecord
import cn.kindyear.kwatermarkcam.feature.camera.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.min
import kotlinx.coroutines.*

@Composable
fun GalleryScreen(
    vm: CameraViewModel,
    back: () -> Unit,
    openLatest: Boolean = false,
    camera: () -> Unit = back,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val capture by vm.capture.collectAsStateWithLifecycle()
    val deleting by vm.deletingPhotos.collectAsStateWithLifecycle()
    val org by vm.enterpriseState.collectAsStateWithLifecycle()
    var removal by remember { mutableStateOf(emptyList<PhotoRecord>()) }
    val photos =
        (listOfNotNull(capture.lastPhoto) + ui.photos)
            .distinctBy { it.id }
            .sortedByDescending { it.createdAt }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var beforeSave by rememberSaveable { mutableStateOf(capture.lastPhoto?.id) }
    var opened by rememberSaveable { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    fun leave() {
        if (capture.busy) return
        if (editing != null) {
            if (dirty) confirmExit = true else editing = null
        } else if (selected != null) selected = null else back()
    }

    LaunchedEffect(photos, openLatest) {
        if (openLatest && !opened && photos.isNotEmpty()) {
            opened = true
            selected = photos.first().id
        }
    }
    LaunchedEffect(capture.lastPhoto?.id) {
        if (
            editing != null &&
                capture.lastPhoto != null &&
                capture.lastPhoto?.id != editing &&
                capture.lastPhoto?.id != beforeSave
        ) {
            selected = capture.lastPhoto?.id
            editing = null
            dirty = false
        }
    }
    val edited = photos.firstOrNull { it.id == editing }
    val previousEditor = remember { mutableStateOf<PhotoRecord?>(null) }
    if (edited != null) SideEffect { previousEditor.value = edited }
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) selected = null }
    val viewer = selected != null && photos.isNotEmpty()
    val saveable = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val level =
        when {
            edited != null -> 2
            viewer -> 1
            else -> 0
        }
    val intercept = capture.busy || (edited != null && dirty)
    val pages = pageTransition(level, level - 1, level > 0 && !intercept, ::leave)
    BackHandler(intercept) { leave() }
    pages.AnimatedContent(transitionSpec = { pageChange(targetState > initialState) }) { screen ->
        when (screen) {
            2 ->
                (edited ?: previousEditor.value)?.let { edited ->
                    ViewfinderTheme {
                        PhotoEditor(
                            edited,
                            vm.photoRepository,
                            capture.busy,
                            capture.pending != null,
                            ::leave,
                            { dirty = it },
                            { vm.savePhotoEdit(edited, it) },
                            vm::retrySave,
                        )
                    }
                }
            1 ->
                if (photos.isNotEmpty())
                    ViewfinderTheme {
                        val initial = remember { selected }
                        key(initial) {
                            PhotoViewer(
                                photos,
                                initial,
                                vm.photoRepository,
                                ::leave,
                                {
                                    beforeSave = capture.lastPhoto?.id
                                    selected = it.id
                                    editing = it.id
                                    dirty = false
                                },
                                capture.busy || capture.pending != null || deleting,
                                org,
                                { removal = listOf(it) },
                            )
                        }
                    }
            else ->
                saveable.SaveableStateProvider("library") {
                    PhotoLibrary(
                        photos,
                        vm.photoRepository,
                        back,
                        camera,
                        org,
                        deleting || capture.busy || capture.pending != null,
                        { removal = it },
                    ) {
                        selected = it.id
                    }
                }
        }
    }
    if (removal.isNotEmpty()) {
        val targets = removal
        Confirm(
            stringResource(R.string.photo_delete_title, targets.size),
            stringResource(R.string.photo_delete_message),
            stringResource(R.string.delete),
            { removal = emptyList() },
        ) {
            removal = emptyList()
            vm.deletePhotos(targets)
        }
    }
    if (confirmExit)
        Confirm(
            stringResource(R.string.edit_leave_title),
            stringResource(R.string.edit_leave_body),
            stringResource(R.string.discard),
            { confirmExit = false },
            Art.lucide_undo_2,
        ) {
            confirmExit = false
            editing = null
            dirty = false
        }
}

@Composable
private fun photoDescription(photo: PhotoRecord): String =
    stringResource(
        R.string.gallery_photo_description,
        Instant.ofEpochMilli(photo.createdAt)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
        photo.width,
        photo.height,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoLibrary(
    photos: List<PhotoRecord>,
    repository: PhotoRepository,
    back: () -> Unit,
    camera: () -> Unit,
    org: cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseState,
    busy: Boolean,
    remove: (List<PhotoRecord>) -> Unit,
    select: (PhotoRecord) -> Unit,
) {
    val groups =
        remember(photos) {
            photos.groupBy {
                Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
            }
        }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var dates by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val chooserLabel = stringResource(R.string.share_photo)
    var managing by rememberSaveable { mutableStateOf(false) }
    var ids by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val chosen =
        remember(ids, photos) {
            val keys = ids.toSet()
            photos.filter { it.id in keys }
        }
    val deletable by
        produceState<Boolean?>(null, chosen, org) {
            value = null
            value = chosen.isNotEmpty() && chosen.all { repository.canDeleteLocal(it) }
        }
    fun done() {
        managing = false
        ids = emptyList()
    }
    fun toggle(id: String) {
        managing = true
        ids = if (id in ids) ids - id else ids + id
    }
    BackHandler(managing) { done() }
    LaunchedEffect(photos) {
        if (photos.isEmpty() || (ids.isNotEmpty() && chosen.isEmpty())) done()
        else if (ids.size != chosen.size) ids = chosen.map { it.id }
    }
    @Composable
    fun tile(photo: PhotoRecord, modifier: Modifier) {
        val checked = photo.id in ids
        val shape = MaterialTheme.shapes.small
        Box(
            modifier
                .clip(shape)
                .then(if (checked) Modifier.border(3.dp, LocalAccent.current, shape) else Modifier)
                .semantics { if (managing) this.selected = checked }
                .combinedClickable(
                    onLongClick = { toggle(photo.id) },
                    onClick = { if (managing) toggle(photo.id) else select(photo) },
                )
        ) {
            PhotoThumbnail(photo.uri, repository, Modifier.fillMaxSize(), photoDescription(photo))
            if (managing) {
                Icon(
                    if (checked) Icons.Default.Check else Icons.Default.Add,
                    null,
                    Modifier.align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(26.dp)
                        .background(
                            if (checked) LocalAccent.current else Ink.copy(.6f),
                            androidx.compose.foundation.shape.CircleShape,
                        )
                        .padding(4.dp),
                    tint = if (checked) Ink else Color.White,
                )
            }
        }
    }
    PageScaffold(
        if (managing) stringResource(R.string.photo_selection, chosen.size) else "",
        { if (managing) done() else back() },
        actions = {
            if (managing) {
                IconButton(
                    enabled = chosen.isNotEmpty() && !busy,
                    onClick = {
                        scope.launch {
                            try {
                                val uris =
                                    ArrayList(
                                        chosen.map {
                                            check(repository.isReadable(it.uri))
                                            it.uri.toUri()
                                        }
                                    )
                                val intent =
                                    Intent(
                                            if (uris.size == 1) Intent.ACTION_SEND
                                            else Intent.ACTION_SEND_MULTIPLE
                                        )
                                        .apply {
                                            type = "image/jpeg"
                                            if (uris.size == 1)
                                                putExtra(Intent.EXTRA_STREAM, uris.first())
                                            else
                                                putParcelableArrayListExtra(
                                                    Intent.EXTRA_STREAM,
                                                    uris,
                                                )
                                            clipData =
                                                ClipData.newRawUri(null, uris.first()).also { clip
                                                    ->
                                                    uris.drop(1).forEach {
                                                        clip.addItem(ClipData.Item(it))
                                                    }
                                                }
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                context.startActivity(Intent.createChooser(intent, chooserLabel))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                android.widget.Toast.makeText(
                                        context,
                                        R.string.photo_action_failed,
                                        android.widget.Toast.LENGTH_SHORT,
                                    )
                                    .show()
                            }
                        }
                    },
                ) {
                    Glyph(Art.lucide_share_2, stringResource(R.string.share_photo))
                }
                IconButton(enabled = deletable == true && !busy, onClick = { remove(chosen) }) {
                    Icon(Icons.Default.DeleteOutline, stringResource(R.string.delete))
                }
            } else if (photos.isNotEmpty())
                TextButton(onClick = { managing = true }) {
                    Text(stringResource(R.string.photo_manage))
                }
            if (!managing && groups.isNotEmpty())
                IconButton(onClick = { dates = true }) {
                    Glyph(
                        Art.lucide_calendar_days,
                        stringResource(R.string.journal_gallery_calendar),
                    )
                }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = state,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.journal_camera_gallery),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.journal_gallery_count, photos.size),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (managing && chosen.isNotEmpty() && deletable == false)
                item {
                    Text(
                        stringResource(R.string.photo_protected),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            if (photos.isEmpty())
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Glyph(
                            Art.lucide_image,
                            size = 64,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.gallery_empty),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(stringResource(R.string.gallery_empty_body))
                        Action(stringResource(R.string.journal_gallery_shoot), click = camera)
                    }
                }
            groups.forEach { (day, group) ->
                item(key = "date:" + day) {
                    Row(
                        Modifier.padding(top = 20.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val today = java.time.LocalDate.now()
                        Text(
                            when (day) {
                                today -> stringResource(R.string.journal_gallery_today)
                                today.minusDays(1) ->
                                    stringResource(R.string.journal_gallery_yesterday)
                                else -> day.toString()
                            },
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(R.string.journal_gallery_day_count, group.size),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                items(group.chunked(3), key = { it.first().id }) { row ->
                    if (row.size == 3 && row.first() == group.first()) {
                        Row(
                            Modifier.fillMaxWidth().aspectRatio(1.5f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            tile(row[0], Modifier.weight(2f).fillMaxHeight())
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                row.drop(1).forEach { tile(it, Modifier.weight(1f).fillMaxWidth()) }
                            }
                        }
                    } else
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach {
                                tile(
                                    it,
                                    Modifier.weight(1f).aspectRatio(if (row.size == 1) 1.5f else 1f),
                                )
                            }
                        }
                }
            }
        }
    }
    if (dates)
        ModalBottomSheet(onDismissRequest = { dates = false }) {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                var index = 1
                groups.forEach { (day, group) ->
                    val target = index
                    item {
                        Entry(
                            Art.lucide_calendar_days,
                            day.toString(),
                            stringResource(R.string.journal_gallery_day_count, group.size),
                        ) {
                            dates = false
                            scope.launch { state.animateScrollToItem(target) }
                        }
                    }
                    index += 1 + (group.size + 2) / 3
                }
            }
        }
}

@Composable
private fun RowScope.PhotoTool(
    icon: Int,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    Column(
        Modifier.weight(1f).clickable(enabled = enabled, onClick = click).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val tint = if (!enabled) Color.Gray else if (selected) LocalAccent.current else Color.White
        Glyph(icon, size = 23, tint = tint)
        Text(
            label,
            Modifier.padding(top = 5.dp),
            color = tint,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoViewer(
    photos: List<PhotoRecord>,
    initial: String?,
    repository: PhotoRepository,
    back: () -> Unit,
    edit: (PhotoRecord) -> Unit,
    saving: Boolean,
    org: cn.kindyear.kwatermarkcam.core.enterprise.EnterpriseState,
    remove: (PhotoRecord) -> Unit,
) {
    val context = LocalContext.current
    val galleryLabel = stringResource(R.string.gallery)
    val shareLabel = stringResource(R.string.share_photo)
    val scope = rememberCoroutineScope()
    val pager =
        rememberPagerState(
            initialPage = photos.indexOfFirst { it.id == initial }.coerceAtLeast(0),
            pageCount = { photos.size },
        )
    val photo = photos[pager.currentPage.coerceIn(photos.indices)]
    val deletable by
        produceState(false, photo, org) {
            value = false
            value = repository.canDeleteLocal(photo)
        }
    var zoomed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(pager.currentPage) { zoomed = false }
    fun open(share: Boolean) {
        scope.launch {
            if (!repository.isReadable(photo.uri)) {
                error = true
                return@launch
            }
            try {
                val uri = photo.uri.toUri()
                val intent =
                    if (share)
                        Intent(Intent.ACTION_SEND)
                            .setType("image/jpeg")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .apply {
                                clipData =
                                    ClipData.newUri(context.contentResolver, galleryLabel, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                    else
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "image/jpeg")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(
                    if (share) Intent.createChooser(intent, shareLabel) else intent
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                Log.w("Gallery", "System photo action unavailable", exception)
                error = true
            }
        }
    }
    val enterprise =
        remember(photo.id) {
            photo.templateId.startsWith("enterprise:") || repository.isEnterprise(photo.id)
        }
    val strip = rememberLazyListState()
    LaunchedEffect(pager.currentPage) {
        strip.animateScrollToItem((pager.currentPage - 2).coerceAtLeast(0))
    }
    var info by remember { mutableStateOf(false) }
    val taken = Instant.ofEpochMilli(photo.createdAt).atZone(ZoneId.systemDefault())
    PageScaffold(
        if (enterprise) stringResource(R.string.journal_gallery_enterprise)
        else
            taken.format(
                DateTimeFormatter.ofPattern(stringResource(R.string.journal_gallery_date))
            ),
        back,
        actions = {
            IconButton(onClick = { info = true }) {
                Glyph(Art.lucide_ellipsis, stringResource(R.string.journal_gallery_info))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            HorizontalPager(
                pager,
                Modifier.fillMaxWidth().weight(1f),
                userScrollEnabled = !zoomed,
                key = { photos[it].id },
            ) { page ->
                ZoomablePhoto(photos[page], repository, Modifier.fillMaxSize()) {
                    if (page == pager.currentPage) zoomed = it > 1.01f
                }
            }
            LazyRow(
                state = strip,
                contentPadding = PaddingValues(16.dp, 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(photos, key = { it.id }) { item ->
                    val border =
                        if (item.id == photo.id)
                            Modifier.border(
                                3.dp,
                                LocalAccent.current,
                                MaterialTheme.shapes.extraSmall,
                            )
                        else Modifier
                    PhotoThumbnail(
                        item.uri,
                        repository,
                        Modifier.size(46.dp, 53.dp)
                            .clip(MaterialTheme.shapes.extraSmall)
                            .then(border)
                            .clickable {
                                scope.launch { pager.animateScrollToPage(photos.indexOf(item)) }
                            },
                        photoDescription(item),
                    )
                }
            }
            Row(Modifier.padding(bottom = 12.dp)) {
                PhotoTool(
                    Art.lucide_share_2,
                    stringResource(R.string.journal_gallery_share),
                    enabled = !saving,
                ) {
                    open(true)
                }
                if (!enterprise)
                    PhotoTool(
                        Art.lucide_sliders_horizontal,
                        stringResource(R.string.edit),
                        true,
                        !saving,
                    ) {
                        edit(photo)
                    }
                if (deletable)
                    PhotoTool(
                        Art.lucide_trash_2,
                        stringResource(R.string.delete),
                        enabled = !saving,
                    ) {
                        remove(photo)
                    }
                PhotoTool(
                    Art.lucide_external_link,
                    stringResource(R.string.journal_gallery_system),
                    enabled = !saving,
                ) {
                    open(false)
                }
            }
        }
    }
    if (info)
        ModalBottomSheet(onDismissRequest = { info = false }) {
            Entry(
                Art.lucide_image,
                stringResource(R.string.gallery_position, pager.currentPage + 1, photos.size),
                photoDescription(photo),
            )
            if (enterprise)
                Entry(
                    Art.lucide_lock_keyhole,
                    stringResource(R.string.journal_gallery_original),
                    stringResource(R.string.journal_gallery_immutable),
                )
            Spacer(Modifier.height(20.dp))
        }
    if (error)
        AlertDialog(
            onDismissRequest = { error = false },
            text = { Text(stringResource(R.string.photo_unavailable_retry)) },
            confirmButton = {
                TextButton(onClick = { error = false }) { Text(stringResource(R.string.confirm)) }
            },
        )
}

@Composable
private fun ZoomablePhoto(
    photo: PhotoRecord,
    repository: PhotoRepository,
    modifier: Modifier,
    scaleChanged: (Float) -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, photo.uri, retry) {
            loading = true
            value = null
            value = repository.preview(photo.uri, 2400)
            loading = false
        }
    var scale by rememberSaveable(photo.id) { mutableFloatStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val zoomScope = rememberCoroutineScope()
    var doubleTap by remember(photo.id) { mutableStateOf<Job?>(null) }
    SideEffect { scaleChanged(scale) }
    fun transform(zoom: Float, pan: Offset, centroid: Offset) {
        if (
            !zoom.isFinite() ||
                !pan.x.isFinite() ||
                !pan.y.isFinite() ||
                !centroid.x.isFinite() ||
                !centroid.y.isFinite()
        )
            return
        val next = (scale * zoom).coerceIn(1f, 6f)
        val anchor = centroid - Offset(viewport.width / 2f, viewport.height / 2f)
        val moved = (offset - anchor) * (next / scale) + anchor + pan
        val image = bitmap
        val fit =
            if (image == null) 1f
            else
                min(
                    viewport.width.toFloat() / image.width,
                    viewport.height.toFloat() / image.height,
                )
        val maxX =
            ((image?.width ?: viewport.width) * fit * next - viewport.width).coerceAtLeast(0f) / 2f
        val maxY =
            ((image?.height ?: viewport.height) * fit * next - viewport.height).coerceAtLeast(0f) /
                2f
        offset =
            if (next == 1f) Offset.Zero
            else Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
        scale = next
        scaleChanged(next)
    }
    Box(
        modifier
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .onSizeChanged { viewport = it },
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> CircularProgressIndicator()
            bitmap == null ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.photo_missing))
                    TextButton(onClick = { retry++ }) { Text(stringResource(R.string.retry)) }
                }
            else ->
                Image(
                    bitmap!!.asImageBitmap(),
                    stringResource(R.string.photo_zoom_hint),
                    Modifier.fillMaxSize()
                        .pointerInput(photo.id, viewport) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                doubleTap?.cancel()
                                do {
                                    val event = awaitPointerEvent()
                                    if (
                                        event.changes.any { it.pressed } &&
                                            (event.changes.count { it.pressed } > 1 ||
                                                scale > 1.01f)
                                    ) {
                                        transform(
                                            event.calculateZoom(),
                                            event.calculatePan(),
                                            event.calculateCentroid(),
                                        )
                                        event.changes.forEach { it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                        .pointerInput(photo.id) {
                            detectTapGestures(
                                onDoubleTap = { anchor ->
                                    doubleTap?.cancel()
                                    doubleTap =
                                        zoomScope.launch {
                                            val goal = if (scale > 1.01f) 1f else 2.5f
                                            animate(scale, goal, animationSpec = tween(245)) {
                                                value,
                                                _ ->
                                                transform(value / scale, Offset.Zero, anchor)
                                            }
                                            if (goal == 1f) {
                                                scale = 1f
                                                offset = Offset.Zero
                                                scaleChanged(1f)
                                            }
                                        }
                                }
                            )
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                    contentScale = ContentScale.Fit,
                )
        }
        if (bitmap != null && scale > 1.01f)
            Surface(
                Modifier.align(Alignment.BottomStart).padding(16.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    stringResource(R.string.photo_zoom_level, scale),
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        if (bitmap != null && scale > 1.01f)
            Row(Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                FilledTonalIconButton(
                    onClick = {
                        transform(
                            1f / scale,
                            Offset.Zero,
                            Offset(viewport.width / 2f, viewport.height / 2f),
                        )
                    }
                ) {
                    Icon(Icons.Default.FitScreen, stringResource(R.string.zoom_reset))
                }
                Spacer(Modifier.width(6.dp))
                FilledTonalIconButton(
                    onClick = {
                        transform(
                            1.5f,
                            Offset.Zero,
                            Offset(viewport.width / 2f, viewport.height / 2f),
                        )
                    }
                ) {
                    Icon(Icons.Default.ZoomIn, stringResource(R.string.zoom_in))
                }
            }
    }
}

@Composable
private fun PhotoEditor(
    photo: PhotoRecord,
    repository: PhotoRepository,
    busy: Boolean,
    pending: Boolean,
    back: () -> Unit,
    dirty: (Boolean) -> Unit,
    save: (PhotoEdits) -> Unit,
    retry: () -> Unit,
) {
    var turns by rememberSaveable(photo.id) { mutableIntStateOf(0) }
    var mirror by rememberSaveable(photo.id) { mutableStateOf(false) }
    var crop by rememberSaveable(photo.id) { mutableStateOf<String?>(null) }
    var brightness by rememberSaveable(photo.id) { mutableFloatStateOf(0f) }
    var contrast by rememberSaveable(photo.id) { mutableFloatStateOf(1f) }
    var mono by rememberSaveable(photo.id) { mutableStateOf(false) }
    val canEdit = !busy && !pending
    val brightnessLabel = stringResource(R.string.edit_brightness)
    val contrastLabel = stringResource(R.string.edit_contrast)
    val edits =
        PhotoEdits(
            turns,
            mirror,
            when (crop) {
                "square" -> 1f
                "portrait" -> .75f
                "wide" -> 16f / 9f
                else -> null
            },
            brightness,
            contrast,
            mono,
        )
    SideEffect { dirty(edits != PhotoEdits()) }
    var loading by remember { mutableStateOf(true) }
    var previewError by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val source by
        produceState<android.graphics.Bitmap?>(null, photo.uri, refresh) {
            loading = true
            value = repository.preview(photo.uri, 1000)
            loading = false
        }
    val preview by
        produceState<android.graphics.Bitmap?>(null, source, edits, refresh) {
            previewError = false
            val image = source ?: return@produceState
            delay(80)
            try {
                value = withContext(Dispatchers.Default) { PhotoEditEngine.render(image, edits) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("Gallery", "Edit preview failed", error)
                previewError = true
            } catch (error: OutOfMemoryError) {
                Log.w("Gallery", "Edit preview memory exhausted", error)
                previewError = true
            }
        }
    var adjust by rememberSaveable { mutableStateOf(false) }
    PageScaffold(
        stringResource(R.string.edit_photo),
        back,
        actions = {
            TextButton(
                onClick = { save(edits) },
                enabled =
                    !busy && !pending && source != null && !previewError && edits != PhotoEdits(),
            ) {
                Text(stringResource(R.string.save_copy))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                if (!loading && (source == null || previewError))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(
                                if (previewError) R.string.edit_failed else R.string.photo_missing
                            )
                        )
                        TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.retry)) }
                    }
                else if (preview != null) {
                    Box(
                        Modifier.padding(16.dp)
                            .aspectRatio(preview!!.width.toFloat() / preview!!.height)
                            .border(1.dp, Color.White)
                    ) {
                        Image(
                            preview!!.asImageBitmap(),
                            stringResource(R.string.edit_preview),
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                        if (!adjust)
                            Canvas(Modifier.matchParentSize()) {
                                for (i in 1..2) {
                                    val x = size.width * i / 3
                                    val y = size.height * i / 3
                                    drawLine(
                                        Color.White.copy(.5f),
                                        Offset(x, 0f),
                                        Offset(x, size.height),
                                    )
                                    drawLine(
                                        Color.White.copy(.5f),
                                        Offset(0f, y),
                                        Offset(size.width, y),
                                    )
                                }
                            }
                    }
                } else CircularProgressIndicator()
                if (busy) CircularProgressIndicator()
            }
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                AnimatedContent(adjust) { showAdjust ->
                    Column(Modifier.fillMaxWidth()) {
                        if (showAdjust) {
                            Text(brightnessLabel, style = MaterialTheme.typography.labelLarge)
                            Slider(
                                brightness,
                                { brightness = it },
                                modifier =
                                    Modifier.semantics { contentDescription = brightnessLabel },
                                valueRange = -0.5f..0.5f,
                                enabled = canEdit,
                            )
                            Text(contrastLabel, style = MaterialTheme.typography.labelLarge)
                            Slider(
                                contrast,
                                { contrast = it },
                                modifier =
                                    Modifier.semantics { contentDescription = contrastLabel },
                                valueRange = 0.5f..1.5f,
                                enabled = canEdit,
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                        null to
                                            stringResource(R.string.journal_gallery_original_ratio),
                                        "square" to "1:1",
                                        "portrait" to "3:4",
                                        "wide" to "16:9",
                                    )
                                    .forEach { (key, name) ->
                                        val selected = crop == key
                                        Surface(
                                            onClick = { crop = key },
                                            enabled = canEdit,
                                            modifier = Modifier.weight(1f),
                                            shape = MaterialTheme.shapes.small,
                                            color = if (selected) LocalAccent.current else Panel,
                                            contentColor = if (selected) Ink else Color.White,
                                        ) {
                                            Box(
                                                Modifier.height(42.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(name)
                                            }
                                        }
                                    }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                TextButton(
                                    onClick = { turns = (turns + 3) % 4 },
                                    enabled = canEdit,
                                ) {
                                    Glyph(Art.lucide_rotate_ccw)
                                    Text(stringResource(R.string.journal_gallery_rotate))
                                }
                                TextButton(onClick = { mirror = !mirror }, enabled = canEdit) {
                                    Glyph(Art.lucide_flip_horizontal_2)
                                    Text(stringResource(R.string.journal_gallery_mirror))
                                }
                                TextButton(
                                    onClick = {
                                        turns = 0
                                        mirror = false
                                        crop = null
                                        brightness = 0f
                                        contrast = 1f
                                        mono = false
                                    },
                                    enabled = canEdit,
                                ) {
                                    Text(stringResource(R.string.edit_reset))
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = Panel)
                Row {
                    PhotoTool(
                        Art.lucide_crop,
                        stringResource(R.string.journal_gallery_crop),
                        !adjust,
                        canEdit,
                    ) {
                        adjust = false
                    }
                    PhotoTool(
                        Art.lucide_sun,
                        stringResource(R.string.journal_gallery_adjust),
                        adjust,
                        canEdit,
                    ) {
                        adjust = true
                    }
                    PhotoTool(
                        Art.lucide_aperture,
                        stringResource(R.string.journal_gallery_mono),
                        mono,
                        canEdit,
                    ) {
                        mono = !mono
                    }
                }
                if (pending)
                    Button(onClick = retry, enabled = !busy) {
                        Text(stringResource(R.string.retry_save))
                    }
            }
        }
    }
}
