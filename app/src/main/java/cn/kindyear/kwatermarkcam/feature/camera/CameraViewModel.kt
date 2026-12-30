package cn.kindyear.kwatermarkcam.feature.camera

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.core.camera.CameraController
import cn.kindyear.kwatermarkcam.core.datastore.SettingsStore
import cn.kindyear.kwatermarkcam.core.enterprise.*
import cn.kindyear.kwatermarkcam.core.location.LocationSource
import cn.kindyear.kwatermarkcam.core.storage.*
import cn.kindyear.kwatermarkcam.core.watermark.*
import cn.kindyear.kwatermarkcam.domain.model.*
import cn.kindyear.kwatermarkcam.domain.repository.PresetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Camera page data is derived from repositories plus a small immutable session state. */
data class CameraUiState(
    val settings: AppSettings = AppSettings(),
    val presets: List<WatermarkPreset> = emptyList(),
    val selectedPreset: WatermarkPreset? = null,
    val photos: List<PhotoRecord> = emptyList(),
    val loading: Boolean = true,
    val dataError: Boolean = false,
    val folders: List<PresetFolder> = emptyList(),
)

data class CaptureState(
    val capturing: Boolean = false,
    val saving: Boolean = false,
    val pending: PendingPhoto? = null,
    val recovering: Boolean = true,
    val lastPhoto: PhotoRecord? = null,
    val backgroundSaves: Int = 0,
) {
    val controlsLocked
        get() = capturing || saving || recovering

    val busy
        get() = controlsLocked || backgroundSaves > 0

    fun canShoot(enterprise: Boolean) =
        !controlsLocked && pending == null && backgroundSaves < (if (enterprise) 1 else 2)
}

data class EditorUiState(
    val id: String? = null,
    val templateId: String = "construction-default",
    val name: String = "",
    val values: Map<String, String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    val saving: Boolean = false,
    val originalName: String = "",
    val originalValues: Map<String, String> = values,
    val originalHidden: Set<String> = hidden,
    val folderId: String? = null,
    val show: Boolean = true,
    val originalShow: Boolean = show,
    val customFields: List<CustomWatermarkField> = emptyList(),
    val originalCustomFields: List<CustomWatermarkField> = customFields,
) {
    val dirty
        get() =
            show != originalShow ||
                name != originalName ||
                values != originalValues ||
                hidden != originalHidden ||
                customFields != originalCustomFields
}

sealed interface UiEvent {
    data class Message(val resource: Int, val retrySave: Boolean = false) : UiEvent

    data class TextMessage(val text: String) : UiEvent

    data object EditorSaved : UiEvent
}

