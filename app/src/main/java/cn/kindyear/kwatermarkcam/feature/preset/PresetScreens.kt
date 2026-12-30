package cn.kindyear.kwatermarkcam.feature.preset

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import cn.kindyear.kwatermarkcam.domain.model.*
import cn.kindyear.kwatermarkcam.domain.model.PresetFolder
import cn.kindyear.kwatermarkcam.domain.model.WatermarkPreset
import cn.kindyear.kwatermarkcam.feature.camera.CameraViewModel
import cn.kindyear.kwatermarkcam.feature.watermark.WatermarkSample
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetScreen(
    vm: CameraViewModel,
    back: () -> Unit,
    edit: () -> Unit,
    selecting: Boolean = false,
    manage: () -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = ui.folders.firstOrNull { it.id == folderId }
    val visiblePresets = ui.presets.filter { it.folderId == folderId }
    val children = ui.folders.filter { it.parentId == folderId }
    var ordered by remember(folderId) { mutableStateOf(visiblePresets) }
    var folderForm by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<PresetFolder?>(null) }
    var deletingFolder by remember { mutableStateOf<PresetFolder?>(null) }
    var newPreset by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<WatermarkPreset?>(null) }
    fun leave() {
        if (folderId != null) folderId = folder?.parentId else back()
    }
    BackHandler(enabled = folderId != null) { leave() }
    LaunchedEffect(ui.folders, ui.loading) {
        if (!ui.loading && folderId != null && ui.folders.none { it.id == folderId })
            folderId = null
    }
    var dragged by remember { mutableStateOf<String?>(null) }
    var center by remember { mutableFloatStateOf(0f) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<WatermarkPreset?>(null) }
    var renaming by remember { mutableStateOf<WatermarkPreset?>(null) }
    var renameValue by remember { mutableStateOf("") }
    // Database changes win over an unfinished drag. Otherwise a deleted/moved item can
    // survive in the local ordering list and expose actions for an already removed ID.
    LaunchedEffect(folderId, visiblePresets) {
        dragged = null
        ordered = visiblePresets
    }
    fun move(preset: WatermarkPreset, direction: Int) {
        val index = ordered.indexOfFirst { it.id == preset.id }
        val target = index + direction
        if (target in ordered.indices && ordered[target].isPinned == preset.isPinned) {
            ordered = ordered.toMutableList().apply { add(target, removeAt(index)) }
            vm.reorderFolder(folderId, ordered.map { it.id })
        }
    }
    PageScaffold(
        if (selecting) stringResource(R.string.content_preset_label)
        else stringResource(R.string.manage_presets),
        ::leave,
        actions = {
            if (!selecting)
                IconButton(
                    onClick = {
                        editingFolder = null
                        folderForm = true
                    }
                ) {
                    Glyph(Art.lucide_folder_plus, stringResource(R.string.new_folder))
                }
            IconButton(onClick = { newPreset = true }) {
                Glyph(Art.lucide_plus, stringResource(R.string.new_preset))
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                if (folderId != null) FolderBreadcrumb(ui.folders, folderId) { folderId = it }
                if (selecting)
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            folder?.name ?: stringResource(R.string.library_root),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        )
                        IconButton(onClick = manage) {
                            Glyph(Art.lucide_folder_open, stringResource(R.string.manage_presets))
                        }
                    }
                else
                    Entry(
                        Art.lucide_folder_open,
                        folder?.name ?: stringResource(R.string.library_root),
                        stringResource(R.string.journal_presets_sort_hint),
                        hero = true,
                    )
            }
            items(children.chunked(2), key = { "folder:" + it.first().id }) { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { child ->
                        key(child.id) {
                            var folderMenu by remember { mutableStateOf(false) }
                            Surface(
                                onClick = { folderId = child.id },
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Column(
                                    Modifier.padding(start = 14.dp, end = 8.dp, bottom = 12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Glyph(
                                            Art.lucide_folder,
                                            size = 26,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Box {
                                            IconButton(onClick = { folderMenu = true }) {
                                                Glyph(
                                                    Art.lucide_ellipsis,
                                                    stringResource(R.string.more_actions),
                                                )
                                            }
                                            DropdownMenu(folderMenu, { folderMenu = false }) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(stringResource(R.string.rename))
                                                    },
                                                    onClick = {
                                                        folderMenu = false
                                                        editingFolder = child
                                                        folderForm = true
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(stringResource(R.string.delete))
                                                    },
                                                    onClick = {
                                                        folderMenu = false
                                                        deletingFolder = child
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        child.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                    )
                                    Text(
                                        stringResource(
                                            R.string.folder_items,
                                            ui.folders.count { it.parentId == child.id },
                                            ui.presets.count { it.folderId == child.id },
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (ordered.isEmpty() && children.isEmpty())
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Default.FolderOpen,
                            null,
                            Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.folder_empty),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        Text(
                            stringResource(R.string.folder_empty_body),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        if (!selecting)
                            TextButton(onClick = { newPreset = true }) {
                                Text(stringResource(R.string.new_preset))
                            }
                    }
                }
            ordered
                .groupBy { it.isPinned }
                .forEach { (pinned, group) ->
                    item(key = "group:" + pinned) {
                        SectionLabel(
                            if (pinned) stringResource(R.string.pin)
                            else stringResource(R.string.journal_presets_other)
                        )
                    }
                    items(group, key = { it.id }) { preset ->
                        val isDragged = dragged == preset.id
                        val isSelected = preset.id == ui.selectedPreset?.id
                        val isSupported = vm.registry.templates.any { it.id == preset.templateId }
                        val upDescription = stringResource(R.string.move_up)
                        val downDescription = stringResource(R.string.move_down)
                        Card(
                            Modifier.fillMaxWidth()
                                .animateItem()
                                .zIndex(if (isDragged) 1f else 0f)
                                .graphicsLayer {
                                    val visible =
                                        listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                            it.key == preset.id
                                        }
                                    translationY =
                                        if (isDragged && visible != null)
                                            center - visible.offset - visible.size / 2f
                                        else 0f
                                }
                                .semantics {
                                    customActions =
                                        if (selecting) emptyList()
                                        else
                                            listOf(
                                                CustomAccessibilityAction(upDescription) {
                                                    move(preset, -1)
                                                    true
                                                },
                                                CustomAccessibilityAction(downDescription) {
                                                    move(preset, 1)
                                                    true
                                                },
                                            )
                                },
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                        ) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .then(
                                        if (selecting)
                                            Modifier.selectable(
                                                selected = isSelected,
                                                enabled = isSupported,
                                                role = Role.RadioButton,
                                                onClick = {
                                                    vm.select(preset)
                                                    back()
                                                },
                                            )
                                        else Modifier
                                    )
                                    .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val dragDescription = stringResource(R.string.drag_reorder)
                                if (!selecting)
                                    Icon(
                                        Icons.Default.DragHandle,
                                        dragDescription,
                                        Modifier.size(48.dp).padding(12.dp).pointerInput(
                                            preset.id
                                        ) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    dragged = preset.id
                                                    val item =
                                                        listState.layoutInfo.visibleItemsInfo
                                                            .firstOrNull { it.key == preset.id }
                                                    center =
                                                        (item?.offset ?: 0) + (item?.size ?: 0) / 2f
                                                },
                                                onDragEnd = {
                                                    vm.reorderFolder(
                                                        folderId,
                                                        ordered.map { it.id },
                                                    )
                                                    dragged = null
                                                },
                                                onDragCancel = {
                                                    dragged = null
                                                    ordered = visiblePresets
                                                },
                                                onDrag = { change, delta ->
                                                    change.consume()
                                                    center += delta.y
                                                    val hover =
                                                        listState.layoutInfo.visibleItemsInfo
                                                            .firstOrNull {
                                                                center >= it.offset &&
                                                                    center <= it.offset + it.size
                                                            }
                                                    val from =
                                                        ordered.indexOfFirst { it.id == dragged }
                                                    val to =
                                                        ordered.indexOfFirst { it.id == hover?.key }
                                                    if (
                                                        from >= 0 &&
                                                            to >= 0 &&
                                                            from != to &&
                                                            ordered[from].isPinned ==
                                                                ordered[to].isPinned
                                                    )
                                                        ordered =
                                                            ordered.toMutableList().apply {
                                                                add(to, removeAt(from))
                                                            }
                                                    val viewport =
                                                        listState.layoutInfo.viewportEndOffset
                                                    if (center < 80 || center > viewport - 80)
                                                        scope.launch {
                                                            val scroll =
                                                                listState.scrollBy(
                                                                    if (center < 80) -18f else 18f
                                                                )
                                                            center -= scroll
                                                        }
                                                },
                                            )
                                        },
                                    )
                                if (selecting)
                                    Box(Modifier.padding(horizontal = 10.dp)) {
                                        Glyph(Art.lucide_file_text)
                                    }
                                Column(
                                    Modifier.weight(1f)
                                        .then(
                                            if (!selecting)
                                                Modifier.clickable(enabled = isSupported) {
                                                    vm.beginEditor(preset)
                                                    edit()
                                                }
                                            else Modifier
                                        )
                                        .padding(vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            preset.name,
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2,
                                        )
                                        if (preset.isPinned)
                                            Icon(
                                                Icons.Default.PushPin,
                                                stringResource(R.string.pin),
                                                Modifier.size(18.dp),
                                            )
                                    }
                                    Text(
                                        stringResource(
                                            R.string.preset_template,
                                            templateName(vm, preset.templateId),
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 2,
                                    )
                                    if (!preset.fieldValues["project"].isNullOrBlank())
                                        Text(
                                            preset.fieldValues["project"].orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                }
                                if (isSelected)
                                    Box(
                                        Modifier.padding(start = 8.dp).size(40.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected)
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                if (selecting) null
                                                else stringResource(R.string.preset_selected_state),
                                                Modifier.size(24.dp),
                                                tint = MaterialTheme.colorScheme.onSurface,
                                            )
                                    }
                                Box {
                                    IconButton(onClick = { menu = preset.id }) {
                                        Glyph(
                                            Art.lucide_ellipsis,
                                            stringResource(R.string.more_actions),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
        }
    }
    ordered
        .firstOrNull { it.id == menu }
        ?.let { preset ->
            ModalBottomSheet(
                onDismissRequest = { menu = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Entry(
                        Art.lucide_pin,
                        preset.name,
                        templateName(vm, preset.templateId),
                        hero = true,
                    )
                    if (vm.registry.templates.any { it.id == preset.templateId })
                        Entry(Art.lucide_pencil, stringResource(R.string.journal_presets_edit)) {
                            menu = null
                            vm.beginEditor(preset)
                            edit()
                        }
                    Entry(Art.lucide_type, stringResource(R.string.rename)) {
                        menu = null
                        renaming = preset
                        renameValue = preset.name
                    }
                    Entry(Art.lucide_copy, stringResource(R.string.duplicate)) {
                        menu = null
                        vm.duplicate(preset)
                    }
                    Entry(
                        Art.lucide_pin,
                        stringResource(if (preset.isPinned) R.string.unpin else R.string.pin),
                    ) {
                        menu = null
                        vm.pin(preset)
                    }
                    Entry(Art.lucide_folder, stringResource(R.string.move_to_folder)) {
                        menu = null
                        moving = preset
                    }
                    Row {
                        TextButton(
                            onClick = {
                                menu = null
                                move(preset, -1)
                            }
                        ) {
                            Text(stringResource(R.string.move_up))
                        }
                        TextButton(
                            onClick = {
                                menu = null
                                move(preset, 1)
                            }
                        ) {
                            Text(stringResource(R.string.move_down))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { deleting = preset }) {
                            Text(
                                stringResource(R.string.journal_presets_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    if (folderForm)
        FolderNameDialog(
            editingFolder?.name.orEmpty(),
            editingFolder != null,
            ui.folders
                .filter {
                    it.parentId == (editingFolder?.parentId ?: folderId) &&
                        it.id != editingFolder?.id
                }
                .map { it.name },
            { folderForm = false },
        ) { name ->
            val target = editingFolder
            if (target == null) vm.createFolder(name, folderId)
            else vm.renameFolder(target.id, name)
            folderForm = false
        }
    deletingFolder?.let { target ->
        Confirm(
            stringResource(R.string.delete_folder_title),
            stringResource(R.string.delete_folder_message, target.name),
            stringResource(R.string.journal_presets_folder_delete),
            { deletingFolder = null },
            Art.lucide_folder,
        ) {
            vm.deleteFolder(target.id)
            deletingFolder = null
        }
    }
    moving?.let { preset ->
        FolderDestinationDialog(ui.folders, preset.folderId, { moving = null }) { target ->
            vm.movePreset(preset.id, target)
            moving = null
        }
    }
    if (newPreset)
        AlertDialog(
            onDismissRequest = { newPreset = false },
            title = { Text(stringResource(R.string.choose_new_template)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    vm.registry.templates.forEach { template ->
                        ListItem(
                            headlineContent = { Text(stringResource(template.nameRes)) },
                            leadingContent = { Icon(Icons.Default.Layers, null) },
                            modifier =
                                Modifier.clickable {
                                    newPreset = false
                                    vm.beginEditor(null, folderId, template.id)
                                    edit()
                                },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { newPreset = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    deleting?.let { preset ->
        Confirm(
            stringResource(R.string.delete_title),
            stringResource(R.string.delete_message, preset.name),
            stringResource(R.string.journal_presets_delete),
            { deleting = null },
        ) {
            menu = null
            vm.delete(preset)
            deleting = null
        }
    }
    renaming?.let { preset ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(
                    renameValue,
                    { renameValue = it.take(80) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameValue.isNotBlank(),
                    onClick = {
                        vm.rename(preset.id, renameValue)
                        renaming = null
                    },
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetEditorScreen(vm: CameraViewModel, back: () -> Unit) {
    val draft by vm.editor.collectAsStateWithLifecycle()
    var discard by remember { mutableStateOf(false) }
    var visibility by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var customForm by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingCustom by remember { mutableStateOf<CustomWatermarkField?>(null) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val timestamp = remember { System.currentTimeMillis() }
    fun leave() {
        if (!draft.saving) {
            if (draft.dirty) discard = true else back()
        }
    }
    BackHandler(enabled = draft.dirty || draft.saving) { leave() }
    val template = vm.registry.template(draft.templateId)
    val sampleAddress = stringResource(R.string.sample_address)
    val snapshot =
        vm.registry.snapshot(
            WatermarkPreset(
                draft.id ?: "draft",
                draft.templateId,
                draft.name,
                draft.values,
                draft.hidden,
                customFields = draft.customFields,
            ),
            WatermarkContext(
                timestamp,
                LocationSnapshot(
                    LocationStatus.SUCCESS,
                    latitude = 39.90420,
                    longitude = 116.40740,
                    address = sampleAddress,
                ),
                locationDisplay = ui.settings.locationDisplay,
            ),
            true,
        )
    var fieldId by rememberSaveable { mutableStateOf<String?>(null) }
    PageScaffold(
        if (draft.id == null) stringResource(R.string.new_preset)
        else stringResource(R.string.journal_camera_edit),
        ::leave,
        actions = {
            TextButton(onClick = { reset = true }, enabled = !draft.saving) {
                Text(stringResource(R.string.edit_reset))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp)) {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                item {
                    WatermarkSample(
                        vm.renderer,
                        snapshot.copy(visible = draft.show),
                        Modifier.fillMaxWidth()
                            .aspectRatio(1.78f)
                            .clip(MaterialTheme.shapes.large)
                            .clickable { fieldId = "identity" },
                    )
                }
                item {
                    ToggleEntry(
                        Art.lucide_layers,
                        stringResource(R.string.show_watermark),
                        stringResource(template.nameRes),
                        draft.show,
                        !draft.saving,
                        vm::editorVisibility,
                    )
                }
                item {
                    OutlinedTextField(
                        draft.name,
                        vm::editorName,
                        Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.name)) },
                        singleLine = true,
                        enabled = !draft.saving,
                    )
                }
                item {
                    Entry(
                        Art.lucide_eye,
                        stringResource(R.string.editor_visibility),
                        stringResource(
                            R.string.editor_field_counts,
                            template.fields.count { it.id !in draft.hidden } +
                                draft.customFields.count { it.visible },
                            template.fields.size + draft.customFields.size,
                        ),
                    ) {
                        visibility = true
                    }
                }
                items(template.fields.sortedBy { it.order }, key = { it.id }) { field ->
                    Entry(
                        if (field.editable) Art.lucide_pencil else Art.lucide_clock_3,
                        stringResource(field.labelRes),
                        if (!field.editable) stringResource(R.string.automatic_time)
                        else
                            draft.values[field.id].orEmpty().take(45).ifBlank {
                                if (field.type == FieldType.ADDRESS)
                                    stringResource(R.string.journal_presets_auto)
                                else stringResource(R.string.journal_presets_input)
                            },
                        end = {
                            Switch(
                                field.id !in draft.hidden,
                                { vm.editorHidden(field.id, !it) },
                                enabled = field.hideable && !draft.saving,
                                colors =
                                    SwitchDefaults.colors(
                                        checkedTrackColor = LocalAccent.current,
                                        checkedThumbColor = Ink,
                                    ),
                            )
                        },
                        click =
                            if (field.editable && !draft.saving) ({ fieldId = field.id }) else null,
                    )
                }
                items(draft.customFields, key = { it.id }) { field ->
                    Entry(
                        Art.lucide_settings_2,
                        field.name,
                        field.value.take(45),
                        end = {
                            Switch(
                                field.visible,
                                { vm.customFieldVisible(field.id, it) },
                                enabled = !draft.saving,
                            )
                        },
                    ) {
                        editingId = field.id
                        customForm = true
                    }
                }
                item {
                    TextButton(
                        onClick = {
                            editingId = null
                            customForm = true
                        },
                        enabled =
                            !draft.saving &&
                                draft.customFields.size < CustomWatermarkField.MAX_COUNT,
                    ) {
                        Glyph(Art.lucide_plus)
                        Text(stringResource(R.string.add_custom_field))
                    }
                    Text(
                        stringResource(
                            R.string.custom_field_limit,
                            draft.customFields.size,
                            CustomWatermarkField.MAX_COUNT,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Action(
                stringResource(R.string.journal_presets_save),
                Modifier.padding(vertical = 8.dp),
                enabled = draft.name.isNotBlank() && !draft.saving,
                click = vm::saveEditor,
            )
        }
    }
    if (fieldId != null)
        ModalBottomSheet(
            onDismissRequest = { fieldId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.journal_presets_edit),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (fieldId == "identity") {
                    Text(stringResource(R.string.folder_label, uiFolderName(vm, draft.folderId)))
                    OutlinedTextField(
                        draft.name,
                        vm::editorName,
                        Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.name)) },
                        singleLine = true,
                    )
                }
                template.fields
                    .filter { it.editable && (fieldId == "identity" || it.id == fieldId) }
                    .forEach { field ->
                        EditorField(vm, draft.values[field.id].orEmpty(), field, !draft.saving)
                    }
                Action(stringResource(R.string.journal_presets_done)) { fieldId = null }
            }
        }
    if (visibility)
        ModalBottomSheet(onDismissRequest = { visibility = false }) {
            Text(
                stringResource(R.string.editor_visibility),
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                items(template.fields.sortedBy { it.order }, key = { it.id }) { field ->
                    ListItem(
                        headlineContent = { Text(stringResource(field.labelRes)) },
                        trailingContent = {
                            Switch(
                                field.id !in draft.hidden,
                                { vm.editorHidden(field.id, !it) },
                                enabled = field.hideable && !draft.saving,
                            )
                        },
                    )
                }
                items(draft.customFields, key = { it.id }) { field ->
                    ListItem(
                        headlineContent = { Text(field.name) },
                        trailingContent = {
                            Switch(
                                field.visible,
                                { vm.customFieldVisible(field.id, it) },
                                enabled = !draft.saving,
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    if (customForm)
        ModalBottomSheet(
            onDismissRequest = { customForm = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val field = draft.customFields.firstOrNull { it.id == editingId }
            var name by rememberSaveable(field?.id) { mutableStateOf(field?.name.orEmpty()) }
            var value by rememberSaveable(field?.id) { mutableStateOf(field?.value.orEmpty()) }
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.custom_fields),
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedTextField(
                    name,
                    { name = it.take(40) },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.custom_field_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value,
                    { value = it.take(500) },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.custom_field_value)) },
                    maxLines = 4,
                )
                if (field != null) {
                    val index = draft.customFields.indexOfFirst { it.id == field.id }
                    Row {
                        TextButton(
                            onClick = { vm.moveCustomField(field.id, -1) },
                            enabled = index > 0,
                        ) {
                            Text(stringResource(R.string.move_up))
                        }
                        TextButton(
                            onClick = { vm.moveCustomField(field.id, 1) },
                            enabled = index < draft.customFields.lastIndex,
                        ) {
                            Text(stringResource(R.string.move_down))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { deletingCustom = field }) {
                            Text(
                                stringResource(R.string.journal_presets_remove_field),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Action(stringResource(R.string.journal_presets_done), enabled = name.isNotBlank()) {
                    if (field == null) vm.addCustomField(name, value)
                    else vm.editCustomField(field.id, name, value)
                    customForm = false
                }
            }
        }
    deletingCustom?.let { field ->
        Confirm(
            stringResource(R.string.journal_presets_remove_title),
            stringResource(R.string.delete_custom_field_body, field.name),
            stringResource(R.string.journal_presets_remove_field),
            { deletingCustom = null },
        ) {
            vm.removeCustomField(field.id)
            deletingCustom = null
            customForm = false
        }
    }
    if (reset)
        Confirm(
            stringResource(R.string.journal_presets_reset_title),
            stringResource(R.string.editor_reset_body),
            stringResource(R.string.journal_presets_restore),
            { reset = false },
            Art.lucide_undo_2,
            true,
        ) {
            vm.resetEditor()
            reset = false
        }
    if (discard)
        Confirm(
            stringResource(R.string.journal_presets_discard_title),
            stringResource(R.string.discard_message),
            stringResource(R.string.discard),
            { discard = false },
            Art.lucide_undo_2,
        ) {
            discard = false
            back()
        }
}

@Composable
private fun EditorField(
    vm: CameraViewModel,
    value: String,
    field: WatermarkField,
    enabled: Boolean,
) {
    val address = field.type == FieldType.ADDRESS
    OutlinedTextField(
        value,
        { vm.editorField(field.id, it) },
        Modifier.fillMaxWidth(),
        label = {
            Text(stringResource(if (address) R.string.editor_manual_address else field.labelRes))
        },
        placeholder = {
            Text(
                stringResource(
                    if (address) R.string.editor_auto_address else R.string.editor_optional
                )
            )
        },
        enabled = enabled,
        minLines = 1,
        maxLines = if (field.id == "note") 4 else 2,
        keyboardOptions =
            KeyboardOptions(
                keyboardType =
                    if (field.type == FieldType.NUMBER) KeyboardType.Decimal else KeyboardType.Text
            ),
        trailingIcon = {
            if (value.isNotEmpty())
                IconButton(onClick = { vm.editorField(field.id, "") }, enabled = enabled) {
                    Icon(Icons.Default.Clear, stringResource(R.string.clear))
                }
        },
    )
}

@Composable
private fun templateName(vm: CameraViewModel, id: String): String =
    vm.registry.templates.firstOrNull { it.id == id }?.let { stringResource(it.nameRes) }
        ?: stringResource(R.string.unknown_template, id)

@Composable
private fun uiFolderName(vm: CameraViewModel, id: String?): String {
    val ui by vm.ui.collectAsStateWithLifecycle()
    return ui.folders.firstOrNull { it.id == id }?.name ?: stringResource(R.string.library_root)
}

/** Breadcrumbs use stable folder IDs so renames and process restoration remain safe. */
@Composable
private fun FolderBreadcrumb(
    folders: List<PresetFolder>,
    folderId: String?,
    open: (String?) -> Unit,
) {
    val path = mutableListOf<PresetFolder>()
    var current = folderId
    val visited = mutableSetOf<String>()
    while (current != null && visited.add(current)) {
        val parent = folders.firstOrNull { it.id == current } ?: break
        path.add(0, parent)
        current = parent.parentId
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { open(null) }) {
            Icon(Icons.Default.Home, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.library_root))
        }
        path.forEach { item ->
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                null,
                Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { open(item.id) }) { Text(item.name) }
        }
    }
}

@Composable
private fun FolderNameDialog(
    initial: String,
    renaming: Boolean,
    siblings: List<String>,
    dismiss: () -> Unit,
    save: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    val valid = value.isNotBlank() && siblings.none { it.equals(value.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(if (renaming) R.string.rename else R.string.new_folder)) },
        text = {
            OutlinedTextField(
                value,
                { value = it.take(80) },
                label = { Text(stringResource(R.string.folder_name)) },
                singleLine = true,
                isError = value.isNotBlank() && !valid,
                supportingText = {
                    if (value.isNotBlank() && !valid) Text(stringResource(R.string.folder_invalid))
                },
            )
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { save(value.trim()) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun FolderDestinationDialog(
    folders: List<PresetFolder>,
    sourceId: String?,
    dismiss: () -> Unit,
    move: (String?) -> Unit,
) {
    var current by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = folders.firstOrNull { it.id == current }
    LaunchedEffect(folders) { if (current != null && folder == null) current = null }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.move_to_folder)) },
        text = {
            Column {
                FolderBreadcrumb(folders, current) { current = it }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    if (current != null)
                        item {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.parent_folder)) },
                                leadingContent = { Icon(Icons.Default.FolderOpen, null) },
                                modifier = Modifier.clickable { current = folder?.parentId },
                            )
                        }
                    items(folders.filter { it.parentId == current }, key = { it.id }) { child ->
                        ListItem(
                            headlineContent = { Text(child.name) },
                            leadingContent = { Icon(Icons.Default.Folder, null) },
                            modifier = Modifier.clickable { current = child.id },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = current != sourceId, onClick = { move(current) }) {
                Text(stringResource(R.string.move_here))
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