@HiltViewModel
class CameraViewModel
@Inject
constructor(
    val camera: CameraController,
    val registry: TemplateRegistry,
    val renderer: WatermarkRenderer,
    private val presets: PresetRepository,
    private val settings: SettingsStore,
    val photoRepository: PhotoRepository,
    private val location: LocationSource,
    val enterprise: EnterpriseRepository,
    private val enterpriseRenderer: EnterpriseRenderer,
) : ViewModel() {
    private val enterprisePreview = MutableStateFlow<EnterpriseScene?>(null)
    val cloudWatermark = enterprisePreview.asStateFlow()
    val enterpriseState = enterprise.state

    fun bindEnterprise(code: String) = enterpriseAction {
        enterprise.activateBinding(code)
        eventChannel.send(UiEvent.Message(R.string.enterprise_binding_success))
    }

    fun enterpriseAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                eventChannel.send(UiEvent.TextMessage(e.message ?: "企业操作失败"))
            }
        }
    }

    private val mutableUi = MutableStateFlow(CameraUiState())
    val ui = mutableUi.asStateFlow()
    private val mutableCapture = MutableStateFlow(CaptureState())
    val capture = mutableCapture.asStateFlow()
    private val mutableEditor = MutableStateFlow(EditorUiState())
    val editor = mutableEditor.asStateFlow()
    private val mutableLocation = MutableStateFlow(LocationSnapshot())
    val currentLocation = mutableLocation.asStateFlow()
    private val time = MutableStateFlow(System.currentTimeMillis())
    val offlineRemaining =
        combine(enterprise.state, mutableCapture, time.map { it / 15000 }.distinctUntilChanged()) {
                org,
                capture,
                _ ->
                org.enabled && !capture.busy
            }
            .map { active ->
                try {
                    if (active) enterprise.offlineRemaining() else null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Enterprise", "Offline status unavailable", e)
                    null
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    val enterpriseIssue =
        combine(enterprise.state, mutableLocation, time) { state, location, _ ->
                enterprise.captureIssue(state, location)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    val watermark: StateFlow<WatermarkSnapshot?> =
        combine(ui, time, mutableLocation) { state, now, position ->
                state.selectedPreset?.let {
                    registry.snapshot(
                        it,
                        WatermarkContext(
                            now,
                            position,
                            locationDisplay = state.settings.locationDisplay,
                        ),
                        state.settings.watermark,
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val eventChannel = Channel<UiEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()
    private var dataJob: Job? = null
    private var locationJob: Job? = null
    private var clockJob: Job? = null
    private var active = false
    private var lastEnterpriseSync = 0L

    init {
        loadData()
        recover()
        viewModelScope.launch {
            combine(enterprise.state, time, mutableLocation, ui) { state, _, position, cameraUi ->
                    Triple(state, position, cameraUi.settings.wideAspect)
                }
                .collect { (state, position, wide) ->
                    if (!state.enabled) {
                        enterprisePreview.value = null
                        return@collect
                    }
                    val document =
                        enterprise.selectedDocument()
                            ?: run {
                                enterprisePreview.value = null
                                return@collect
                            }
                    try {
                        enterprisePreview.value =
                            enterpriseRenderer.compile(
                                document,
                                enterprise.previewContext(
                                    position.latitude,
                                    position.longitude,
                                    position.address,
                                ),
                                1080,
                                if (wide) 1920 else 1440,
                            )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        enterprisePreview.value = null
                        Log.w("Enterprise", "Preview unavailable", e)
                    }
                }
        }
    }

    fun loadData() {
        dataJob?.cancel()
        dataJob =
            viewModelScope.launch {
                try {
                    presets.ensureDefaults()
                    combine(
                            settings.settings,
                            presets.presets,
                            photoRepository.photos,
                            presets.folders,
                        ) { config, all, photos, folders ->
                            val template = registry.template(config.templateId)
                            val available = all.filter { it.templateId == template.id }
                            val selected =
                                all.firstOrNull { it.id == config.presetId }
                                    ?: available.firstOrNull()
                                    ?: all.firstOrNull()
                            CameraUiState(
                                config,
                                all,
                                selected,
                                photos,
                                loading = false,
                                folders = folders,
                            )
                        }
                        .collect { value ->
                            val locationChanged =
                                mutableUi.value.settings.location != value.settings.location ||
                                    mutableUi.value.settings.locationDisplay !=
                                        value.settings.locationDisplay
                            mutableUi.value = value
                            val selected = value.selectedPreset
                            if (
                                selected != null &&
                                    (selected.id != value.settings.presetId ||
                                        selected.templateId != value.settings.templateId)
                            )
                                settings.select(selected.templateId, selected.id)
                            if (locationChanged && active) refreshLocation()
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("CameraViewModel", "Data subscription failed", e)
                    mutableUi.value = mutableUi.value.copy(loading = false, dataError = true)
                    eventChannel.send(UiEvent.Message(R.string.data_failed))
                }
            }
    }

    init {
        viewModelScope.launch {
            enterprise.state
                .map { it.enabled }
                .distinctUntilChanged()
                .collect { if (active) refreshLocation() }
        }
    }

    fun foreground(value: Boolean) {
        active = value
        clockJob?.cancel()
        if (value) {
            if (enterprise.checkLocationPermission())
                viewModelScope.launch {
                    eventChannel.send(UiEvent.TextMessage(enterprise.state.value.message))
                }
            if (
                enterprise.state.value.activated &&
                    android.os.SystemClock.elapsedRealtime() - lastEnterpriseSync > 60_000
            ) {
                lastEnterpriseSync = android.os.SystemClock.elapsedRealtime()
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        enterprise.syncAndUpload()
                    }
                }
            }
            clockJob =
                viewModelScope.launch {
                    while (isActive) {
                        time.value = System.currentTimeMillis()
                        delay(1_000)
                    }
                }
            refreshLocation()
        } else {
            locationJob?.cancel()
            locationJob = null
        }
    }

    fun refreshLocation() {
        locationJob?.cancel()
        if (!active) return
        if (!mutableUi.value.settings.location && !enterprise.state.value.enabled) {
            mutableLocation.value = LocationSnapshot()
            return
        }
        locationJob =
            viewModelScope.launch {
                location
                    .observe(
                        resolveAddress =
                            mutableUi.value.settings.locationDisplay == LocationDisplay.NEARBY_NAME,
                        highAccuracy = enterprise.state.value.enabled,
                    )
                    .collect { mutableLocation.value = it }
            }
    }

    fun bool(key: String, value: Boolean) = operation {
        if ((key == "watermark" || key == "location" && !value) && enterprise.state.value.enabled)
            return@operation
        settings.boolean(key, value)
    }

    fun appearance(theme: String? = null, dynamic: Boolean? = null, accent: Int? = null) =
        operation {
            settings.appearance(theme, dynamic, accent)
        }

    fun text(key: String, value: String) = operation { settings.text(key, value) }

    fun select(preset: WatermarkPreset) = operation {
        settings.select(preset.templateId, preset.id)
    }

    fun applyTemplate(templateId: String, presetId: String?) = operation {
        if (!enterprise.state.value.enabled)
            settings.select(templateId, presetId ?: presets.ensureTemplate(templateId), true)
    }

    fun template(id: String) = operation { settings.select(id, presets.ensureTemplate(id)) }

    fun pin(preset: WatermarkPreset) = operation { presets.pin(preset.id, !preset.isPinned) }

    fun duplicate(preset: WatermarkPreset) = operation { presets.duplicate(preset.id) }

    fun rename(id: String, value: String) = operation { presets.rename(id, value) }

    // The subscription repairs selection from the committed library snapshot. Reading
    // selectedPreset after deletion races Room's Flow and can miss the deleted selection.
    fun delete(preset: WatermarkPreset) = operation { presets.delete(preset.id) }

    fun reorderFolder(folderId: String?, ids: List<String>) = operation {
        presets.reorderFolder(folderId, ids)
    }

    fun createFolder(name: String, parentId: String?) = folderOperation {
        presets.createFolder(name, parentId)
    }

    fun renameFolder(id: String, name: String) = folderOperation { presets.renameFolder(id, name) }

    fun deleteFolder(id: String) = operation { presets.deleteFolder(id) }

    fun movePreset(id: String, folderId: String?) = operation { presets.move(id, folderId) }

    private fun folderOperation(block: suspend () -> Unit) {
        operation {
            try {
                block()
            } catch (e: IllegalArgumentException) {
                Log.w("CameraViewModel", "Invalid folder operation", e)
                eventChannel.send(UiEvent.Message(R.string.folder_invalid))
            }
        }
    }

    private fun operation(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CameraViewModel", "Operation failed", e)
                eventChannel.send(UiEvent.Message(R.string.data_failed))
            }
        }
    }

    fun beginEditor(
        preset: WatermarkPreset?,
        folderId: String? = null,
        newTemplateId: String? = null,
    ) {
        val templateId = preset?.templateId ?: newTemplateId ?: mutableUi.value.settings.templateId
        val values = preset?.fieldValues?.toMap() ?: registry.defaults(templateId)
        val name = preset?.name.orEmpty()
        val hidden = preset?.hiddenFields?.toSet() ?: emptySet()
        mutableEditor.value =
            EditorUiState(
                preset?.id,
                templateId,
                name,
                values,
                hidden,
                originalName = name,
                originalValues = values,
                originalHidden = hidden,
                folderId = preset?.folderId ?: folderId,
                show = mutableUi.value.settings.watermark,
                customFields = preset?.customFields.orEmpty(),
            )
    }

    fun editorVisibility(show: Boolean) {
        mutableEditor.update { it.copy(show = show) }
    }

    fun editorName(value: String) {
        mutableEditor.update { it.copy(name = value.take(80)) }
    }

    fun editorField(id: String, value: String) {
        mutableEditor.update { it.copy(values = it.values + (id to value.take(500))) }
    }

    fun editorHidden(id: String, hidden: Boolean) {
        mutableEditor.update { it.copy(hidden = if (hidden) it.hidden + id else it.hidden - id) }
    }

    fun addCustomField(name: String, value: String) {
        if (
            name.isBlank() ||
                mutableEditor.value.customFields.size >= CustomWatermarkField.MAX_COUNT
        )
            return
        mutableEditor.update {
            it.copy(
                customFields =
                    it.customFields +
                        CustomWatermarkField(
                            "custom:" + UUID.randomUUID(),
                            name.trim().take(40),
                            value.take(500),
                        )
            )
        }
    }

    fun editCustomField(id: String, name: String, value: String) {
        if (name.isBlank()) return
        mutableEditor.update {
            it.copy(
                customFields =
                    it.customFields.map { f ->
                        if (f.id == id) f.copy(name = name.trim().take(40), value = value.take(500))
                        else f
                    }
            )
        }
    }

    fun customFieldVisible(id: String, visible: Boolean) {
        mutableEditor.update {
            it.copy(
                customFields =
                    it.customFields.map { f -> if (f.id == id) f.copy(visible = visible) else f }
            )
        }
    }

    fun removeCustomField(id: String) {
        mutableEditor.update {
            it.copy(customFields = it.customFields.filterNot { f -> f.id == id })
        }
    }

    fun moveCustomField(id: String, direction: Int) {
        mutableEditor.update { state ->
            val index = state.customFields.indexOfFirst { it.id == id }
            val target = index + direction
            if (index >= 0 && target in state.customFields.indices)
                state.copy(
                    customFields =
                        state.customFields.toMutableList().apply { add(target, removeAt(index)) }
                )
            else state
        }
    }

    fun resetEditor() {
        mutableEditor.update {
            it.copy(values = registry.defaults(it.templateId), hidden = emptySet())
        }
    }

    fun saveEditor() {
        val draft = mutableEditor.value
        if (draft.saving || draft.name.isBlank()) return
        mutableEditor.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val id =
                    presets.saveDraft(
                        draft.id,
                        draft.templateId,
                        draft.name,
                        draft.values,
                        draft.hidden,
                        draft.folderId,
                        draft.customFields,
                    )
                settings.select(
                    draft.templateId,
                    id,
                    draft.show.takeUnless { enterprise.state.value.enabled },
                )
                mutableEditor.update {
                    it.copy(
                        id = id,
                        originalShow = draft.show,
                        saving = false,
                        originalName = draft.name,
                        originalValues = draft.values,
                        originalHidden = draft.hidden,
                        originalCustomFields = draft.customFields,
                    )
                }
                eventChannel.send(UiEvent.EditorSaved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CameraViewModel", "Draft save failed", e)
                mutableEditor.update { it.copy(saving = false) }
                eventChannel.send(UiEvent.Message(R.string.data_failed))
            }
        }
    }

    private fun recover() {
        viewModelScope.launch {
            try {
                mutableCapture.update {
                    it.copy(pending = photoRepository.recover(), recovering = false)
                }
            } catch (e: Exception) {
                Log.e("CameraViewModel", "Capture recovery failed", e)
                mutableCapture.update { it.copy(recovering = false) }
                eventChannel.send(UiEvent.Message(R.string.capture_recovery_failed))
            }
        }
    }

    // At most two private JPEGs in flight. Decode and publish one at a time in shutter order.
    private val photoWriter = Mutex()

    /** Synchronous busy guard freezes a new snapshot at the exact shutter action. */
    fun shoot() {
        val state = mutableCapture.value
        val selected = mutableUi.value.selectedPreset ?: return
        if (!state.canShoot(enterprise.state.value.enabled) || !camera.state.value.ready) return
        val frozen =
            registry.snapshot(
                selected,
                WatermarkContext(
                    System.currentTimeMillis(),
                    mutableLocation.value,
                    locationDisplay = mutableUi.value.settings.locationDisplay,
                ),
                mutableUi.value.settings.watermark,
            )
        mutableCapture.value = state.copy(capturing = true)
        viewModelScope.launch {
            var pending: PendingPhoto? = null
            var background = false
            try {
                val payload =
                    if (enterprise.state.value.enabled) {
                        val position = mutableLocation.value
                        enterprise.prepareCapture(
                            position.latitude,
                            position.longitude,
                            position.address,
                            mutableUi.value.settings.locationDisplay == LocationDisplay.COORDINATES,
                            position.accuracy,
                            position.measuredAt,
                            position.mocked,
                        )
                    } else null
                val captureSnapshot =
                    if (payload != null)
                        WatermarkSnapshot(
                            "enterprise:" + payload.getJSONObject("ticket").getString("templateId"),
                            payload.getJSONObject("ticket").getString("templateId"),
                            "",
                            emptyList(),
                            true,
                            payload.getJSONObject("context").getLong("timestamp"),
                        )
                    else frozen
                pending = photoRepository.create(captureSnapshot)
                if (payload != null) {
                    photoRepository.attachEnterprise(pending, payload)
                    viewModelScope.launch(Dispatchers.IO) { runCatching { enterprise.replenish() } }
                }
                camera.takePhoto(pending.original)
                if (payload == null) {
                    background = true
                    mutableCapture.update {
                        it.copy(capturing = false, backgroundSaves = it.backgroundSaves + 1)
                    }
                    photoWriter.withLock { savePending(pending, quiet = true) }
                } else {
                    mutableCapture.update {
                        it.copy(capturing = false, saving = true, pending = pending)
                    }
                    savePending(pending, quiet = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CameraViewModel", "Capture failed", e)
                if (pending != null && pending.original.length() > 0)
                    mutableCapture.update { it.copy(pending = it.pending ?: pending) }
                else if (pending != null) {
                    try {
                        photoRepository.discard(pending)
                    } catch (cleanup: Exception) {
                        Log.e("CameraViewModel", "Failed to discard incomplete capture", cleanup)
                    }
                }
                eventChannel.send(
                    if (enterprise.state.value.enabled) UiEvent.TextMessage(e.message ?: "企业拍摄失败")
                    else UiEvent.Message(R.string.capture_failed)
                )
            } finally {
                mutableCapture.update {
                    if (background) it.copy(backgroundSaves = it.backgroundSaves - 1)
                    else it.copy(capturing = false, saving = false)
                }
            }
        }
    }

    /** Photo editing shares the capture save state/journal, preventing competing saves or shots. */
    fun savePhotoEdit(photo: PhotoRecord, edits: PhotoEdits) {
        val state = mutableCapture.value
        if (state.busy || state.pending != null) return
        mutableCapture.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val pending = photoRepository.prepareEdit(photo, edits)
                mutableCapture.update { it.copy(pending = pending) }
                savePending(pending)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("CameraViewModel", "Photo edit failed; source retained", error)
                eventChannel.send(
                    UiEvent.Message(
                        if (error is PhotoMemoryException) R.string.processing_memory
                        else R.string.edit_failed
                    )
                )
            } finally {
                mutableCapture.update { it.copy(saving = false) }
            }
        }
    }

    private val deleting = MutableStateFlow(false)
    val deletingPhotos = deleting.asStateFlow()

    fun deletePhotos(photos: List<PhotoRecord>) {
        if (photos.isEmpty() || mutableCapture.value.busy || !deleting.compareAndSet(false, true))
            return
        viewModelScope.launch {
            try {
                if (photos.any { !photoRepository.canDeleteLocal(it) }) {
                    eventChannel.send(UiEvent.Message(R.string.photo_protected))
                    return@launch
                }
                for (photo in photos) {
                    photoRepository.deleteLocal(photo)
                    mutableCapture.update { state ->
                        state.copy(lastPhoto = state.lastPhoto?.takeUnless { it.id == photo.id })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Gallery", "Local photo removal failed", e)
                eventChannel.send(UiEvent.Message(R.string.photo_action_failed))
            } finally {
                deleting.value = false
            }
        }
    }

    fun retrySave() {
        val state = mutableCapture.value
        val pending = state.pending ?: return
        if (state.busy) return
        mutableCapture.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                savePending(pending)
                if (mutableCapture.value.pending == null) recoverNext()
            } finally {
                mutableCapture.update { it.copy(saving = false) }
            }
        }
    }

    private suspend fun savePending(pending: PendingPhoto, quiet: Boolean = false) {
        try {
            val result = photoRepository.save(pending)
            mutableCapture.update {
                it.copy(
                    pending =
                        if (!result.recordWritten) it.pending ?: pending
                        else it.pending?.takeUnless { failed -> failed.id == pending.id },
                    lastPhoto = result.record,
                )
            }
            if (!quiet || !result.recordWritten)
                eventChannel.send(
                    UiEvent.Message(
                        if (result.recordWritten) R.string.saved else R.string.save_record_warning
                    )
                )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableCapture.update { it.copy(pending = it.pending ?: pending) }
            Log.e("CameraViewModel", "Save failed; retained capture", e)
            eventChannel.send(
                UiEvent.Message(
                    if (e is PhotoMemoryException) R.string.processing_memory
                    else R.string.save_failed,
                    retrySave = true,
                )
            )
        }
    }

    private suspend fun recoverNext() {
        try {
            val next = photoRepository.recover()
            mutableCapture.update { it.copy(pending = next) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            eventChannel.send(UiEvent.Message(R.string.capture_recovery_failed))
        }
    }

    fun discardPending() {
        val pending = mutableCapture.value.pending ?: return
        if (mutableCapture.value.busy) return
        mutableCapture.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                photoRepository.discard(pending)
                mutableCapture.update { it.copy(pending = photoRepository.recover()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CameraViewModel", "Discard failed", e)
                eventChannel.send(UiEvent.Message(R.string.data_failed))
            } finally {
                mutableCapture.update { it.copy(saving = false) }
            }
        }
    }

    override fun onCleared() {
        camera.unbind()
    }
}
