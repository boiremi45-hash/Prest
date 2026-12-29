package com.example.ui.studio

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.example.data.model.AdjustSettings
import com.example.data.model.AnimationSettings
import com.example.data.model.AspectPreset
import com.example.data.model.AudioTrackItem
import com.example.data.model.CanvasFitMode
import com.example.data.model.CapCutEffectType
import com.example.data.model.CatalogEffectSpec
import com.example.data.model.ClipTimelineSpan
import com.example.data.model.CropSettings
import com.example.data.model.CurvePoint
import com.example.data.model.CurveSpeedPreset
import com.example.data.model.EasingGraph
import com.example.data.model.EditorLayoutMode
import com.example.data.model.ExportRecord
import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.KeyframeEvaluator
import com.example.data.model.KeyframeNode
import com.example.data.model.LunaEffectsCatalog
import com.example.data.model.LunaProjectSummary
import com.example.data.model.MaskSettings
import com.example.data.model.MotionBlurSettings
import com.example.data.model.OverlayTrackItem
import com.example.data.model.PersistedProjectState
import com.example.data.model.PresetCategory
import com.example.data.model.PresetKeyframeStretchHelper
import com.example.data.model.PreviewQuality
import com.example.data.model.RgbCurvesSpec
import com.example.data.model.RigBone
import com.example.data.model.SpeedCurvePoint
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.StabilizeMode
import com.example.data.model.TextKeyframeEvaluator
import com.example.data.model.TextKeyframeNode
import com.example.data.model.TextTrackItem
import com.example.data.model.TimelineSnapshot
import com.example.data.model.TimelineTrackConfig
import com.example.data.model.TimelineTrackKind
import com.example.data.model.TimesliceMode
import com.example.data.model.TimesliceSettings
import com.example.data.model.TransformSettings
import com.example.data.model.TransitionSpec
import com.example.data.model.TransitionType
import com.example.data.model.VelocityPreset
import com.example.data.model.VideoClipSegment
import com.example.data.model.VideoEffectLayer
import com.example.data.model.VolumeKeyframeEvaluator
import com.example.data.model.VolumeKeyframeNode
import com.example.data.model.computeTotalVideoDurationMs
import com.example.data.model.computeTrackSpans
import com.example.data.model.defaultTimelineTracks
import com.example.data.model.fillCanvasZoomPercent
import com.example.data.repository.PresetRepository
import com.example.domain.ai.AiXmlInterpretResult
import com.example.domain.ai.AiXmlPresetInterpreter
import com.example.domain.assistant.AssistantTimelineContext
import com.example.domain.assistant.LunaUpscaleResult
import com.example.domain.cc.XmlCcApplier
import com.example.domain.cc.XmlCcParser
import com.example.domain.enhancer.EnhanceInterpolation
import com.example.domain.enhancer.EnhanceResolution
import com.example.domain.enhancer.EnhanceSettings
import com.example.domain.enhancer.EnhancerVideoProcessor
import com.example.domain.video.DynamicEffectExtension
import com.example.domain.video.ExportConfig
import com.example.domain.video.ExportUiState
import com.example.domain.video.LunaDynamicEffectRegistry
import com.example.domain.video.PreRenderProgressState
import com.example.domain.video.ProxyEffectPreviewCache
import com.example.domain.video.UiState
import com.example.domain.video.VideoEffectsEngine
import com.example.domain.video.VideoExportManager
import com.example.domain.video.VideoMetadata
import com.example.domain.video.VideoReverseProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

enum class AutosaveStatus {
    IDLE,
    SAVING,
    SAVED,
}

data class ReverseProgressState(
    val currentClipIndex: Int,
    val totalClips: Int,
    val clipName: String,
    val percent: Int,
    val statusLabel: String,
)

@UnstableApi
class StudioViewModel(
    private val repository: PresetRepository,
    private val exportManager: VideoExportManager,
) : ViewModel() {

    val presetsState: StateFlow<UiState<List<CcPreset>>> = repository.observePresets()
        .map<List<CcPreset>, UiState<List<CcPreset>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing CCs", error)
            emit(UiState.Error(error.message ?: "Failed to load CC library"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val exportsState: StateFlow<UiState<List<ExportRecord>>> = repository.observeExports()
        .map<List<ExportRecord>, UiState<List<ExportRecord>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            emit(UiState.Error(error.message ?: "Failed to load export history"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val starterPreset = PresetRepository.starterCcPresets().first()
    private val _selectedVideo = MutableStateFlow<VideoMetadata?>(null)
    val selectedVideo: StateFlow<VideoMetadata?> = _selectedVideo.asStateFlow()

    private val _filmstripThumbnails = MutableStateFlow<List<ImageBitmap>>(emptyList())
    val filmstripThumbnails: StateFlow<List<ImageBitmap>> = _filmstripThumbnails.asStateFlow()

    private val _clipThumbnails = MutableStateFlow<Map<String, List<ImageBitmap>>>(emptyMap())
    val clipThumbnails: StateFlow<Map<String, List<ImageBitmap>>> = _clipThumbnails.asStateFlow()

    private val _activeProjectId = MutableStateFlow(UUID.randomUUID().toString())
    private val _activeProjectThumbnailPath = MutableStateFlow<String?>(null)

    private val _autosaveStatus = MutableStateFlow(AutosaveStatus.IDLE)
    val autosaveStatus: StateFlow<AutosaveStatus> = _autosaveStatus.asStateFlow()

    private val _reverseProgress = MutableStateFlow<ReverseProgressState?>(null)
    val reverseProgress: StateFlow<ReverseProgressState?> = _reverseProgress.asStateFlow()

    private val _snapshot = MutableStateFlow(
        TimelineSnapshot(
            clips = listOf(VideoClipSegment(id = "clip_main_1", displayName = "Import Video Clip")),
            activePreset = CcPreset(),
            ccEnabled = true,
        )
    )
    val snapshot: StateFlow<TimelineSnapshot> = _snapshot.asStateFlow()

    val activePreset: StateFlow<CcPreset> = _snapshot
        .map { it.activePreset }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CcPreset())

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _selectedOverlayId = MutableStateFlow<String?>(null)
    val selectedOverlayId: StateFlow<String?> = _selectedOverlayId.asStateFlow()

    private val _selectedEffectId = MutableStateFlow<String?>(null)
    val selectedEffectId: StateFlow<String?> = _selectedEffectId.asStateFlow()

    private val _selectedTextId = MutableStateFlow<String?>(null)
    val selectedTextId: StateFlow<String?> = _selectedTextId.asStateFlow()

    private val _selectedAudioId = MutableStateFlow<String?>(null)
    val selectedAudioId: StateFlow<String?> = _selectedAudioId.asStateFlow()

    private val _selectedCcTrackId = MutableStateFlow<String?>(null)
    val selectedCcTrackId: StateFlow<String?> = _selectedCcTrackId.asStateFlow()

    private val _keyframeModeEnabled = MutableStateFlow(false)
    val keyframeModeEnabled: StateFlow<Boolean> = _keyframeModeEnabled.asStateFlow()

    private val _selectedKeyframeId = MutableStateFlow<String?>(null)
    val selectedKeyframeId: StateFlow<String?> = _selectedKeyframeId.asStateFlow()

    private val _selectedVolumeKeyframeId = MutableStateFlow<String?>(null)
    val selectedVolumeKeyframeId: StateFlow<String?> = _selectedVolumeKeyframeId.asStateFlow()

    private val _bypassEffects = MutableStateFlow(false)
    val bypassEffects: StateFlow<Boolean> = _bypassEffects.asStateFlow()

    private val _projectTitle = MutableStateFlow("LUNA Studio Edit")
    val projectTitle: StateFlow<String> = _projectTitle.asStateFlow()

    private val _aspectPreset = MutableStateFlow(AspectPreset.RATIO_9_16)
    val aspectPreset: StateFlow<AspectPreset> = _aspectPreset.asStateFlow()

    private val _projectResolution = MutableStateFlow("1080p")
    val projectResolution: StateFlow<String> = _projectResolution.asStateFlow()

    private val _projectFps = MutableStateFlow(60)
    val projectFps: StateFlow<Int> = _projectFps.asStateFlow()

    private val _customCanvasWidth = MutableStateFlow(1080)
    val customCanvasWidth: StateFlow<Int> = _customCanvasWidth.asStateFlow()

    private val _customCanvasHeight = MutableStateFlow(1920)
    val customCanvasHeight: StateFlow<Int> = _customCanvasHeight.asStateFlow()

    private val _canvasFitMode = MutableStateFlow(CanvasFitMode.FIT)
    val canvasFitMode: StateFlow<CanvasFitMode> = _canvasFitMode.asStateFlow()

    private val _layoutGlitchNonce = MutableStateFlow(0)
    val layoutGlitchNonce: StateFlow<Int> = _layoutGlitchNonce.asStateFlow()

    private val _selectedBoneId = MutableStateFlow<String?>(null)
    val selectedBoneId: StateFlow<String?> = _selectedBoneId.asStateFlow()

    private val _isDrawingBoneMode = MutableStateFlow(false)
    val isDrawingBoneMode: StateFlow<Boolean> = _isDrawingBoneMode.asStateFlow()

    private val _previewCatalogEffect = MutableStateFlow<CatalogEffectSpec?>(null)
    val previewCatalogEffect: StateFlow<CatalogEffectSpec?> = _previewCatalogEffect.asStateFlow()

    private val _previewQuality = MutableStateFlow(PreviewQuality.AUTO)
    val previewQuality: StateFlow<PreviewQuality> = _previewQuality.asStateFlow()

    private val _autoDroppedTo360p = MutableStateFlow(false)
    val autoDroppedTo360p: StateFlow<Boolean> = _autoDroppedTo360p.asStateFlow()

    val cachedProxyUris: StateFlow<Map<String, String>> = ProxyEffectPreviewCache.cachedProxyUris
    val isProxyCaching: StateFlow<Boolean> = ProxyEffectPreviewCache.isCaching
    val preRenderProgress: StateFlow<PreRenderProgressState> = ProxyEffectPreviewCache.progressState
    val installedExtensions: StateFlow<List<DynamicEffectExtension>> = LunaDynamicEffectRegistry.extensions

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _timelineZoom = MutableStateFlow(1.0f)
    val timelineZoom: StateFlow<Float> = _timelineZoom.asStateFlow()

    private val undoStack = ArrayDeque<TimelineSnapshot>()
    private val redoStack = ArrayDeque<TimelineSnapshot>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    val recentProjects: StateFlow<List<LunaProjectSummary>> = repository.observeProjects()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _amAssistantLog = MutableStateFlow<List<String>>(emptyList())
    val amAssistantLog: StateFlow<List<String>> = _amAssistantLog.asStateFlow()

    fun recordAmAssistantNotice(message: String) {
        if (message.isBlank()) return
        _amAssistantLog.value = (_amAssistantLog.value + message).takeLast(12)
    }

    private var autosaveJob: Job? = null
    private var hasModifiedInSession = false
    private var hasShownFrameDropToast = false

    init {
        seedStarterPackIfEmpty()
        viewModelScope.launch {
            val saved = repository.getMostRecentProjectState()
            if (saved != null && !hasModifiedInSession) {
                applyPersistedState(saved, appContext = null)
            }
        }
    }

    fun seedStarterPackIfEmpty() {
        viewModelScope.launch {
            repository.seedStarterPackIfEmpty().onSuccess { added ->
                if (added > 0) _statusMessage.value = "Loaded $added LUNA studio presets."
            }
        }
    }

    fun clearStatusMessage() { _statusMessage.value = null }
    fun postStatusMessage(message: String) { _statusMessage.value = message }
    fun toggleBypass() { _bypassEffects.value = !_bypassEffects.value }
    fun setBypassEffects(bypass: Boolean) { _bypassEffects.value = bypass }

    fun toggleCcEnabled() {
        val next = !_snapshot.value.ccEnabled
        ProxyEffectPreviewCache.invalidateAll()
        mutate(pushHistory = false) { it.copy(ccEnabled = next) }
        _statusMessage.value = if (next) "CC ON" else "CC OFF"
    }

    fun setPreviewQuality(quality: PreviewQuality) {
        _previewQuality.value = quality
        _autoDroppedTo360p.value = false
        ProxyEffectPreviewCache.invalidateAll()
        scheduleAutosave()
        _statusMessage.value = "Preview Quality: ${quality.label} (${quality.targetHeight}p ${quality.targetFps}fps)"
    }

    fun cyclePreviewQuality() {
        val entries = PreviewQuality.entries
        val next = entries[(entries.indexOf(_previewQuality.value) + 1) % entries.size]
        setPreviewQuality(next)
    }

    fun reportPreviewFrameDrop() {
        if (_previewQuality.value == PreviewQuality.AUTO && !_autoDroppedTo360p.value) {
            _autoDroppedTo360p.value = true
            ProxyEffectPreviewCache.invalidateAll()
            if (!hasShownFrameDropToast) {
                hasShownFrameDropToast = true
                _statusMessage.value = "Preview adjusted to 360p for smooth playback"
            }
        }
    }

    fun recoverPreviewQuality() {
        if (_previewQuality.value == PreviewQuality.AUTO && _autoDroppedTo360p.value) {
            _autoDroppedTo360p.value = false
            ProxyEffectPreviewCache.invalidateAll()
        }
    }

    fun scheduleProxyCacheRefresh(
        context: Context,
        autoEnabled: Boolean = false,
        includeAllClips: Boolean = false,
    ) {
        val snap = _snapshot.value
        val eligible = snap.clips.count { !it.effectiveUriString().isNullOrBlank() || _selectedVideo.value != null }
        if (!autoEnabled) {
            ProxyEffectPreviewCache.refreshCacheStats(context, totalEligibleClips = eligible)
            return
        }
        val (h, fps) = _previewQuality.value.effectiveProxySpec(_autoDroppedTo360p.value)
        ProxyEffectPreviewCache.schedulePreRenderForTimeline(
            context = context,
            snapshot = snap,
            fallbackSourceUri = _selectedVideo.value?.uri,
            bypassEffects = _bypassEffects.value,
            proxyHeight = h,
            proxyFps = fps,
            includeUnmodifiedClips = includeAllClips,
        )
    }

    fun updateTimelineZoom(zoom: Float) {
        _timelineZoom.value = zoom.coerceIn(0.45f, 3.8f)
        scheduleAutosave()
    }
    fun setKeyframeMode(enabled: Boolean) { _keyframeModeEnabled.value = enabled }
    fun toggleKeyframeMode() { _keyframeModeEnabled.value = !_keyframeModeEnabled.value }

    fun clearAllTrackSelections() {
        _selectedClipId.value = null
        _selectedOverlayId.value = null
        _selectedEffectId.value = null
        _selectedTextId.value = null
        _selectedAudioId.value = null
        _selectedCcTrackId.value = null
        _selectedKeyframeId.value = null
        _selectedVolumeKeyframeId.value = null
    }

    fun selectClip(clipId: String?) {
        clearAllTrackSelections()
        _selectedClipId.value = clipId
    }

    fun selectOverlay(overlayId: String?) {
        clearAllTrackSelections()
        _selectedOverlayId.value = overlayId
    }

    fun selectEffectLayer(effectId: String?) {
        clearAllTrackSelections()
        _selectedEffectId.value = effectId
    }

    fun selectTextTrack(textId: String?) {
        clearAllTrackSelections()
        _selectedTextId.value = textId
    }

    fun selectAudioTrack(audioId: String?) {
        clearAllTrackSelections()
        _selectedAudioId.value = audioId
    }

    fun selectCcTrack(ccTrackId: String?) {
        clearAllTrackSelections()
        _selectedCcTrackId.value = ccTrackId
    }

    fun commitTimelineHistory() {
        undoStack.addLast(_snapshot.value)
        if (undoStack.size > 35) undoStack.removeFirst()
        redoStack.clear()
        syncUndoRedoFlags()
    }

    fun createNewProject(
        title: String,
        aspect: AspectPreset,
        resolutionLabel: String,
        fps: Int,
        preset: CcPreset = CcPreset(),
    ) {
        hasModifiedInSession = true
        val newId = UUID.randomUUID().toString()
        _activeProjectId.value = newId
        _activeProjectThumbnailPath.value = null
        _projectTitle.value = title.trim().ifBlank { "LUNA Project ${recentProjects.value.size + 1}" }
        _aspectPreset.value = aspect
        _projectResolution.value = resolutionLabel
        _projectFps.value = fps.coerceIn(1, 120)
        _customCanvasWidth.value = 1080
        _customCanvasHeight.value = 1920
        _canvasFitMode.value = CanvasFitMode.FIT
        _timelineZoom.value = 1.0f
        _bypassEffects.value = false
        _previewQuality.value = PreviewQuality.AUTO
        _autoDroppedTo360p.value = false
        ProxyEffectPreviewCache.invalidateAll()
        _selectedBoneId.value = null
        _isDrawingBoneMode.value = false
        _previewCatalogEffect.value = null
        clearAllTrackSelections()
        _selectedVideo.value = null
        _filmstripThumbnails.value = emptyList()
        _clipThumbnails.value = emptyMap()
        _exportState.value = ExportUiState.Idle
        undoStack.clear()
        redoStack.clear()
        syncUndoRedoFlags()

        _snapshot.value = TimelineSnapshot(
            clips = listOf(VideoClipSegment(id = UUID.randomUUID().toString(), displayName = "Import Video Clip")),
            activePreset = preset,
            ccEnabled = true,
        )
        _playheadMs.value = 0L
        saveProjectImmediately()
    }

    fun loadAiGeneratedSnapshot(
        context: Context,
        title: String,
        generatedSnapshot: TimelineSnapshot,
        aspectPreset: AspectPreset = AspectPreset.RATIO_9_16,
        resolutionLabel: String = "4K",
        fps: Int = 60,
    ) {
        hasModifiedInSession = true
        val newId = UUID.randomUUID().toString()
        val state = PersistedProjectState(
            projectId = newId,
            title = title.trim().ifBlank { "LUNA AI Edit" },
            aspectPreset = aspectPreset,
            resolutionLabel = resolutionLabel,
            fps = fps,
            canvasFitMode = CanvasFitMode.FILL,
            playheadMs = 0L,
            timelineZoom = 1.15f,
            customWidth = 1080,
            customHeight = 1920,
            thumbnailPath = null,
            previewQuality = PreviewQuality.AUTO,
            snapshot = generatedSnapshot,
        )
        applyPersistedState(state, context)
        generatedSnapshot.clips.firstOrNull()?.id?.let { _selectedClipId.value = it }
        saveProjectImmediately()
        viewModelScope.launch {
            val firstUriStr = generatedSnapshot.clips.firstOrNull { !it.effectiveUriString().isNullOrBlank() }?.effectiveUriString()
            val uri = firstUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (uri != null) {
                val thumbPath = repository.saveProjectThumbnail(context, newId, uri, 0L)
                if (thumbPath != null) {
                    _activeProjectThumbnailPath.value = thumbPath
                    saveProjectImmediately()
                }
            }
        }
        _statusMessage.value = "Opened \"${state.title}\" in Timeline"
    }

    fun openProjectSummary(project: LunaProjectSummary, presets: List<CcPreset>, context: Context? = null) {
        hasModifiedInSession = true
        viewModelScope.launch {
            val loaded = repository.loadProjectState(project.id).getOrNull()
            if (loaded != null) {
                applyPersistedState(loaded, context)
            } else {
                _activeProjectId.value = project.id
                _projectTitle.value = project.title
                _aspectPreset.value = project.aspectPreset
                _projectResolution.value = project.resolutionLabel
                _projectFps.value = project.fps
                val matched = presets.firstOrNull { it.name == project.activePresetName }
                if (matched != null) {
                    applyPreset(matched)
                }
            }
        }
    }

    fun restoreProjectThumbnailsIfNeeded(context: Context) {
        val clipsWithMedia = _snapshot.value.clips.filter { !it.effectiveUriString().isNullOrBlank() }
        if (clipsWithMedia.isEmpty()) return
        viewModelScope.launch {
            if (_selectedVideo.value == null) {
                val firstUri = clipsWithMedia.first().effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                if (firstUri != null) {
                    _selectedVideo.value = VideoExportManager.readVideoMetadata(context, firstUri)
                }
            }
            val currentMap = _clipThumbnails.value.toMutableMap()
            var changed = false
            for (clip in clipsWithMedia) {
                if (currentMap[clip.id].isNullOrEmpty()) {
                    val uri = clip.effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: continue
                    val thumbs = VideoExportManager.extractFilmstripThumbnails(
                        context = context,
                        uri = uri,
                        durationMs = clip.effectiveSourceDurationMs(),
                        trimStartMs = clip.effectiveTrimStartMs(),
                        trimEndMs = clip.effectiveTrimEndMs(),
                        isReversed = clip.isReversed && !clip.hasReversedMediaReady(),
                    )
                    if (thumbs.isNotEmpty()) {
                        currentMap[clip.id] = thumbs
                        changed = true
                    }
                }
            }
            if (changed) {
                _clipThumbnails.value = currentMap
                if (_filmstripThumbnails.value.isEmpty()) {
                    _filmstripThumbnails.value = clipsWithMedia.firstOrNull()?.id?.let { currentMap[it] }.orEmpty()
                }
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_activeProjectId.value == projectId) {
                val next = repository.getMostRecentProjectState()
                if (next != null) {
                    applyPersistedState(next, appContext = null)
                } else {
                    _activeProjectId.value = UUID.randomUUID().toString()
                    _activeProjectThumbnailPath.value = null
                    _selectedVideo.value = null
                    _filmstripThumbnails.value = emptyList()
                    _clipThumbnails.value = emptyMap()
                    _snapshot.value = TimelineSnapshot(
                        clips = listOf(VideoClipSegment(id = UUID.randomUUID().toString(), displayName = "Import Video Clip")),
                        activePreset = CcPreset(),
                        ccEnabled = true,
                    )
                    _playheadMs.value = 0L
                }
            }
            _statusMessage.value = "Project deleted"
        }
    }

    fun flushAutosave() {
        autosaveJob?.cancel()
        saveProjectImmediately()
    }

    private fun applyPersistedState(state: PersistedProjectState, appContext: Context?) {
        _activeProjectId.value = state.projectId
        _activeProjectThumbnailPath.value = state.thumbnailPath
        _projectTitle.value = state.title
        _aspectPreset.value = state.aspectPreset
        _projectResolution.value = state.resolutionLabel
        _projectFps.value = state.fps.coerceIn(1, 120)
        _customCanvasWidth.value = state.customWidth.coerceIn(240, 4320)
        _customCanvasHeight.value = state.customHeight.coerceIn(240, 4320)
        _canvasFitMode.value = state.canvasFitMode
        _timelineZoom.value = state.timelineZoom.coerceIn(0.45f, 3.8f)
        _previewQuality.value = state.previewQuality
        _autoDroppedTo360p.value = false
        ProxyEffectPreviewCache.invalidateAll()
        _selectedBoneId.value = state.snapshot.bones.firstOrNull()?.id
        _isDrawingBoneMode.value = false
        _previewCatalogEffect.value = null
        clearAllTrackSelections()
        undoStack.clear()
        redoStack.clear()
        syncUndoRedoFlags()
        _snapshot.value = state.snapshot.copy(
            videoTrackCount = state.snapshot.effectiveVideoTrackCount(),
            trackConfigs = state.snapshot.normalizedTrackConfigs(),
        )
        _playheadMs.value = state.playheadMs.coerceIn(0L, computeTotalVideoDurationMs(state.snapshot.clips))
        _filmstripThumbnails.value = emptyList()
        _clipThumbnails.value = emptyMap()

        val firstUriStr = state.snapshot.clips.firstOrNull { !it.effectiveUriString().isNullOrBlank() }?.effectiveUriString()
        val firstUri = firstUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (firstUri == null) {
            _selectedVideo.value = null
        } else if (appContext != null) {
            restoreProjectThumbnailsIfNeeded(appContext)
        } else {
            val firstClip = state.snapshot.clips.first { !it.effectiveUriString().isNullOrBlank() }
            _selectedVideo.value = VideoMetadata(
                uri = firstUri,
                displayName = firstClip.displayName,
                width = firstClip.width,
                height = firstClip.height,
                durationMs = firstClip.sourceDurationMs,
            )
        }
        _autosaveStatus.value = AutosaveStatus.SAVED
    }

    fun updateProjectSettings(title: String, aspect: AspectPreset, res: String, fps: Int) {
        hasModifiedInSession = true
        _projectTitle.value = title.trim().ifBlank { _projectTitle.value }
        _aspectPreset.value = aspect
        _projectResolution.value = res
        _projectFps.value = fps
        scheduleAutosave()
    }

    fun setAspectPreset(aspect: AspectPreset) {
        hasModifiedInSession = true
        _aspectPreset.value = aspect
        scheduleAutosave()
    }

    fun cycleCanvasFitMode() {
        hasModifiedInSession = true
        val entries = CanvasFitMode.entries
        _canvasFitMode.value = entries[(entries.indexOf(_canvasFitMode.value) + 1) % entries.size]
        scheduleAutosave()
    }

    fun selectVideo(
        context: Context,
        uri: Uri,
        replaceSelectedClip: Boolean = false,
        appendNew: Boolean = false,
        targetTrackIndex: Int = 0,
    ) {
        hasModifiedInSession = true
        viewModelScope.launch {
            val persistedUri = repository.persistMediaLocally(context, uri, "videos")
            val metadata = VideoExportManager.readVideoMetadata(context, persistedUri)
            val dur = metadata.durationMs.takeIf { it > 400L } ?: 8_000L
            val clipId = if (replaceSelectedClip && _selectedClipId.value != null) {
                _selectedClipId.value!!
            } else if (!appendNew && targetTrackIndex == 0 && _snapshot.value.clips.all { it.sourceUriString.isNullOrBlank() }) {
                _snapshot.value.clips.firstOrNull()?.id ?: UUID.randomUUID().toString()
            } else {
                UUID.randomUUID().toString()
            }
            val thumbs = VideoExportManager.extractFilmstripThumbnails(
                context = context,
                uri = persistedUri,
                durationMs = dur,
                trimStartMs = 0L,
                trimEndMs = dur,
            )
            if (thumbs.isNotEmpty()) {
                _clipThumbnails.value = _clipThumbnails.value + (clipId to thumbs)
                if (!appendNew || _filmstripThumbnails.value.isEmpty()) {
                    _filmstripThumbnails.value = thumbs
                }
            }
            if (_selectedVideo.value == null || (!appendNew && targetTrackIndex == 0)) {
                _selectedVideo.value = metadata
            }
            _exportState.value = ExportUiState.Idle
            val realClipsOnTarget = _snapshot.value.clips.filter {
                !it.sourceUriString.isNullOrBlank() && it.trackIndex == targetTrackIndex
            }
            val nextTimelineStart = if (targetTrackIndex == 0) {
                realClipsOnTarget.maxOfOrNull { it.timelineStartMs + it.timelineDurationMs() } ?: 0L
            } else {
                val playPos = _playheadMs.value
                val trackEnd = realClipsOnTarget.maxOfOrNull { it.timelineStartMs + it.timelineDurationMs() } ?: 0L
                if (realClipsOnTarget.any { playPos in it.timelineStartMs..(it.timelineStartMs + it.timelineDurationMs()) }) {
                    trackEnd
                } else {
                    playPos
                }
            }
            val safeTrack = targetTrackIndex.coerceIn(0, _snapshot.value.effectiveVideoTrackCount() - 1)
            val newSegment = VideoClipSegment(
                id = clipId,
                sourceUriString = persistedUri.toString(),
                displayName = metadata.displayName,
                trackIndex = safeTrack,
                width = metadata.width,
                height = metadata.height,
                timelineStartMs = if (appendNew && (_snapshot.value.clips.any { !it.sourceUriString.isNullOrBlank() } || safeTrack > 0)) nextTimelineStart else 0L,
                trimStartMs = 0L,
                trimEndMs = dur,
                sourceDurationMs = dur,
            )
            mutate { s ->
                val updatedClips = when {
                    appendNew && (s.clips.any { !it.sourceUriString.isNullOrBlank() } || safeTrack > 0) ->
                        s.clips + newSegment
                    replaceSelectedClip && _selectedClipId.value != null ->
                        s.clips.map {
                            if (it.id == _selectedClipId.value) {
                                newSegment.copy(id = it.id, trackIndex = it.trackIndex, timelineStartMs = it.timelineStartMs)
                            } else it
                        }
                    else -> listOf(newSegment.copy(timelineStartMs = 0L))
                }
                s.copy(clips = updatedClips)
            }
            if (safeTrack > 0) {
                selectClip(clipId)
            } else if (!appendNew) {
                _playheadMs.value = 0L
            }
            val thumbPath = repository.saveProjectThumbnail(context, _activeProjectId.value, persistedUri, 0L)
            if (thumbPath != null) _activeProjectThumbnailPath.value = thumbPath
            saveProjectImmediately()
        }
    }

    fun totalTimelineDurationMs(): Long = computeTotalVideoDurationMs(_snapshot.value.clips)

    fun clipSpans(): List<ClipTimelineSpan> = VideoEffectsEngine.computeClipSpans(_snapshot.value.clips)

    fun trackSpans(trackIndex: Int): List<ClipTimelineSpan> = computeTrackSpans(_snapshot.value.clips, trackIndex)

    fun activeClipAtPlayhead(): VideoClipSegment {
        val snap = _snapshot.value
        val t = _playheadMs.value
        val byId = _selectedClipId.value?.let { id -> snap.clips.firstOrNull { it.id == id } }
        if (byId != null) return byId

        val v1Spans = computeTrackSpans(snap.clips, 0)
        val v1Idx = com.example.data.model.findActiveSpanIndex(v1Spans, t)
        if (v1Idx >= 0 && !snap.isVideoTrackHidden(0)) return v1Spans[v1Idx].clip

        for (idx in (snap.effectiveVideoTrackCount() - 1) downTo 0) {
            if (!snap.isVideoTrackHidden(idx)) {
                val trackSp = computeTrackSpans(snap.clips, idx)
                val active = com.example.data.model.findActiveSpanIndex(trackSp, t)
                if (active >= 0) return trackSp[active].clip
            }
        }
        return v1Spans.firstOrNull()?.clip
            ?: snap.clips.firstOrNull()
            ?: VideoClipSegment(id = "clip_main_1", displayName = "Import Video Clip")
    }

    fun updatePlayhead(ms: Long) {
        _playheadMs.value = ms.coerceIn(0L, totalTimelineDurationMs())
    }

    // --- Multi-Track Layout Controls ---
    fun addVideoTrack() {
        val curCount = _snapshot.value.effectiveVideoTrackCount()
        if (curCount >= 8) {
            _statusMessage.value = "Maximum 8 video tracks supported."
            return
        }
        val nextIdx = curCount
        val nextTrack = TimelineTrackConfig(
            id = "track_video_$nextIdx",
            kind = TimelineTrackKind.VIDEO,
            trackIndex = nextIdx,
            label = "V${nextIdx + 1}",
            subtitle = "Video layer",
            heightDp = 50f,
        )
        mutate { s ->
            val baseConfigs = s.normalizedTrackConfigs()
            val insertAfterIdx = baseConfigs.indexOfLast { it.kind == TimelineTrackKind.VIDEO }
            val updated = if (insertAfterIdx >= 0) {
                baseConfigs.toMutableList().apply { add(insertAfterIdx + 1, nextTrack) }
            } else {
                baseConfigs + nextTrack
            }
            s.copy(videoTrackCount = curCount + 1, trackConfigs = updated)
        }
        _statusMessage.value = "Added track V${nextIdx + 1}"
    }

    fun toggleTrackHidden(trackId: String) {
        mutate { s ->
            val updated = s.normalizedTrackConfigs().map { cfg ->
                if (cfg.id == trackId) cfg.copy(isHidden = !cfg.isHidden) else cfg
            }
            s.copy(trackConfigs = updated)
        }
    }

    fun toggleTrackLocked(trackId: String) {
        mutate { s ->
            val updated = s.normalizedTrackConfigs().map { cfg ->
                if (cfg.id == trackId) cfg.copy(isLocked = !cfg.isLocked) else cfg
            }
            s.copy(trackConfigs = updated)
        }
    }

    fun toggleTrackMuted(trackId: String) {
        mutate { s ->
            val updated = s.normalizedTrackConfigs().map { cfg ->
                if (cfg.id == trackId) cfg.copy(isMuted = !cfg.isMuted) else cfg
            }
            s.copy(trackConfigs = updated)
        }
    }

    fun resizeTrackHeight(trackId: String, newHeightDp: Float) {
        val clamped = newHeightDp.coerceIn(30f, 120f)
        mutate(pushHistory = false) { s ->
            val updated = s.normalizedTrackConfigs().map { cfg ->
                if (cfg.id == trackId) cfg.copy(heightDp = clamped) else cfg
            }
            s.copy(trackConfigs = updated)
        }
    }

    fun moveVideoClipToTrack(clipId: String, targetTrackIndex: Int) {
        val snap = _snapshot.value
        val clip = snap.clips.firstOrNull { it.id == clipId } ?: return
        val maxIdx = snap.effectiveVideoTrackCount() - 1
        val safeTarget = targetTrackIndex.coerceIn(0, maxIdx)
        if (safeTarget == clip.trackIndex) return
        if (snap.isVideoTrackLocked(clip.trackIndex) || snap.isVideoTrackLocked(safeTarget)) {
            _statusMessage.value = "Unlock track before moving clips."
            return
        }
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { c ->
                    if (c.id == clipId) c.copy(trackIndex = safeTarget) else c
                }
            )
        }
    }

    fun moveAudioToSlot(audioId: String, targetTrackIndex: Int) {
        val snap = _snapshot.value
        val au = snap.audioTracks.firstOrNull { it.id == audioId } ?: return
        val safeTarget = targetTrackIndex.coerceIn(0, 1)
        if (safeTarget == au.trackIndex) return
        if (snap.isAudioTrackLocked(au.trackIndex) || snap.isAudioTrackLocked(safeTarget)) {
            _statusMessage.value = "Unlock audio track before moving."
            return
        }
        mutate(pushHistory = false) { s ->
            s.copy(
                audioTracks = s.audioTracks.map { item ->
                    if (item.id == audioId) item.copy(trackIndex = safeTarget) else item
                }
            )
        }
    }

    // --- Clip Editing Operations ---
    fun splitSelectedOrActiveClip() {
        val snap = _snapshot.value
        val t = _playheadMs.value
        val targetClip = _selectedClipId.value?.let { id -> snap.clips.firstOrNull { it.id == id } }
            ?: activeClipAtPlayhead()
        val trackSpans = computeTrackSpans(snap.clips, targetClip.trackIndex)
        val targetSpan = trackSpans.firstOrNull { it.clip.id == targetClip.id } ?: return
        val clip = targetSpan.clip
        if (snap.isVideoTrackLocked(clip.trackIndex)) {
            _statusMessage.value = "V${clip.trackIndex + 1} is locked."
            return
        }
        val localMs = t - targetSpan.startMs
        val clipLen = targetSpan.endMs - targetSpan.startMs
        if (!isPlayheadInsideRange(t, targetSpan.startMs, targetSpan.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        if (localMs < 200L || clipLen - localMs < 200L) {
            _statusMessage.value = "Move playhead further inside clip to split."
            return
        }
        val spd = clip.speed.effectiveSpeedMultiplier().coerceAtLeast(0.1f)
        val splitSourceDelta = (localMs * spd).toLong()
        val splitSourceMs = (clip.trimStartMs + splitSourceDelta)
            .coerceIn(clip.trimStartMs + 100L, (clip.trimEndMs - 100L).coerceAtLeast(clip.trimStartMs + 100L))

        val hasBeforeKf = clip.keyframes.any { it.timeMs < localMs - 80L }
        val hasAfterKf = clip.keyframes.any { it.timeMs > localMs + 80L }
        val hasAtSplitKf = clip.keyframes.any { abs(it.timeMs - localMs) <= 80L }
        val cutBoundaryKf = if (hasBeforeKf && hasAfterKf && !hasAtSplitKf) {
            val evalAtCut = KeyframeEvaluator.evaluate(
                keyframes = clip.keyframes,
                localTimeMs = localMs,
                baseTransform = clip.transform,
                baseOpacity = clip.opacity,
                baseAdjust = clip.adjust,
                baseFilterIntensity = snap.filterIntensity,
            )
            KeyframeNode(
                id = UUID.randomUUID().toString(),
                timeMs = localMs,
                easingToNext = EasingGraph.LINEAR,
                posX = evalAtCut.posX,
                posY = evalAtCut.posY,
                zoomPercent = evalAtCut.zoomPercent,
                rotateDeg = evalAtCut.rotateDeg,
                opacity = evalAtCut.opacity,
            )
        } else null

        val firstKfs = (clip.keyframes.filter { it.timeMs <= localMs } + listOfNotNull(cutBoundaryKf))
            .sortedBy { it.timeMs }
        val first = clip.copy(
            timelineStartMs = targetSpan.startMs,
            trimEndMs = splitSourceMs,
            keyframes = firstKfs,
            volumeKeyframes = clip.volumeKeyframes.filter { it.timeMs <= localMs },
        )
        val firstDur = first.timelineDurationMs()
        val secondId = UUID.randomUUID().toString()
        val secondStartKf = cutBoundaryKf?.copy(id = UUID.randomUUID().toString(), timeMs = 0L)
        val secondKfs = (listOfNotNull(secondStartKf) +
            clip.keyframes.filter { it.timeMs >= localMs }.map { it.copy(timeMs = it.timeMs - localMs) })
            .sortedBy { it.timeMs }
        val second = clip.copy(
            id = secondId,
            timelineStartMs = targetSpan.startMs + firstDur,
            trimStartMs = splitSourceMs,
            keyframes = secondKfs,
            volumeKeyframes = clip.volumeKeyframes.filter { it.timeMs >= localMs }.map { it.copy(timeMs = it.timeMs - localMs) },
        )
        mutate { s ->
            val newClips = s.clips.flatMap { if (it.id == clip.id) listOf(first, second) else listOf(it) }
            val defaultTr = TransitionSpec(afterClipId = first.id, type = TransitionType.NONE, durationSec = 0.4f)
            s.copy(clips = newClips, transitions = s.transitions + defaultTr)
        }
        val curThumbs = _clipThumbnails.value[clip.id]
        if (!curThumbs.isNullOrEmpty() && curThumbs.size >= 2) {
            val midIdx = (curThumbs.size * localMs / clipLen.coerceAtLeast(1L)).toInt().coerceIn(1, curThumbs.lastIndex)
            _clipThumbnails.value = _clipThumbnails.value +
                (clip.id to curThumbs.subList(0, midIdx)) +
                (secondId to curThumbs.subList(midIdx, curThumbs.size))
        }
        _selectedClipId.value = secondId
        _statusMessage.value = "Split at ${formatSplitTimeMs(t)}"
        saveProjectImmediately()
    }

    private fun snapTimelineMsIfEnabled(candidateMs: Long, ignoreId: String?, durationMs: Long = 0L): Long {
        val snap = _snapshot.value
        if (!snap.magneticSnapping) return candidateMs.coerceAtLeast(0L)
        val targets = buildList {
            add(0L)
            add(_playheadMs.value)
            snap.clips.filter { it.id != ignoreId }.forEach { c ->
                add(c.timelineStartMs)
                add(c.timelineStartMs + c.timelineDurationMs())
            }
            snap.textTracks.filter { it.id != ignoreId }.forEach { t -> add(t.startMs); add(t.endMs) }
            snap.overlays.filter { it.id != ignoreId }.forEach { o -> add(o.startMs); add(o.endMs) }
            snap.audioTracks.filter { it.id != ignoreId }.forEach { a -> add(a.startMs); add(a.endMs) }
        }
        val thresh = 140L
        var best = candidateMs.coerceAtLeast(0L)
        var bestDist = Long.MAX_VALUE
        targets.forEach { target ->
            val dStart = abs(candidateMs - target)
            if (dStart < thresh && dStart < bestDist) {
                bestDist = dStart
                best = target
            }
            if (durationMs > 0L) {
                val dEnd = abs((candidateMs + durationMs) - target)
                if (dEnd < thresh && dEnd < bestDist) {
                    bestDist = dEnd
                    best = (target - durationMs).coerceAtLeast(0L)
                }
            }
        }
        return best.coerceAtLeast(0L)
    }

    fun moveVideoClip(clipId: String, deltaMs: Long) {
        if (deltaMs == 0L) return
        val snap = _snapshot.value
        val clipTarget = snap.clips.firstOrNull { it.id == clipId } ?: return
        if (snap.isVideoTrackLocked(clipTarget.trackIndex)) return
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    if (clip.id != clipId) clip
                    else {
                        val raw = (clip.timelineStartMs + deltaMs).coerceAtLeast(0L)
                        val snapped = snapTimelineMsIfEnabled(raw, clipId, clip.timelineDurationMs())
                        clip.copy(timelineStartMs = snapped)
                    }
                }
            )
        }
    }

    fun moveOverlay(overlayId: String, deltaMs: Long) {
        if (deltaMs == 0L) return
        mutate(pushHistory = false) { s ->
            s.copy(
                overlays = s.overlays.map { ov ->
                    if (ov.id != overlayId) ov
                    else {
                        val dur = (ov.endMs - ov.startMs).coerceAtLeast(300L)
                        val rawStart = (ov.startMs + deltaMs).coerceAtLeast(0L)
                        val newStart = snapTimelineMsIfEnabled(rawStart, overlayId, dur)
                        ov.copy(startMs = newStart, endMs = newStart + dur)
                    }
                }
            )
        }
    }

    fun moveEffectLayer(effectId: String, deltaMs: Long) {
        if (deltaMs == 0L) return
        mutate(pushHistory = false) { s ->
            s.copy(
                effectLayers = s.effectLayers.map { fx ->
                    if (fx.id != effectId) fx
                    else {
                        val dur = (fx.endMs - fx.startMs).coerceAtLeast(300L)
                        val rawStart = (fx.startMs + deltaMs).coerceAtLeast(0L)
                        val newStart = snapTimelineMsIfEnabled(rawStart, effectId, dur)
                        fx.copy(startMs = newStart, endMs = newStart + dur)
                    }
                }
            )
        }
    }

    fun moveTextTrack(textId: String, deltaMs: Long) {
        if (deltaMs == 0L || _snapshot.value.isTextTrackLocked()) return
        mutate(pushHistory = false) { s ->
            s.copy(
                textTracks = s.textTracks.map { tx ->
                    if (tx.id != textId) tx
                    else {
                        val dur = (tx.endMs - tx.startMs).coerceAtLeast(300L)
                        val rawStart = (tx.startMs + deltaMs).coerceAtLeast(0L)
                        val newStart = snapTimelineMsIfEnabled(rawStart, textId, dur)
                        tx.copy(startMs = newStart, endMs = newStart + dur)
                    }
                }
            )
        }
    }

    fun moveAudioTrack(audioId: String, deltaMs: Long) {
        if (deltaMs == 0L) return
        val auTarget = _snapshot.value.audioTracks.firstOrNull { it.id == audioId } ?: return
        if (_snapshot.value.isAudioTrackLocked(auTarget.trackIndex)) return
        mutate(pushHistory = false) { s ->
            s.copy(
                audioTracks = s.audioTracks.map { au ->
                    if (au.id != audioId) au
                    else {
                        val dur = (au.endMs - au.startMs).coerceAtLeast(300L)
                        val rawStart = (au.startMs + deltaMs).coerceAtLeast(0L)
                        val newStart = snapTimelineMsIfEnabled(rawStart, audioId, dur)
                        au.copy(startMs = newStart, endMs = newStart + dur)
                    }
                }
            )
        }
    }

    fun trimClipEdge(clipId: String, isStart: Boolean, deltaTimelineMs: Long) {
        val snap = _snapshot.value
        val targetClip = snap.clips.firstOrNull { it.id == clipId } ?: return
        if (snap.isVideoTrackLocked(targetClip.trackIndex)) return
        mutate(pushHistory = false) { s ->
            val next = s.clips.map { clip ->
                if (clip.id != clipId) clip
                else {
                    val spd = clip.speed.effectiveSpeedMultiplier().coerceAtLeast(0.1f)
                    val deltaSourceMs = (deltaTimelineMs * spd).toLong()
                    if (isStart) {
                        val newSourceStart = (clip.trimStartMs + deltaSourceMs).coerceIn(0L, clip.trimEndMs - 300L)
                        val actualSourceDelta = newSourceStart - clip.trimStartMs
                        val actualTimelineDelta = (actualSourceDelta / spd).toLong()
                        val newTimelineStart = (clip.timelineStartMs + actualTimelineDelta).coerceAtLeast(0L)
                        clip.copy(trimStartMs = newSourceStart, timelineStartMs = newTimelineStart)
                    } else {
                        val newEnd = (clip.trimEndMs + deltaSourceMs).coerceIn(clip.trimStartMs + 300L, clip.sourceDurationMs)
                        clip.copy(trimEndMs = newEnd)
                    }
                }
            }
            s.copy(clips = next)
        }
    }

    fun trimEffectEdge(effectId: String, isStart: Boolean, deltaMs: Long) {
        val baseMax = totalTimelineDurationMs().coerceAtLeast(1_000L)
        mutate(pushHistory = false) { s ->
            s.copy(
                effectLayers = s.effectLayers.map { fx ->
                    if (fx.id != effectId) fx
                    else if (isStart) {
                        fx.copy(startMs = (fx.startMs + deltaMs).coerceIn(0L, fx.endMs - 300L))
                    } else {
                        val maxEnd = maxOf(baseMax + 4_000L, fx.endMs)
                        fx.copy(endMs = (fx.endMs + deltaMs).coerceIn(fx.startMs + 300L, maxEnd))
                    }
                }
            )
        }
    }

    fun trimOverlayEdge(overlayId: String, isStart: Boolean, deltaMs: Long) {
        val baseMax = totalTimelineDurationMs().coerceAtLeast(1_000L)
        mutate(pushHistory = false) { s ->
            s.copy(
                overlays = s.overlays.map { ov ->
                    if (ov.id != overlayId) ov
                    else if (isStart) {
                        ov.copy(startMs = (ov.startMs + deltaMs).coerceIn(0L, ov.endMs - 300L))
                    } else {
                        val maxEnd = maxOf(baseMax + 4_000L, ov.endMs)
                        ov.copy(endMs = (ov.endMs + deltaMs).coerceIn(ov.startMs + 300L, maxEnd))
                    }
                }
            )
        }
    }

    fun trimTextEdge(textId: String, isStart: Boolean, deltaMs: Long) {
        if (_snapshot.value.isTextTrackLocked()) return
        val baseMax = totalTimelineDurationMs().coerceAtLeast(1_000L)
        mutate(pushHistory = false) { s ->
            s.copy(
                textTracks = s.textTracks.map { tx ->
                    if (tx.id != textId) tx
                    else if (isStart) {
                        tx.copy(startMs = (tx.startMs + deltaMs).coerceIn(0L, tx.endMs - 300L))
                    } else {
                        val maxEnd = maxOf(baseMax + 4_000L, tx.endMs)
                        tx.copy(endMs = (tx.endMs + deltaMs).coerceIn(tx.startMs + 300L, maxEnd))
                    }
                }
            )
        }
    }

    fun trimAudioEdge(audioId: String, isStart: Boolean, deltaMs: Long) {
        val auTarget = _snapshot.value.audioTracks.firstOrNull { it.id == audioId } ?: return
        if (_snapshot.value.isAudioTrackLocked(auTarget.trackIndex)) return
        val baseMax = totalTimelineDurationMs().coerceAtLeast(1_000L)
        mutate(pushHistory = false) { s ->
            s.copy(
                audioTracks = s.audioTracks.map { au ->
                    if (au.id != audioId) au
                    else if (isStart) {
                        val newStart = (au.startMs + deltaMs).coerceIn(0L, au.endMs - 300L)
                        val actualDelta = newStart - au.startMs
                        au.copy(
                            startMs = newStart,
                            sourceStartMs = (au.sourceStartMs + actualDelta).coerceAtLeast(0L),
                        )
                    } else {
                        val maxEnd = maxOf(baseMax + 4_000L, au.endMs)
                        au.copy(endMs = (au.endMs + deltaMs).coerceIn(au.startMs + 300L, maxEnd))
                    }
                }
            )
        }
    }

    fun duplicateSelectedClip() {
        val clip = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(clip.trackIndex)) {
            _statusMessage.value = "V${clip.trackIndex + 1} is locked."
            return
        }
        val copyId = UUID.randomUUID().toString()
        val insertAt = clip.timelineStartMs + clip.timelineDurationMs()
        val clone = clip.copy(id = copyId, timelineStartMs = insertAt)
        val shift = clone.timelineDurationMs()
        mutate { s ->
            val sorted = s.clips.sortedBy { it.timelineStartMs }
            val result = mutableListOf<VideoClipSegment>()
            sorted.forEach { c ->
                if (c.id == clip.id) {
                    result.add(c)
                    result.add(clone)
                } else if (c.trackIndex == clip.trackIndex && c.timelineStartMs >= insertAt - 20L) {
                    result.add(c.copy(timelineStartMs = c.timelineStartMs + shift))
                } else {
                    result.add(c)
                }
            }
            s.copy(clips = result)
        }
        _selectedClipId.value = copyId
    }

    fun deleteSelectedClip() {
        val snap = _snapshot.value
        val targetClip = _selectedClipId.value?.let { id -> snap.clips.firstOrNull { it.id == id } }
            ?: activeClipAtPlayhead()
        val id = targetClip.id
        if (snap.isVideoTrackLocked(targetClip.trackIndex)) {
            _statusMessage.value = "V${targetClip.trackIndex + 1} is locked."
            return
        }
        val currentClips = snap.clips
        val hasImportedClips = currentClips.any { !it.sourceUriString.isNullOrBlank() }
        if (currentClips.isEmpty() || !hasImportedClips) {
            _statusMessage.value = "No video clip to delete."
            return
        }
        if (currentClips.size <= 1) {
            mutate { s ->
                s.copy(
                    clips = listOf(VideoClipSegment(id = UUID.randomUUID().toString(), displayName = "Import Video Clip")),
                    transitions = emptyList(),
                )
            }
            _selectedVideo.value = null
            _filmstripThumbnails.value = emptyList()
            _clipThumbnails.value = emptyMap()
            _selectedClipId.value = null
            _playheadMs.value = 0L
            saveProjectImmediately()
            return
        }
        mutate { s ->
            val remaining = s.clips.filterNot { it.id == id }
            val updated = if (targetClip.trackIndex == 0) {
                var cursor = 0L
                val v1Compacted = remaining.filter { it.trackIndex == 0 }
                    .sortedBy { it.timelineStartMs }
                    .map { c ->
                        val u = c.copy(timelineStartMs = cursor)
                        cursor += u.timelineDurationMs()
                        u
                    }
                val otherTracks = remaining.filter { it.trackIndex != 0 }
                (v1Compacted + otherTracks).sortedWith(compareBy({ it.trackIndex }, { it.timelineStartMs }))
            } else {
                remaining
            }
            s.copy(
                clips = updated,
                transitions = s.transitions.filterNot { it.afterClipId == id },
            )
        }
        _clipThumbnails.value = _clipThumbnails.value - id
        _selectedClipId.value = null
        _playheadMs.value = _playheadMs.value.coerceIn(0L, totalTimelineDurationMs())
        saveProjectImmediately()
    }

    fun freezeSelectedClipAtPlayhead() {
        val snap = _snapshot.value
        val t = _playheadMs.value
        val target = _selectedClipId.value?.let { id -> snap.clips.firstOrNull { it.id == id } }
            ?: activeClipAtPlayhead()
        val span = computeTrackSpans(snap.clips, target.trackIndex).firstOrNull { it.clip.id == target.id } ?: return
        val clip = span.clip
        if (snap.isVideoTrackLocked(clip.trackIndex)) {
            _statusMessage.value = "V${clip.trackIndex + 1} is locked."
            return
        }
        val localMs = (t - span.startMs).coerceIn(0L, clip.timelineDurationMs())
        val freezeSourceMs = clip.trimStartMs + (localMs * clip.speed.effectiveSpeedMultiplier()).toLong()
        val frozenId = UUID.randomUUID().toString()
        val insertAt = span.endMs
        val frozenClip = VideoClipSegment(
            id = frozenId,
            sourceUriString = clip.sourceUriString,
            displayName = "Freeze",
            trackIndex = clip.trackIndex,
            timelineStartMs = insertAt,
            trimStartMs = freezeSourceMs,
            trimEndMs = freezeSourceMs + 250L,
            sourceDurationMs = clip.sourceDurationMs,
            isFrozen = true,
            freezeAtMs = freezeSourceMs,
            freezeDurationMs = 3_000L,
        )
        mutate { s ->
            val sorted = s.clips.sortedBy { it.timelineStartMs }
            val result = mutableListOf<VideoClipSegment>()
            sorted.forEach { c ->
                if (c.id == clip.id) {
                    result.add(c)
                    result.add(frozenClip)
                } else if (c.trackIndex == clip.trackIndex && c.timelineStartMs >= insertAt - 20L) {
                    result.add(c.copy(timelineStartMs = c.timelineStartMs + 3_000L))
                } else {
                    result.add(c)
                }
            }
            s.copy(clips = result)
        }
        _selectedClipId.value = frozenId
        _statusMessage.value = "Inserted 3.0s Freeze Frame"
    }

    fun toggleReverseSelectedClip(
        context: Context,
        reverseAudio: Boolean = true,
    ) {
        val target = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(target.trackIndex)) {
            _statusMessage.value = "V${target.trackIndex + 1} is locked."
            return
        }
        if (target.isReversed) {
            mutateClip(target.id) {
                it.copy(
                    isReversed = false,
                    cutFlashPunchOnStart = false,
                )
            }
            _statusMessage.value = "Restored original forward playback"
            refreshClipThumbnailsAsync(context, target.copy(isReversed = false, cutFlashPunchOnStart = false))
            saveProjectImmediately()
            return
        }
        reverseMultipleClips(
            context = context,
            clipIds = listOf(target.id),
            isBatchReverseAll = false,
            reverseAudio = reverseAudio,
        )
    }

    fun reverseMultipleClips(
        context: Context,
        clipIds: List<String>,
        isBatchReverseAll: Boolean,
        reverseAudio: Boolean,
    ) {
        val snap = _snapshot.value
        val allClips = snap.clips.sortedBy { it.timelineStartMs }
        val targets = allClips.filter {
            it.id in clipIds &&
                (!it.sourceUriString.isNullOrBlank() || !it.reversedUriString.isNullOrBlank()) &&
                !snap.isVideoTrackLocked(it.trackIndex)
        }
        if (targets.isEmpty()) {
            _statusMessage.value = "Import a video clip before reversing."
            return
        }
        viewModelScope.launch {
            val total = targets.size
            val updatedClipsMap = mutableMapOf<String, VideoClipSegment>()
            targets.forEachIndexed { idx, clip ->
                val srcUri = clip.sourceUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
                if (srcUri != null) {
                    val expectedRangeTag = "rev_${clip.id.take(12)}_${clip.trimStartMs}_${clip.trimEndMs}_${if (reverseAudio) "ra" else "fa"}"
                    val reusableExisting = clip.reversedUriString?.takeIf { revStr ->
                        val revFile = java.io.File(Uri.parse(revStr).path ?: "")
                        clip.reverseAudio == reverseAudio &&
                            revFile.exists() &&
                            revFile.length() > 4096L &&
                            revFile.name.startsWith(expectedRangeTag)
                    }
                    if (reusableExisting != null) {
                        val updated = resetClipTransformAndKeyframes(clip).copy(
                            isReversed = true,
                            reverseAudio = reverseAudio,
                            isMuted = if (!reverseAudio) true else clip.isMuted,
                            cutFlashPunchOnStart = false,
                        )
                        updatedClipsMap[clip.id] = updated
                    } else {
                        _reverseProgress.value = ReverseProgressState(
                            currentClipIndex = idx + 1,
                            totalClips = total,
                            clipName = clip.displayName,
                            percent = 2,
                            statusLabel = "Reversing...",
                        )
                        val res = VideoReverseProcessor.generateReversedClipMp4(
                            context = context,
                            sourceUri = srcUri,
                            clipId = clip.id,
                            trimStartMs = clip.trimStartMs,
                            trimEndMs = clip.trimEndMs,
                            reverseAudio = reverseAudio,
                            targetWidth = clip.width,
                            targetHeight = clip.height,
                            minFrameGapUs = 16_667L,
                            onProgress = { pct, label ->
                                _reverseProgress.value = ReverseProgressState(
                                    currentClipIndex = idx + 1,
                                    totalClips = total,
                                    clipName = clip.displayName,
                                    percent = pct,
                                    statusLabel = label,
                                )
                            },
                        )
                        res.onSuccess { out ->
                            val updated = resetClipTransformAndKeyframes(clip).copy(
                                isReversed = true,
                                reversedUriString = out.reversedUri.toString(),
                                reverseAudio = reverseAudio,
                                isMuted = if (!reverseAudio) true else clip.isMuted,
                                cutFlashPunchOnStart = false,
                            )
                            updatedClipsMap[clip.id] = updated
                        }.onFailure { err ->
                            _statusMessage.value = "Reverse failed (${clip.displayName}): ${err.localizedMessage}"
                        }
                    }
                }
            }
            _reverseProgress.value = null
            if (updatedClipsMap.isNotEmpty()) {
                mutate { s ->
                    val mapped = s.clips.sortedBy { it.timelineStartMs }.map { c -> updatedClipsMap[c.id] ?: c }
                    s.copy(clips = mapped)
                }
                if (_selectedClipId.value in updatedClipsMap.keys) {
                    _selectedKeyframeId.value = null
                }
                updatedClipsMap.values.forEach { updated ->
                    ProxyEffectPreviewCache.invalidateClip(updated.id)
                    refreshClipThumbnailsAsync(context, updated)
                }
                saveProjectImmediately()
                _statusMessage.value = "Video reversed"
            }
        }
    }


    private fun refreshClipThumbnailsAsync(context: Context, clip: VideoClipSegment) {
        val uriStr = clip.effectiveUriString() ?: return
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return
        viewModelScope.launch {
            val thumbs = VideoExportManager.extractFilmstripThumbnails(
                context = context,
                uri = uri,
                durationMs = clip.effectiveSourceDurationMs(),
                trimStartMs = clip.effectiveTrimStartMs(),
                trimEndMs = clip.effectiveTrimEndMs(),
                isReversed = clip.isReversed && !clip.hasReversedMediaReady(),
            )
            if (thumbs.isNotEmpty()) {
                _clipThumbnails.value = _clipThumbnails.value + (clip.id to thumbs)
                if (_snapshot.value.clips.firstOrNull()?.id == clip.id) {
                    _filmstripThumbnails.value = thumbs
                }
            }
        }
    }

    fun demoteSelectedClipToOverlay() {
        val clip = activeClipAtPlayhead()
        val uri = clip.sourceUriString
        if (uri == null) {
            _statusMessage.value = "Import a video first."
            return
        }
        val span = clipSpans().firstOrNull { it.clip.id == clip.id }
        val newOv = OverlayTrackItem(
            uriString = uri,
            isVideo = true,
            displayName = clip.displayName,
            startMs = span?.startMs ?: 0L,
            endMs = span?.endMs ?: 4_000L,
            scale = 0.55f,
        )
        mutate { s ->
            val nextClips = if (s.clips.size > 1) s.clips.filterNot { it.id == clip.id } else s.clips
            s.copy(clips = nextClips, overlays = s.overlays + newOv)
        }
        _selectedClipId.value = null
        _selectedOverlayId.value = newOv.id
    }

    // --- Speed / Volume / Beats / Opacity / Transform / Crop / Mask / MotionBlur / Stabilize ---
    fun updateSelectedClipSpeed(speed: SpeedSettings) {
        val target = activeClipAtPlayhead()
        mutateClip(target.id) { it.copy(speed = speed) }
        ProxyEffectPreviewCache.invalidateClip(target.id)
        saveProjectImmediately()
    }

    fun updateSelectedClipVolume(volumePercent: Int, reduceNoise: Boolean, applyToAll: Boolean) {
        val target = activeClipAtPlayhead()
        val vol = volumePercent.coerceIn(0, 1000)
        val local = localPlayheadMs(target.id)
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    when {
                        applyToAll -> clip.copy(volumePercent = vol, reduceNoise = reduceNoise)
                        clip.id != target.id -> clip
                        clip.volumeKeyframes.isNotEmpty() -> {
                            val nearKf = clip.volumeKeyframes.firstOrNull {
                                it.id == _selectedVolumeKeyframeId.value && abs(it.timeMs - local) < 180L
                            } ?: clip.volumeKeyframes.firstOrNull { abs(it.timeMs - local) < 140L }
                            val updatedKfs = if (nearKf != null) {
                                clip.volumeKeyframes.map { kf ->
                                    if (kf.id == nearKf.id) kf.copy(volumePercent = vol) else kf
                                }
                            } else {
                                val created = VolumeKeyframeNode(timeMs = local, volumePercent = vol)
                                _selectedVolumeKeyframeId.value = created.id
                                (clip.volumeKeyframes + created).sortedBy { it.timeMs }
                            }
                            clip.copy(reduceNoise = reduceNoise, volumeKeyframes = updatedKfs)
                        }
                        else -> clip.copy(volumePercent = vol, reduceNoise = reduceNoise)
                    }
                }
            )
        }
    }

    fun addOrUpdateClipVolumeKeyframeAtPlayhead(volumePercentOverride: Int? = null) {
        val clip = activeClipAtPlayhead()
        val local = localPlayheadMs(clip.id)
        val evaluatedVol = volumePercentOverride ?: VolumeKeyframeEvaluator.evaluate(
            keyframes = clip.volumeKeyframes,
            localTimeMs = local,
            baseVolumePercent = clip.volumePercent,
        )
        mutateClip(clip.id) { c ->
            val existing = c.volumeKeyframes.firstOrNull { abs(it.timeMs - local) < 140L }
            val next = if (existing != null) {
                _selectedVolumeKeyframeId.value = existing.id
                c.volumeKeyframes.map { if (it.id == existing.id) it.copy(volumePercent = evaluatedVol) else it }
            } else {
                val created = VolumeKeyframeNode(timeMs = local, volumePercent = evaluatedVol)
                _selectedVolumeKeyframeId.value = created.id
                (c.volumeKeyframes + created).sortedBy { it.timeMs }
            }
            c.copy(volumeKeyframes = next)
        }
    }

    fun deleteClipVolumeKeyframeAtPlayhead() {
        val clip = activeClipAtPlayhead()
        val local = localPlayheadMs(clip.id)
        val targetKf = clip.volumeKeyframes.firstOrNull { it.id == _selectedVolumeKeyframeId.value }
            ?: clip.volumeKeyframes.firstOrNull { abs(it.timeMs - local) < 140L }
            ?: return
        mutateClip(clip.id) { c ->
            c.copy(volumeKeyframes = c.volumeKeyframes.filterNot { it.id == targetKf.id })
        }
        if (_selectedVolumeKeyframeId.value == targetKf.id) _selectedVolumeKeyframeId.value = null
    }

    fun deleteAllClipVolumeKeyframes() {
        val clip = activeClipAtPlayhead()
        mutateClip(clip.id) { it.copy(volumeKeyframes = emptyList()) }
        _selectedVolumeKeyframeId.value = null
    }

    fun selectClipVolumeKeyframe(clipId: String, keyframeId: String) {
        val span = clipSpans().firstOrNull { it.clip.id == clipId } ?: return
        val kf = span.clip.volumeKeyframes.firstOrNull { it.id == keyframeId } ?: return
        selectClip(clipId)
        _selectedVolumeKeyframeId.value = keyframeId
        _playheadMs.value = (span.startMs + kf.timeMs).coerceIn(0L, totalTimelineDurationMs())
    }

    fun toggleMuteClip(clipId: String) {
        mutateClip(clipId) { it.copy(isMuted = !it.isMuted) }
    }

    fun toggleBeatAtPlayhead() {
        val spans = clipSpans()
        val t = _playheadMs.value
        val span = spans.firstOrNull { t in it.startMs..it.endMs } ?: spans.first()
        val local = (t - span.startMs).coerceAtLeast(0L)
        mutateClip(span.clip.id) { clip ->
            val existing = clip.beatMarkersMs.firstOrNull { abs(it - local) < 180L }
            val next = if (existing != null) clip.beatMarkersMs - existing else (clip.beatMarkersMs + local).sorted()
            clip.copy(beatMarkersMs = next)
        }
    }

    fun updateSelectedClipOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        val target = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(target.trackIndex)) return
        val local = localPlayheadMs(target.id)
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    if (clip.id != target.id) clip
                    else if (_keyframeModeEnabled.value) {
                        val nearKf = clip.keyframes.firstOrNull { abs(it.timeMs - local) < 140L }
                        when {
                            nearKf != null -> clip.copy(
                                keyframes = clip.keyframes.map { if (it.id == nearKf.id) it.copy(opacity = clamped) else it }
                            )
                            clip.keyframes.isNotEmpty() -> {
                                val eval = evaluatedTransformNode(clip, local)
                                val created = eval.copy(id = UUID.randomUUID().toString(), timeMs = local, opacity = clamped)
                                _selectedKeyframeId.value = created.id
                                clip.copy(keyframes = (clip.keyframes + created).sortedBy { it.timeMs })
                            }
                            else -> clip.copy(opacity = clamped)
                        }
                    } else {
                        clip.copy(opacity = clamped)
                    }
                }
            )
        }
    }

    fun updateSelectedClipTransform(transform: TransformSettings, pushHistory: Boolean = false) {
        val target = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(target.trackIndex)) return
        val clampedTransform = transform.copy(
            posX = transform.posX.coerceIn(-1f, 1f),
            posY = transform.posY.coerceIn(-1f, 1f),
            zoomPercent = transform.zoomPercent.coerceIn(10f, 300f),
            scaleXPercent = transform.scaleXPercent.coerceIn(10f, 300f),
            scaleYPercent = transform.scaleYPercent.coerceIn(10f, 300f),
            pivotX = transform.pivotX.coerceIn(-0.5f, 0.5f),
            pivotY = transform.pivotY.coerceIn(-0.5f, 0.5f),
        )
        val local = localPlayheadMs(target.id)
        val snapMs = KeyframeEvaluator.snapThresholdMs(target.timelineDurationMs())
        mutate(pushHistory = pushHistory) { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    if (clip.id != target.id) clip
                    else if (_keyframeModeEnabled.value) {
                        val nearKf = clip.keyframes.firstOrNull {
                            it.id == _selectedKeyframeId.value && abs(it.timeMs - local) <= snapMs
                        } ?: clip.keyframes.firstOrNull { abs(it.timeMs - local) < snapMs }
                        when {
                            nearKf != null -> clip.copy(
                                transform = clip.transform.copy(
                                    mirrorHorizontal = clampedTransform.mirrorHorizontal,
                                    flipVertical = clampedTransform.flipVertical,
                                    pivotX = clampedTransform.pivotX,
                                    pivotY = clampedTransform.pivotY,
                                    scaleXLinked = clampedTransform.scaleXLinked,
                                    scaleXPercent = clampedTransform.scaleXPercent,
                                    scaleYPercent = clampedTransform.scaleYPercent,
                                ),
                                keyframes = clip.keyframes.map { kf ->
                                    if (kf.id == nearKf.id) kf.copy(
                                        posX = clampedTransform.posX,
                                        posY = clampedTransform.posY,
                                        zoomPercent = clampedTransform.zoomPercent,
                                        rotateDeg = clampedTransform.rotateDeg,
                                    ) else kf
                                },
                            )
                            clip.keyframes.isNotEmpty() -> {
                                val baseEval = evaluatedTransformNode(clip, local)
                                val created = baseEval.copy(
                                    id = UUID.randomUUID().toString(),
                                    timeMs = local,
                                    posX = clampedTransform.posX,
                                    posY = clampedTransform.posY,
                                    zoomPercent = clampedTransform.zoomPercent,
                                    rotateDeg = clampedTransform.rotateDeg,
                                )
                                _selectedKeyframeId.value = created.id
                                clip.copy(
                                    transform = clip.transform.copy(
                                        mirrorHorizontal = clampedTransform.mirrorHorizontal,
                                        flipVertical = clampedTransform.flipVertical,
                                        pivotX = clampedTransform.pivotX,
                                        pivotY = clampedTransform.pivotY,
                                        scaleXLinked = clampedTransform.scaleXLinked,
                                        scaleXPercent = clampedTransform.scaleXPercent,
                                        scaleYPercent = clampedTransform.scaleYPercent,
                                    ),
                                    keyframes = (clip.keyframes + created).sortedBy { it.timeMs },
                                )
                            }
                            else -> clip.copy(transform = clampedTransform)
                        }
                    } else {
                        // Keyframe OFF: Always edit BASE transform for whole clip, never create keyframes!
                        clip.copy(transform = clampedTransform)
                    }
                }
            )
        }
    }

    fun effectiveCanvasRatio(): Float =
        if (_aspectPreset.value == AspectPreset.CUSTOM) {
            (_customCanvasWidth.value.coerceAtLeast(240).toFloat() / _customCanvasHeight.value.coerceAtLeast(240).toFloat())
                .coerceIn(0.35f, 3.0f)
        } else {
            _aspectPreset.value.ratio
        }

    fun fillSelectedClipCanvas() {
        val selOverlay = _selectedOverlayId.value?.let { oid -> _snapshot.value.overlays.firstOrNull { it.id == oid } }
        if (selOverlay != null) {
            updateOverlay(selOverlay.copy(posX = 0f, posY = 0f, scale = 1.0f))
            return
        }
        val selText = _selectedTextId.value?.let { tid -> _snapshot.value.textTracks.firstOrNull { it.id == tid } }
        if (selText != null) {
            val eval = evaluatedTextTransform(selText)
            updateSelectedTextTransform(
                posX = 0f,
                posY = 0f,
                zoomPercent = (eval.scale * 100f),
                rotateDeg = eval.rotationDeg,
                opacity = eval.opacity,
                pushHistory = true,
            )
            return
        }
        val clip = activeClipAtPlayhead()
        val eval = evaluatedClipTransform(clip)
        val meta = _selectedVideo.value
        val fillZoom = fillCanvasZoomPercent(
            videoWidth = meta?.width ?: clip.width,
            videoHeight = meta?.height ?: clip.height,
            canvasRatio = effectiveCanvasRatio(),
            rotationDeg = eval.rotateDeg + clip.crop.rotateDeg,
        )
        updateSelectedClipTransform(
            transform = eval.copy(
                posX = 0f,
                posY = 0f,
                zoomPercent = fillZoom,
            ),
            pushHistory = true,
        )
    }

    fun resetSelectedClipTransform() {
        val clip = activeClipAtPlayhead()
        _selectedKeyframeId.value = null
        mutateClip(clip.id) { c ->
            resetClipTransformAndKeyframes(c)
        }
    }

    fun applyPreviewVideoGesture(zoomScaleFactor: Float, panDeltaX: Float, panDeltaY: Float, rotationDeltaDeg: Float) {
        val clip = activeClipAtPlayhead()
        val cur = evaluatedClipTransform(clip)
        val nextZoom = (cur.zoomPercent * zoomScaleFactor).coerceIn(10f, 300f)
        val nextPosX = (cur.posX + panDeltaX).coerceIn(-1f, 1f)
        val nextPosY = (cur.posY + panDeltaY).coerceIn(-1f, 1f)
        val nextRot = if (abs(rotationDeltaDeg) < 0.0001f) cur.rotateDeg else (cur.rotateDeg + rotationDeltaDeg)
        updateSelectedClipTransform(
            cur.copy(
                posX = nextPosX,
                posY = nextPosY,
                zoomPercent = nextZoom,
                rotateDeg = nextRot,
            ),
            pushHistory = false,
        )
    }

    fun evaluatedClipTransform(clip: VideoClipSegment): TransformSettings {
        val local = localPlayheadMs(clip.id)
        val eval = KeyframeEvaluator.evaluate(
            keyframes = clip.keyframes,
            localTimeMs = local,
            baseTransform = clip.transform,
            baseOpacity = clip.opacity,
            baseAdjust = clip.adjust,
            baseFilterIntensity = _snapshot.value.filterIntensity,
        )
        return clip.transform.copy(
            posX = eval.posX,
            posY = eval.posY,
            zoomPercent = eval.zoomPercent,
            rotateDeg = eval.rotateDeg,
        )
    }

    private fun evaluatedTransformNode(clip: VideoClipSegment, localMs: Long): KeyframeNode {
        val eval = KeyframeEvaluator.evaluate(
            keyframes = clip.keyframes,
            localTimeMs = localMs,
            baseTransform = clip.transform,
            baseOpacity = clip.opacity,
            baseAdjust = clip.adjust,
            baseFilterIntensity = _snapshot.value.filterIntensity,
        )
        val adj = clip.adjust
        return KeyframeNode(
            timeMs = localMs,
            easingToNext = EasingGraph.LINEAR,
            posX = eval.posX,
            posY = eval.posY,
            zoomPercent = eval.zoomPercent,
            rotateDeg = eval.rotateDeg,
            opacity = eval.opacity,
            brightness = adj.brightness,
            contrast = adj.contrast,
            saturation = adj.saturation,
            filterIntensity = _snapshot.value.filterIntensity,
        )
    }

    fun evaluatedTextTransform(tx: TextTrackItem): com.example.data.model.EvaluatedTextState {
        val local = (_playheadMs.value - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
        return TextKeyframeEvaluator.evaluate(tx.keyframes, local, tx)
    }

    fun updateSelectedTextTransform(
        posX: Float,
        posY: Float,
        zoomPercent: Float,
        rotateDeg: Float,
        opacity: Float,
        pushHistory: Boolean = false,
    ) {
        val textId = _selectedTextId.value ?: return
        if (_snapshot.value.isTextTrackLocked()) return
        val scale = (zoomPercent / 100f).coerceIn(0.35f, 3.5f)
        val clampedOp = opacity.coerceIn(0f, 1f)
        mutate(pushHistory = pushHistory) { s ->
            s.copy(
                textTracks = s.textTracks.map { tx ->
                    if (tx.id != textId) tx
                    else {
                        val local = (_playheadMs.value - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
                        if (_keyframeModeEnabled.value) {
                            val nearKf = tx.keyframes.firstOrNull {
                                it.id == _selectedKeyframeId.value && abs(it.timeMs - local) < 180L
                            } ?: tx.keyframes.firstOrNull { abs(it.timeMs - local) < 140L }
                            when {
                                nearKf != null -> tx.copy(
                                    keyframes = tx.keyframes.map { kf ->
                                        if (kf.id == nearKf.id) kf.copy(
                                            posX = posX,
                                            posY = posY,
                                            scale = scale,
                                            rotationDeg = rotateDeg,
                                            opacity = clampedOp,
                                        ) else kf
                                    }
                                )
                                tx.keyframes.isNotEmpty() -> {
                                    val created = TextKeyframeNode(
                                        timeMs = local,
                                        posX = posX,
                                        posY = posY,
                                        scale = scale,
                                        rotationDeg = rotateDeg,
                                        opacity = clampedOp,
                                    )
                                    _selectedKeyframeId.value = created.id
                                    tx.copy(keyframes = (tx.keyframes + created).sortedBy { it.timeMs })
                                }
                                else -> tx.copy(
                                    posX = posX,
                                    posY = posY,
                                    scale = scale,
                                    rotationDeg = rotateDeg,
                                    opacity = clampedOp,
                                )
                            }
                        } else {
                            // Keyframe OFF: edit base text transform for entire text clip, never create keyframes!
                            tx.copy(
                                posX = posX,
                                posY = posY,
                                scale = scale,
                                rotationDeg = rotateDeg,
                                opacity = clampedOp,
                            )
                        }
                    }
                }
            )
        }
    }

    fun updateSelectedClipCrop(crop: CropSettings) {
        mutateClip(activeClipAtPlayhead().id) { it.copy(crop = crop) }
    }

    fun updateSelectedClipMask(mask: MaskSettings) {
        mutateClip(activeClipAtPlayhead().id) { it.copy(mask = mask) }
    }

    fun updateSelectedClipMotionBlur(mb: MotionBlurSettings) {
        mutateClip(activeClipAtPlayhead().id) { it.copy(motionBlur = mb) }
    }

    fun updateSelectedClipStabilize(mode: StabilizeMode) {
        mutateClip(activeClipAtPlayhead().id) { it.copy(stabilize = mode) }
    }

    fun updateSelectedClipAnimation(anim: AnimationSettings) {
        mutateClip(activeClipAtPlayhead().id) { it.copy(animation = anim) }
    }

    // --- Keyframes & Easing Graphs (Transform + Text ONLY; NEVER alters Audio Volume) ---
    fun addTransformKeyframeAtPlayhead() {
        val t = _playheadMs.value
        val textId = _selectedTextId.value
        if (textId != null) {
            val tx = _snapshot.value.textTracks.firstOrNull { it.id == textId } ?: return
            if (!isPlayheadInsideRange(t, tx.startMs, tx.endMs)) {
                _statusMessage.value = "Move playhead onto clip first"
                return
            }
            val local = (t - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
            val eval = TextKeyframeEvaluator.evaluate(tx.keyframes, local, tx)
            mutate { s ->
                s.copy(
                    textTracks = s.textTracks.map { item ->
                        if (item.id != textId) item
                        else {
                            val existing = item.keyframes.firstOrNull { abs(it.timeMs - local) < 140L }
                            val nextKfs = if (existing != null) {
                                _selectedKeyframeId.value = existing.id
                                item.keyframes.map {
                                    if (it.id == existing.id) it.copy(
                                        posX = eval.posX, posY = eval.posY, scale = eval.scale, rotationDeg = eval.rotationDeg, opacity = eval.opacity
                                    ) else it
                                }
                            } else {
                                val created = TextKeyframeNode(
                                    timeMs = local,
                                    posX = eval.posX,
                                    posY = eval.posY,
                                    scale = eval.scale,
                                    rotationDeg = eval.rotationDeg,
                                    opacity = eval.opacity,
                                )
                                _selectedKeyframeId.value = created.id
                                (item.keyframes + created).sortedBy { it.timeMs }
                            }
                            item.copy(keyframes = nextKfs)
                        }
                    }
                )
            }
            return
        }

        val clip = activeClipAtPlayhead()
        val span = computeTrackSpans(_snapshot.value.clips, clip.trackIndex)
            .firstOrNull { it.clip.id == clip.id } ?: return
        if (!isPlayheadInsideRange(t, span.startMs, span.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        val localMs = (t - span.startMs).coerceIn(0L, span.endMs - span.startMs)
        val snapMs = KeyframeEvaluator.snapThresholdMs(span.endMs - span.startMs)
        mutateClip(clip.id) { c ->
            val node = evaluatedTransformNode(c, localMs)
            val existing = c.keyframes.firstOrNull { abs(it.timeMs - localMs) < snapMs }
            val next = if (existing != null) {
                _selectedKeyframeId.value = existing.id
                c.keyframes.map {
                    if (it.id == existing.id) node.copy(id = existing.id, easingToNext = existing.easingToNext) else it
                }
            } else {
                _selectedKeyframeId.value = node.id
                (c.keyframes + node).sortedBy { it.timeMs }
            }
            // Note: clip.volumePercent and clip.volumeKeyframes remain untouched!
            c.copy(keyframes = next)
        }
    }

    fun addTransformKeyframeAtEdge(atEnd: Boolean) {
        val textId = _selectedTextId.value
        if (textId != null) {
            val tx = _snapshot.value.textTracks.firstOrNull { it.id == textId } ?: return
            _playheadMs.value = if (atEnd) tx.endMs else tx.startMs
            _keyframeModeEnabled.value = true
            addTransformKeyframeAtPlayhead()
            return
        }
        val clip = activeClipAtPlayhead()
        val span = computeTrackSpans(_snapshot.value.clips, clip.trackIndex)
            .firstOrNull { it.clip.id == clip.id } ?: return
        _playheadMs.value = if (atEnd) span.endMs else span.startMs
        _keyframeModeEnabled.value = true
        addTransformKeyframeAtPlayhead()
    }

    fun deleteCurrentOrSelectedTransformKeyframe() {
        val textId = _selectedTextId.value
        if (textId != null) {
            val tx = _snapshot.value.textTracks.firstOrNull { it.id == textId } ?: return
            val local = (_playheadMs.value - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
            val snapMs = KeyframeEvaluator.snapThresholdMs(tx.endMs - tx.startMs)
            val targetKf = tx.keyframes.firstOrNull { it.id == _selectedKeyframeId.value }
                ?: tx.keyframes.firstOrNull { abs(it.timeMs - local) < snapMs }
                ?: return
            mutate { s ->
                s.copy(
                    textTracks = s.textTracks.map {
                        if (it.id == textId) it.copy(keyframes = it.keyframes.filterNot { k -> k.id == targetKf.id }) else it
                    }
                )
            }
            if (_selectedKeyframeId.value == targetKf.id) _selectedKeyframeId.value = null
            return
        }

        val clip = activeClipAtPlayhead()
        val local = localPlayheadMs(clip.id)
        val snapMs = KeyframeEvaluator.snapThresholdMs(clip.timelineDurationMs())
        val targetKf = clip.keyframes.firstOrNull { it.id == _selectedKeyframeId.value }
            ?: clip.keyframes.firstOrNull { abs(it.timeMs - local) < snapMs }
            ?: return
        mutateClip(clip.id) { c ->
            c.copy(keyframes = c.keyframes.filterNot { it.id == targetKf.id })
        }
        if (_selectedKeyframeId.value == targetKf.id) _selectedKeyframeId.value = null
    }

    fun deleteAllTransformKeyframes() {
        val textId = _selectedTextId.value
        if (textId != null) {
            mutate { s ->
                s.copy(textTracks = s.textTracks.map { if (it.id == textId) it.copy(keyframes = emptyList()) else it })
            }
            _selectedKeyframeId.value = null
            return
        }
        val clip = activeClipAtPlayhead()
        mutateClip(clip.id) { it.copy(keyframes = emptyList()) }
        _selectedKeyframeId.value = null
    }

    fun toggleKeyframeAtPlayhead() {
        val t = _playheadMs.value
        val textId = _selectedTextId.value
        if (textId != null) {
            val tx = _snapshot.value.textTracks.firstOrNull { it.id == textId } ?: return
            if (!isPlayheadInsideRange(t, tx.startMs, tx.endMs)) {
                _statusMessage.value = "Move playhead onto clip first"
                return
            }
            val local = (t - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
            val snapMs = KeyframeEvaluator.snapThresholdMs(tx.endMs - tx.startMs)
            val existing = tx.keyframes.firstOrNull { abs(it.timeMs - local) < snapMs }
            if (existing != null) {
                mutate { s ->
                    s.copy(textTracks = s.textTracks.map {
                        if (it.id == textId) it.copy(keyframes = it.keyframes.filterNot { k -> k.id == existing.id }) else it
                    })
                }
                if (_selectedKeyframeId.value == existing.id) _selectedKeyframeId.value = null
            } else {
                addTransformKeyframeAtPlayhead()
            }
            return
        }

        val clip = activeClipAtPlayhead()
        val span = computeTrackSpans(_snapshot.value.clips, clip.trackIndex)
            .firstOrNull { it.clip.id == clip.id } ?: return
        if (!isPlayheadInsideRange(t, span.startMs, span.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        val localMs = (t - span.startMs).coerceIn(0L, span.endMs - span.startMs)
        val snapMs = KeyframeEvaluator.snapThresholdMs(span.endMs - span.startMs)
        val existing = clip.keyframes.firstOrNull { abs(it.timeMs - localMs) < snapMs }
        if (existing != null) {
            mutateClip(clip.id) { c -> c.copy(keyframes = c.keyframes.filterNot { it.id == existing.id }) }
            if (_selectedKeyframeId.value == existing.id) _selectedKeyframeId.value = null
        } else {
            addTransformKeyframeAtPlayhead()
        }
    }

    fun selectClipKeyframe(clipId: String, keyframeId: String) {
        val span = clipSpans().firstOrNull { it.clip.id == clipId } ?: return
        val kf = span.clip.keyframes.firstOrNull { it.id == keyframeId } ?: return
        selectClip(clipId)
        _selectedKeyframeId.value = keyframeId
        _keyframeModeEnabled.value = true
        _playheadMs.value = (span.startMs + kf.timeMs).coerceIn(0L, totalTimelineDurationMs())
    }

    fun selectTextKeyframe(textId: String, keyframeId: String) {
        val tx = _snapshot.value.textTracks.firstOrNull { it.id == textId } ?: return
        val kf = tx.keyframes.firstOrNull { it.id == keyframeId } ?: return
        selectTextTrack(textId)
        _selectedKeyframeId.value = keyframeId
        _keyframeModeEnabled.value = true
        _playheadMs.value = (tx.startMs + kf.timeMs).coerceIn(0L, totalTimelineDurationMs())
    }

    fun setKeyframeSegmentGraph(prevKeyframeId: String, graph: EasingGraph) {
        val textId = _selectedTextId.value
        if (textId != null) {
            mutate { s ->
                s.copy(
                    textTracks = s.textTracks.map { tx ->
                        if (tx.id == textId) tx.copy(keyframes = tx.keyframes.map { kf ->
                            if (kf.id == prevKeyframeId) kf.copy(easingToNext = graph) else kf
                        }) else tx
                    }
                )
            }
            return
        }
        val clip = activeClipAtPlayhead()
        mutateClip(clip.id) { c ->
            c.copy(
                keyframes = c.keyframes.map { kf ->
                    if (kf.id == prevKeyframeId) kf.copy(easingToNext = graph) else kf
                }
            )
        }
    }

    fun localPlayheadMs(clipId: String): Long {
        val span = clipSpans().firstOrNull { it.clip.id == clipId } ?: return _playheadMs.value
        return (_playheadMs.value - span.startMs).coerceIn(0L, span.endMs - span.startMs)
    }

    // --- Effects / Transitions / Adjust / Filters / Overlays / Audio / Text ---
    fun applyOrAddEffect(type: CapCutEffectType, intensity: Float = 0.75f) {
        val t = _playheadMs.value
        val dur = totalTimelineDurationMs()
        if (type == CapCutEffectType.NONE) {
            val id = _selectedEffectId.value ?: _snapshot.value.effectLayers.lastOrNull()?.id
            if (id != null) removeEffectLayer(id)
            return
        }
        mutate { s ->
            val targetId = _selectedEffectId.value
            val existing = s.effectLayers.firstOrNull { it.id == targetId || t in it.startMs..it.endMs }
            if (existing != null) {
                s.copy(
                    effectLayers = s.effectLayers.map {
                        if (it.id == existing.id) it.copy(type = type, intensity = intensity.coerceIn(0f, 1f)) else it
                    }
                )
            } else {
                val created = VideoEffectLayer(
                    type = type,
                    intensity = intensity.coerceIn(0f, 1f),
                    startMs = t.coerceIn(0L, (dur - 500L).coerceAtLeast(0L)),
                    endMs = (t + 3_000L).coerceAtMost(dur).coerceAtLeast((t + 500L).coerceAtMost(dur)),
                )
                clearAllTrackSelections()
                _selectedEffectId.value = created.id
                s.copy(effectLayers = s.effectLayers + created)
            }
        }
    }

    fun duplicateEffectLayer(id: String) {
        val src = _snapshot.value.effectLayers.firstOrNull { it.id == id } ?: return
        val dur = (src.endMs - src.startMs).coerceAtLeast(400L)
        val newStart = src.endMs
        val newEnd = newStart + dur
        val copy = src.copy(id = UUID.randomUUID().toString(), startMs = newStart, endMs = newEnd)
        mutate { s -> s.copy(effectLayers = s.effectLayers + copy) }
        selectEffectLayer(copy.id)
    }

    fun splitEffectAtPlayhead(id: String) {
        val fx = _snapshot.value.effectLayers.firstOrNull { it.id == id } ?: return
        val t = _playheadMs.value
        if (!isPlayheadInsideRange(t, fx.startMs, fx.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        if (t < fx.startMs + 200L || t > fx.endMs - 200L) {
            _statusMessage.value = "Move playhead further inside effect to split."
            return
        }
        val first = fx.copy(endMs = t)
        val second = fx.copy(id = UUID.randomUUID().toString(), startMs = t)
        mutate { s ->
            s.copy(effectLayers = s.effectLayers.flatMap { if (it.id == id) listOf(first, second) else listOf(it) })
        }
        selectEffectLayer(second.id)
        _statusMessage.value = "Split at ${formatSplitTimeMs(t)}"
    }

    fun setEffectObjectTarget(id: String, applyToAllVideos: Boolean) {
        mutate { s ->
            s.copy(
                effectLayers = s.effectLayers.map {
                    if (it.id == id) it.copy(applyToAllVideos = applyToAllVideos) else it
                }
            )
        }
    }

    fun removeEffectLayer(id: String) {
        mutate { s -> s.copy(effectLayers = s.effectLayers.filterNot { it.id == id }) }
        if (_selectedEffectId.value == id) _selectedEffectId.value = null
    }

    fun applyCapCutTimeslice(
        amount: Float = 35f,
        speed: Float = 60f,
        rotateDeg: Float = 15f,
        stretchDurationSec: Float = 0.40f,
        previewEnabled: Boolean = true,
    ) {
        val snap = _snapshot.value
        val activeClip = activeClipAtPlayhead()
        val trackIdx = activeClip.trackIndex
        if (snap.isVideoTrackLocked(trackIdx)) {
            _statusMessage.value = "V${trackIdx + 1} is locked."
            return
        }
        val playhead = _playheadMs.value
        val safeAmount = amount.coerceIn(0f, 100f)
        val safeSpeed = speed.coerceIn(0f, 100f)
        val safeRotate = rotateDeg.coerceIn(-20f, 20f)
        val safeStretchDur = stretchDurationSec.coerceIn(0.3f, 0.5f)

        var selectedClip1Id = activeClip.id
        var splitThumbnailUpdate: Pair<String, List<ImageBitmap>>? = null
        var secondSplitThumbUpdate: Pair<String, List<ImageBitmap>>? = null
        var affectedPartnerId: String? = null

        mutate { s ->
            // Clean any legacy CapCut Timeslice effect/transition artifacts — zero FX1 track & zero duplicate clips!
            val oldCapCutLayerIds = s.clips.mapNotNull { it.timeslice.capcutEffectLayerId }.toSet()
            val oldCapCutTransClipIds = s.clips.mapNotNull { it.timeslice.capcutTransitionAfterClipId }.toSet()
            var workingClips = s.clips.map { c ->
                if (c.timeslice.isCapCutModeActive()) c.copy(timeslice = TimesliceSettings()) else c
            }
            val workingEffects = s.effectLayers.filterNot { it.id in oldCapCutLayerIds }
            var workingTransitions = s.transitions.filterNot { it.afterClipId in oldCapCutTransClipIds }

            var trackSpans = computeTrackSpans(workingClips, trackIdx)
            if (trackSpans.isEmpty()) {
                return@mutate s
            }

            // If only 1 clip on track, auto-split at playhead cleanly (or midpoint if at edges)
            var autoSplitPartnerId: String? = null
            if (trackSpans.size == 1) {
                val onlySpan = trackSpans.first()
                val onlyClip = onlySpan.clip
                val clipLen = (onlySpan.endMs - onlySpan.startMs).coerceAtLeast(1L)
                if (clipLen >= 450L) {
                    val minSplit = onlySpan.startMs + 200L
                    val maxSplit = onlySpan.endMs - 200L
                    val splitT = if (playhead in minSplit..maxSplit) {
                        playhead
                    } else {
                        (onlySpan.startMs + onlySpan.endMs) / 2L
                    }
                    val localMs = (splitT - onlySpan.startMs).coerceIn(200L, clipLen - 200L)
                    val spd = onlyClip.speed.effectiveSpeedMultiplier().coerceAtLeast(0.1f)
                    val splitSourceMs = (onlyClip.trimStartMs + (localMs * spd).toLong())
                        .coerceIn(onlyClip.trimStartMs + 100L, (onlyClip.trimEndMs - 100L).coerceAtLeast(onlyClip.trimStartMs + 100L))
                    val first = onlyClip.copy(
                        timelineStartMs = onlySpan.startMs,
                        trimEndMs = splitSourceMs,
                        keyframes = onlyClip.keyframes.filter { it.timeMs <= localMs },
                        volumeKeyframes = onlyClip.volumeKeyframes.filter { it.timeMs <= localMs },
                    )
                    val firstDur = first.timelineDurationMs()
                    val secondId = UUID.randomUUID().toString()
                    autoSplitPartnerId = secondId
                    val second = onlyClip.copy(
                        id = secondId,
                        timelineStartMs = onlySpan.startMs + firstDur,
                        trimStartMs = splitSourceMs,
                        keyframes = onlyClip.keyframes.filter { it.timeMs >= localMs }.map { it.copy(timeMs = it.timeMs - localMs) },
                        volumeKeyframes = onlyClip.volumeKeyframes.filter { it.timeMs >= localMs }.map { it.copy(timeMs = it.timeMs - localMs) },
                    )
                    workingClips = workingClips.flatMap { if (it.id == onlyClip.id) listOf(first, second) else listOf(it) }
                    val curThumbs = _clipThumbnails.value[onlyClip.id]
                    if (!curThumbs.isNullOrEmpty() && curThumbs.size >= 2) {
                        val midIdx = (curThumbs.size * localMs / clipLen.coerceAtLeast(1L)).toInt().coerceIn(1, curThumbs.lastIndex)
                        splitThumbnailUpdate = onlyClip.id to curThumbs.subList(0, midIdx)
                        secondSplitThumbUpdate = secondId to curThumbs.subList(midIdx, curThumbs.size)
                    }
                    trackSpans = computeTrackSpans(workingClips, trackIdx)
                }
            }

            // Pick Clip 1 + Clip 2 boundary nearest playhead (or first pair)
            val pairIdx = if (trackSpans.size >= 2) {
                var bestIdx = 0
                var bestDist = Long.MAX_VALUE
                for (idx in 0 until trackSpans.lastIndex) {
                    val d = kotlin.math.abs(trackSpans[idx].endMs - playhead)
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = idx
                    }
                }
                bestIdx
            } else 0

            val span1 = trackSpans[pairIdx]
            val span2 = trackSpans.getOrNull(pairIdx + 1)
            selectedClip1Id = span1.clip.id
            affectedPartnerId = span2?.clip?.id

            // Attach smooth Stretch Left transition cleanly at cut boundary
            if (span2 != null) {
                workingTransitions = workingTransitions.filterNot { it.afterClipId == span1.clip.id } +
                    TransitionSpec(
                        afterClipId = span1.clip.id,
                        type = TransitionType.STRETCH_LEFT,
                        durationSec = safeStretchDur,
                    )
            }

            val tsSettings = TimesliceSettings(
                enabled = true,
                mode = TimesliceMode.CAPCUT,
                previewEnabled = previewEnabled,
                capcutAmount = safeAmount,
                capcutSpeed = safeSpeed,
                capcutRotateDeg = safeRotate,
                capcutStretchDurationSec = safeStretchDur,
                capcutApplyToAllVideos = true,
                capcutEffectLayerId = null, // No FX1 track created
                capcutTransitionAfterClipId = if (span2 != null) span1.clip.id else null,
                capcutAutoSplitPartnerId = autoSplitPartnerId,
            )
            val finalClips = workingClips.map { c ->
                if (c.id == span1.clip.id) c.copy(timeslice = tsSettings) else c
            }

            s.copy(
                clips = finalClips,
                effectLayers = workingEffects,
                transitions = workingTransitions,
            )
        }

        splitThumbnailUpdate?.let { (id, thumbs) ->
            _clipThumbnails.value = _clipThumbnails.value + (id to thumbs)
        }
        secondSplitThumbUpdate?.let { (id, thumbs) ->
            _clipThumbnails.value = _clipThumbnails.value + (id to thumbs)
        }
        ProxyEffectPreviewCache.invalidateClip(selectedClip1Id)
        affectedPartnerId?.let { ProxyEffectPreviewCache.invalidateClip(it) }
        _selectedClipId.value = selectedClip1Id
        _statusMessage.value = "Applied Ghost Trail (3-frame + Stretch Left)"
        saveProjectImmediately()
    }

    fun applyNodeTimeslice(settings: TimesliceSettings? = null) {
        val target = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(target.trackIndex)) {
            _statusMessage.value = "V${target.trackIndex + 1} is locked."
            return
        }
        val span = computeTrackSpans(_snapshot.value.clips, target.trackIndex)
            .firstOrNull { it.clip.id == target.id }
        val playheadLocalMs = if (span != null && _playheadMs.value in span.startMs..span.endMs) {
            (_playheadMs.value - span.startMs).coerceIn(0L, (target.timelineDurationMs() - 120L).coerceAtLeast(0L))
        } else 0L

        val baseSettings = settings ?: TimesliceSettings.viralNodePreset(freezeAtLocalMs = playheadLocalMs)
        val oldFxId = target.timeslice.capcutEffectLayerId
        val oldTrClipId = target.timeslice.capcutTransitionAfterClipId
        val nodeCfg = baseSettings.copy(
            enabled = true,
            mode = TimesliceMode.NODE,
            previewEnabled = true,
            sliceFeather = 0f,
            capcutEffectLayerId = null,
            capcutTransitionAfterClipId = null,
            capcutAutoSplitPartnerId = null,
        )
        mutate { s ->
            s.copy(
                clips = s.clips.map { c ->
                    if (c.id == target.id) c.copy(timeslice = nodeCfg) else c
                },
                effectLayers = if (oldFxId != null) s.effectLayers.filterNot { it.id == oldFxId } else s.effectLayers,
                transitions = if (oldTrClipId != null) s.transitions.filterNot { it.afterClipId == oldTrClipId } else s.transitions,
            )
        }
        ProxyEffectPreviewCache.invalidateClip(target.id)
        _selectedClipId.value = target.id
        _statusMessage.value = "Applied Timeslice (${nodeCfg.clampedSliceCount()} vertical slices @ playhead)"
        saveProjectImmediately()
    }

    fun setTimesliceFreezeAtPlayhead() {
        val target = activeClipAtPlayhead()
        if (!target.timeslice.isNodeModeActive()) return
        val span = computeTrackSpans(_snapshot.value.clips, target.trackIndex)
            .firstOrNull { it.clip.id == target.id } ?: return
        val localMs = (_playheadMs.value - span.startMs)
            .coerceIn(0L, (target.timelineDurationMs() - 120L).coerceAtLeast(0L))
        updateTimesliceSettings(
            target.timeslice.copy(freezeAtLocalMs = localMs),
            commitHistory = true,
        )
        _statusMessage.value = "Updated Timeslice freeze frame to ${String.format(java.util.Locale.US, "%.2fs", localMs / 1000f)}"
    }

    fun updateTimesliceSettings(settings: TimesliceSettings, commitHistory: Boolean = false) {
        val snap = _snapshot.value
        val target = _selectedClipId.value?.let { id ->
            snap.clips.firstOrNull { it.id == id && it.timeslice.enabled }
                ?: snap.clips.firstOrNull { it.id == id }
        } ?: activeClipAtPlayhead()
        if (snap.isVideoTrackLocked(target.trackIndex)) return
        val clamped = if (settings.isCapCutModeActive()) {
            settings.copy(
                capcutAmount = settings.capcutAmount.coerceIn(0f, 100f),
                capcutSpeed = settings.capcutSpeed.coerceIn(0f, 100f),
                capcutRotateDeg = settings.capcutRotateDeg.coerceIn(-20f, 20f),
                capcutStretchDurationSec = settings.capcutStretchDurationSec.coerceIn(0.3f, 0.5f),
                capcutEffectLayerId = null,
            )
        } else {
            settings.copy(
                sliceCount = settings.clampedSliceCount(),
                sliceAngleDeg = settings.clampedAngleDeg(),
                freezeAtLocalMs = settings.freezeAtLocalMs.coerceIn(0L, (target.timelineDurationMs() - 100L).coerceAtLeast(0L)),
                sliceDurationSec = settings.clampedSliceDurationSec(),
                intervalMs = settings.clampedIntervalMs(),
                sliceOffset = settings.clampedSliceOffset(),
                sliceFeather = 0f,
            )
        }

        mutate(pushHistory = commitHistory) { s ->
            val updatedClips = s.clips.map { c ->
                if (c.id == target.id) c.copy(timeslice = clamped) else c
            }
            if (clamped.isCapCutModeActive()) {
                val trClipId = clamped.capcutTransitionAfterClipId
                val updatedTr = if (trClipId != null) {
                    s.transitions.map { tr ->
                        if (tr.afterClipId == trClipId) {
                            tr.copy(durationSec = clamped.clampedCapCutStretchSec())
                        } else tr
                    }
                } else s.transitions

                s.copy(
                    clips = updatedClips,
                    transitions = updatedTr,
                )
            } else {
                s.copy(clips = updatedClips)
            }
        }
        if (commitHistory) {
            ProxyEffectPreviewCache.invalidateClip(target.id)
            clamped.capcutAutoSplitPartnerId?.let { ProxyEffectPreviewCache.invalidateClip(it) }
        }
    }

    fun toggleTimeslicePreview() {
        val target = activeClipAtPlayhead()
        if (!target.timeslice.enabled) return
        val next = target.timeslice.copy(previewEnabled = !target.timeslice.previewEnabled)
        updateTimesliceSettings(next, commitHistory = true)
        _statusMessage.value = if (next.previewEnabled) "Timeslice preview ON" else "Timeslice preview OFF (kept for Export)"
    }

    fun removeTimeslice() {
        val snap = _snapshot.value
        val selected = _selectedClipId.value?.let { id -> snap.clips.firstOrNull { it.id == id && it.timeslice.enabled } }
        val active = activeClipAtPlayhead()
        val target = selected ?: if (active.timeslice.enabled) active else snap.clips.firstOrNull { it.timeslice.enabled } ?: active
        val fxId = target.timeslice.capcutEffectLayerId
        val trClipId = target.timeslice.capcutTransitionAfterClipId
        val partnerId = target.timeslice.capcutAutoSplitPartnerId
        var restoredThumbs: Pair<String, List<ImageBitmap>>? = null

        mutate { s ->
            val partner = partnerId?.let { pid -> s.clips.firstOrNull { it.id == pid } }
            val canMergePartner = partner != null &&
                partner.trackIndex == target.trackIndex &&
                partner.sourceUriString == target.sourceUriString &&
                partner.isReversed == target.isReversed &&
                kotlin.math.abs(partner.trimStartMs - target.trimEndMs) <= 40L

            val mergedClips = if (canMergePartner && partner != null) {
                val targetDur = target.timelineDurationMs()
                val mergedKeyframes = (target.keyframes + partner.keyframes.map { it.copy(timeMs = it.timeMs + targetDur) })
                    .distinctBy { it.timeMs }
                val mergedVolKfs = (target.volumeKeyframes + partner.volumeKeyframes.map { it.copy(timeMs = it.timeMs + targetDur) })
                    .distinctBy { it.timeMs }
                val t1 = _clipThumbnails.value[target.id].orEmpty()
                val t2 = _clipThumbnails.value[partner.id].orEmpty()
                if (t1.isNotEmpty() || t2.isNotEmpty()) {
                    restoredThumbs = target.id to (t1 + t2)
                }
                s.clips.mapNotNull { c ->
                    when (c.id) {
                        target.id -> c.copy(
                            trimEndMs = partner.trimEndMs,
                            keyframes = mergedKeyframes,
                            volumeKeyframes = mergedVolKfs,
                            timeslice = TimesliceSettings(),
                        )
                        partner.id -> null
                        else -> c
                    }
                }
            } else {
                s.clips.map { c ->
                    if (c.id == target.id) c.copy(timeslice = TimesliceSettings()) else c
                }
            }

            s.copy(
                clips = mergedClips,
                effectLayers = if (fxId != null) s.effectLayers.filterNot { it.id == fxId } else s.effectLayers,
                transitions = if (trClipId != null) s.transitions.filterNot { it.afterClipId == trClipId } else s.transitions,
            )
        }
        restoredThumbs?.let { (id, thumbs) ->
            _clipThumbnails.value = _clipThumbnails.value + (id to thumbs)
        }
        ProxyEffectPreviewCache.invalidateClip(target.id)
        partnerId?.let { ProxyEffectPreviewCache.invalidateClip(it) }
        _selectedClipId.value = target.id
        _statusMessage.value = "Removed Timeslice & restored clean clip"
        saveProjectImmediately()
    }

    fun saveTimesliceAsPreset() {
        val target = activeClipAtPlayhead()
        val ts = target.timeslice
        if (!ts.enabled) {
            _statusMessage.value = "Apply a Timeslice mode first"
            return
        }
        val preset = if (ts.isCapCutModeActive()) {
            val amt = ts.clampedCapCutAmount()
            val spd = ts.clampedCapCutSpeed()
            val rot = ts.clampedCapCutRotateDeg()
            val stretch = ts.clampedCapCutStretchSec()
            CcPreset(
                name = "Ghost Trail Preset",
                fileName = "luna_ghost_trail.xml",
                category = PresetCategory.MOTION_SHAKE.label,
                description = "Ghost Trail: 3-Frame Ghost Trail (Amount ${amt.toInt()}, Speed ${spd.toInt()}, Rotate ${rot.toInt()}°) + Stretch Left ${String.format(java.util.Locale.US, "%.2fs", stretch)}",
                sourceType = "user_cc",
                presetFormat = "XML_CC",
                ccVersion = "LUNA XML CC v1",
                folderName = "My CCs",
                effectModules = listOf("Ghost Trail", "Stretch Left", "All Videos V1+V2"),
                tags = listOf("LUNA", "Ghost Trail", "Stretch Left"),
                rotationDegrees = rot.toDouble().coerceIn(-20.0, 20.0),
                glowIntensity = 0.15,
                shakeIntensity = (amt / 100.0) * 0.15,
            )
        } else {
            CcPreset(
                name = "Timeslice ${ts.clampedSliceCount()} Slices",
                fileName = "luna_timeslice.xml",
                category = PresetCategory.MOTION_SHAKE.label,
                description = "Timeslice: ${ts.clampedSliceCount()} vertical slices, Duration=${String.format(java.util.Locale.US, "%.2fs", ts.clampedSliceDurationSec())}, Interval=${ts.clampedIntervalMs()}ms, Offset=${(ts.clampedSliceOffset() * 100).toInt()}%, ${ts.direction.label}",
                sourceType = "user_cc",
                presetFormat = "XML_CC",
                ccVersion = "LUNA XML CC v1",
                folderName = "My CCs",
                effectModules = listOf("Timeslice", ts.direction.label),
                tags = listOf("LUNA", "Timeslice", "Freeze Slices"),
            )
        }
        viewModelScope.launch {
            repository.createPreset(preset).onSuccess {
                _statusMessage.value = "Saved \"${preset.name}\" to My CCs"
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Could not save CC"
            }
        }
    }

    fun updateTransition(afterClipId: String, type: TransitionType, durationSec: Float, applyToAll: Boolean) {
        val safeDur = durationSec.coerceIn(0.1f, 0.8f)
        mutate { s ->
            val next = if (applyToAll) {
                s.clips.dropLast(1).map { TransitionSpec(afterClipId = it.id, type = type, durationSec = safeDur) }
            } else {
                val filtered = s.transitions.filterNot { it.afterClipId == afterClipId }
                filtered + TransitionSpec(afterClipId = afterClipId, type = type, durationSec = safeDur)
            }
            s.copy(transitions = next)
        }
    }

    fun updateAdjust(adjust: AdjustSettings) {
        val target = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(target.trackIndex)) return
        val targetId = target.id
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { if (it.id == targetId) it.copy(adjust = adjust) else it }
            )
        }
    }

    fun commitAdjustSnapshot() {
        undoStack.addLast(_snapshot.value)
        if (undoStack.size > 35) undoStack.removeFirst()
        redoStack.clear()
        syncUndoRedoFlags()
    }

    fun applySmartAutoAdjust() {
        val targetId = activeClipAtPlayhead().id
        mutate { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    if (clip.id != targetId) clip
                    else clip.copy(
                        adjust = clip.adjust.copy(
                            brightness = 4f,
                            contrast = 14f,
                            saturation = 12f,
                            brilliance = 16f,
                            clarity = 15f,
                            sharpen = 22f,
                            highlights = -12f,
                            shadows = 14f,
                            rgbCurves = RgbCurvesSpec(
                                white = listOf(
                                    CurvePoint(0f, 0.02f),
                                    CurvePoint(0.25f, 0.21f),
                                    CurvePoint(0.55f, 0.58f),
                                    CurvePoint(0.85f, 0.89f),
                                    CurvePoint(1f, 1f),
                                )
                            ),
                        )
                    )
                }
            )
        }
        _statusMessage.value = "Applied Smart Auto Adjust"
    }

    fun resetAdjust() {
        val targetId = activeClipAtPlayhead().id
        mutateClip(targetId) { it.copy(adjust = AdjustSettings()) }
    }

    fun resetSelectedClipAll() {
        val targetId = activeClipAtPlayhead().id
        mutateClip(targetId) {
            it.copy(
                transform = TransformSettings(),
                crop = CropSettings(),
                adjust = AdjustSettings(),
                opacity = 1.0f,
                motionBlur = MotionBlurSettings(),
                stabilize = StabilizeMode.OFF,
                speed = SpeedSettings(),
                volumePercent = 100,
                isMuted = false,
                animation = AnimationSettings(),
                mask = MaskSettings(),
                timeslice = TimesliceSettings(),
                ccPreset = null,
                ccIntensity = 1.0f,
                keyframes = emptyList(),
                volumeKeyframes = emptyList(),
            )
        }
        ProxyEffectPreviewCache.invalidateClip(targetId)
        _statusMessage.value = "Reset selected clip settings"
    }

    private fun buildCcTrackItem(preset: CcPreset, durMs: Long): CcTrackItem {
        val safeEnd = durMs.coerceAtLeast(1_000L)
        return CcTrackItem(
            id = UUID.randomUUID().toString(),
            presetId = preset.id,
            name = preset.name.ifBlank { "CC Grade" },
            startMs = 0L,
            endMs = safeEnd,
            isEnabled = true,
            intensity = 1.0f,
            syncedToTimelineEnd = true,
            layers = preset.resolvedLayers(),
            presetSnapshot = preset,
            unsupportedEffects = preset.unsupportedEffects,
        )
    }

    private fun upsertTimelineCcTrack(
        existing: List<CcTrackItem>,
        newTrack: CcTrackItem,
    ): List<CcTrackItem> {
        val idx = existing.indexOfFirst { it.syncedToTimelineEnd }
        return if (idx >= 0) {
            existing.mapIndexed { i, item -> if (i == idx) newTrack else item }
        } else {
            existing + newTrack
        }
    }

    fun applyPreset(preset: CcPreset) {
        val targetClip = activeClipAtPlayhead()
        val targetLocked = _snapshot.value.isVideoTrackLocked(targetClip.trackIndex)
        val totalDur = totalTimelineDurationMs().coerceAtLeast(1_000L)
        val newTrack = buildCcTrackItem(preset, totalDur)
        mutate { s ->
            val recents = if (preset.id.isNotBlank()) (listOf(preset.id) + s.presetRecentIds).distinct().take(16) else s.presetRecentIds
            val updatedClips = if (!targetLocked) {
                s.clips.map { c ->
                    if (c.id == targetClip.id) c.copy(ccPreset = preset, ccIntensity = 1.0f) else c
                }
            } else s.clips
            s.copy(
                clips = updatedClips,
                ccTracks = upsertTimelineCcTrack(s.ccTracks, newTrack),
                activePreset = preset,
                filterIntensity = 1.0f,
                ccEnabled = true,
                presetRecentIds = recents,
            )
        }
        _selectedCcTrackId.value = newTrack.id
        ProxyEffectPreviewCache.invalidateAll()
        if (preset.id.isNotBlank()) {
            viewModelScope.launch { repository.incrementUsage(preset.id) }
        }
        if (preset.unsupportedEffects.isNotEmpty()) {
            _statusMessage.value = "Applied ${preset.name} (${newTrack.layers.size} layers) • ${preset.unsupportedEffects.first()}"
        }
    }

    fun setFilterIntensity(intensity: Float) {
        val safe = intensity.coerceIn(0f, 1f)
        val targetClip = activeClipAtPlayhead()
        mutate(pushHistory = false) { s ->
            val updatedClips = s.clips.map { c ->
                if (c.id == targetClip.id) c.copy(ccIntensity = safe) else c
            }
            val updatedCcTracks = s.ccTracks.map { t ->
                if (t.id == _selectedCcTrackId.value || t.syncedToTimelineEnd) t.copy(intensity = safe) else t
            }
            s.copy(clips = updatedClips, ccTracks = updatedCcTracks, filterIntensity = safe)
        }
        ProxyEffectPreviewCache.invalidateAll()
    }

    fun updateSelectedClipCcLive(cc: CcPreset, intensity: Float, commitHistory: Boolean = false) {
        val targetClip = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(targetClip.trackIndex)) return
        val safe = intensity.coerceIn(0f, 1f)
        mutate(pushHistory = commitHistory) { s ->
            val updatedCcTracks = if (s.ccTracks.isEmpty()) {
                listOf(buildCcTrackItem(cc, totalTimelineDurationMs()).copy(intensity = safe))
            } else {
                s.ccTracks.map { t ->
                    if (t.id == _selectedCcTrackId.value || t.syncedToTimelineEnd) {
                        t.copy(
                            name = cc.name.ifBlank { t.name },
                            intensity = safe,
                            layers = cc.resolvedLayers(),
                            presetSnapshot = cc,
                        )
                    } else t
                }
            }
            s.copy(
                clips = s.clips.map { c ->
                    if (c.id == targetClip.id) c.copy(ccPreset = cc, ccIntensity = safe) else c
                },
                ccTracks = updatedCcTracks,
                activePreset = cc,
                filterIntensity = safe,
                ccEnabled = true,
            )
        }
        ProxyEffectPreviewCache.invalidateAll()
    }

    fun removeCcFromSelectedClip() {
        val targetClip = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(targetClip.trackIndex)) return
        mutate { s ->
            s.copy(
                clips = s.clips.map { c ->
                    if (c.id == targetClip.id) c.copy(ccPreset = null, ccIntensity = 1.0f) else c
                },
                ccTracks = emptyList(),
                activePreset = CcPreset(),
                filterIntensity = 1.0f,
            )
        }
        _selectedCcTrackId.value = null
        ProxyEffectPreviewCache.invalidateAll()
        _statusMessage.value = "Removed CC from timeline"
    }

    fun toggleCcTrackEnabled(trackId: String) {
        mutate { s ->
            s.copy(
                ccTracks = s.ccTracks.map { t ->
                    if (t.id == trackId) t.copy(isEnabled = !t.isEnabled) else t
                }
            )
        }
        ProxyEffectPreviewCache.invalidateAll()
    }

    fun toggleCcLayerEnabled(trackId: String, layerId: String) {
        mutate { s ->
            s.copy(
                ccTracks = s.ccTracks.map { t ->
                    if (t.id != trackId) t
                    else {
                        val updatedLayers = t.layers.map { l ->
                            if (l.id == layerId) l.copy(isEnabled = !l.isEnabled) else l
                        }
                        t.copy(layers = updatedLayers)
                    }
                }
            )
        }
        ProxyEffectPreviewCache.invalidateAll()
    }

    fun updateCcTrackIntensity(trackId: String, intensity: Float, commitHistory: Boolean = false) {
        val safe = intensity.coerceIn(0f, 1f)
        mutate(pushHistory = commitHistory) { s ->
            s.copy(
                ccTracks = s.ccTracks.map { t ->
                    if (t.id == trackId) t.copy(intensity = safe) else t
                },
                filterIntensity = safe,
            )
        }
        ProxyEffectPreviewCache.invalidateAll()
    }

    fun moveCcTrack(trackId: String, deltaMs: Long) {
        val maxDur = totalTimelineDurationMs().coerceAtLeast(1_000L)
        mutate(pushHistory = false) { s ->
            s.copy(
                ccTracks = s.ccTracks.map { t ->
                    if (t.id != trackId) t
                    else {
                        val len = (t.endMs - t.startMs).coerceAtLeast(300L)
                        val newStart = (t.startMs + deltaMs).coerceIn(0L, (maxDur - len).coerceAtLeast(0L))
                        t.copy(startMs = newStart, endMs = newStart + len, syncedToTimelineEnd = false)
                    }
                }
            )
        }
    }

    fun trimCcTrackEdge(trackId: String, isStart: Boolean, deltaMs: Long) {
        val maxDur = totalTimelineDurationMs().coerceAtLeast(1_000L)
        mutate(pushHistory = false) { s ->
            s.copy(
                ccTracks = s.ccTracks.map { t ->
                    if (t.id != trackId) t
                    else if (isStart) {
                        t.copy(
                            startMs = (t.startMs + deltaMs).coerceIn(0L, t.endMs - 300L),
                            syncedToTimelineEnd = false,
                        )
                    } else {
                        val maxEnd = maxOf(maxDur, t.endMs)
                        t.copy(
                            endMs = (t.endMs + deltaMs).coerceIn(t.startMs + 300L, maxEnd),
                            syncedToTimelineEnd = false,
                        )
                    }
                }
            )
        }
    }

    fun deleteCcTrack(trackId: String) {
        mutate { s ->
            val remaining = s.ccTracks.filterNot { it.id == trackId }
            s.copy(
                ccTracks = remaining,
                activePreset = if (remaining.isEmpty()) CcPreset() else s.activePreset,
                clips = if (remaining.isEmpty()) s.clips.map { it.copy(ccPreset = null) } else s.clips,
            )
        }
        if (_selectedCcTrackId.value == trackId) _selectedCcTrackId.value = null
        ProxyEffectPreviewCache.invalidateAll()
        _statusMessage.value = "Deleted CC track"
    }

    fun saveSelectedClipCc(
        name: String,
        folder: String,
        asNew: Boolean = true,
        overrideCc: CcPreset? = null,
        overrideIntensity: Float? = null,
    ) {
        val targetClip = activeClipAtPlayhead()
        val sourceCc = overrideCc ?: _snapshot.value.effectiveCcFor(targetClip) ?: _snapshot.value.activePreset
        if (!sourceCc.hasAnyVisualEffect() && sourceCc.name.isBlank()) {
            _statusMessage.value = "Apply a CC to this clip first"
            return
        }
        val cleanName = name.trim().take(80).ifBlank { "My Custom CC" }
        val cleanFolder = folder.trim().take(48).ifBlank { "My CCs" }
        val safeSlug = cleanName.lowercase(java.util.Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "custom_cc" }
        val ext = if (sourceCc.presetFormat == "CUBE_LUT" && sourceCc.lutData.isNotBlank()) "cube" else "xml"
        val now = System.currentTimeMillis()
        val toCreate = sourceCc.copy(
            id = if (asNew) "" else sourceCc.id,
            name = cleanName,
            fileName = "${safeSlug}.$ext",
            sourceType = "user_cc",
            presetFormat = if (ext == "cube") "CUBE_LUT" else "XML_CC",
            ccVersion = "LUNA XML CC v1",
            folderName = cleanFolder,
            isFavorite = cleanFolder.equals("Favourites", ignoreCase = true) || sourceCc.isFavorite,
            createdAtMillis = if (asNew || sourceCc.createdAtMillis <= 0L) now else sourceCc.createdAtMillis,
            updatedAtMillis = now,
        ).clamped()

        viewModelScope.launch {
            repository.createPreset(toCreate).onSuccess { newId ->
                val saved = toCreate.copy(id = newId)
                val keepIntensity = (overrideIntensity ?: targetClip.ccIntensity).coerceIn(0f, 1f)
                mutate(pushHistory = false) { s ->
                    s.copy(
                        clips = s.clips.map { c ->
                            if (c.id == targetClip.id) c.copy(ccPreset = saved, ccIntensity = keepIntensity) else c
                        },
                        activePreset = saved,
                        filterIntensity = keepIntensity,
                        ccEnabled = true,
                        presetRecentIds = (listOf(newId) + s.presetRecentIds).distinct().take(16),
                    )
                }
                _statusMessage.value = "Saved \"${saved.name}\" to $cleanFolder"
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to save CC"
            }
        }
    }

    fun addOverlayMedia(context: Context, uri: Uri, isVideo: Boolean) {
        viewModelScope.launch {
            val name = VideoExportManager.queryDisplayName(context, uri) ?: if (isVideo) "Overlay.mp4" else "Overlay.png"
            val dur = totalTimelineDurationMs()
            val item = OverlayTrackItem(
                uriString = uri.toString(),
                isVideo = isVideo,
                displayName = name,
                startMs = 0L,
                endMs = dur.coerceAtMost(8_000L),
            )
            mutate { s -> s.copy(overlays = s.overlays + item) }
            _selectedOverlayId.value = item.id
            _selectedClipId.value = null
        }
    }

    fun updateOverlay(item: OverlayTrackItem) {
        mutate(pushHistory = false) { s ->
            s.copy(overlays = s.overlays.map { if (it.id == item.id) item else it })
        }
    }

    fun deleteOverlay(id: String) {
        mutate { s -> s.copy(overlays = s.overlays.filterNot { it.id == id }) }
        if (_selectedOverlayId.value == id) _selectedOverlayId.value = null
    }

    fun duplicateOverlay(id: String) {
        val src = _snapshot.value.overlays.firstOrNull { it.id == id } ?: return
        val copy = src.copy(
            id = UUID.randomUUID().toString(),
            posX = (src.posX + 0.08f).coerceIn(-0.85f, 0.85f),
            posY = (src.posY - 0.08f).coerceIn(-0.85f, 0.85f),
        )
        mutate { s -> s.copy(overlays = s.overlays + copy) }
        selectOverlay(copy.id)
    }

    fun splitOverlayAtPlayhead(id: String) {
        val ov = _snapshot.value.overlays.firstOrNull { it.id == id } ?: return
        val t = _playheadMs.value
        if (!isPlayheadInsideRange(t, ov.startMs, ov.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        if (t < ov.startMs + 200L || t > ov.endMs - 200L) {
            _statusMessage.value = "Move playhead further inside overlay to split."
            return
        }
        val first = ov.copy(endMs = t)
        val second = ov.copy(id = UUID.randomUUID().toString(), startMs = t)
        mutate { s ->
            s.copy(overlays = s.overlays.flatMap { if (it.id == id) listOf(first, second) else listOf(it) })
        }
        selectOverlay(second.id)
        _statusMessage.value = "Split at ${formatSplitTimeMs(t)}"
    }

    fun addAudioTrack(context: Context, uri: Uri?, fallbackTitle: String = "Audio Track", targetTrackIndex: Int = 0) {
        viewModelScope.launch {
            val name = uri?.let { VideoExportManager.queryDisplayName(context, it) } ?: fallbackTitle
            val start = _playheadMs.value
            val end = totalTimelineDurationMs()
            val track = AudioTrackItem(
                uriString = uri?.toString(),
                title = name,
                trackIndex = targetTrackIndex.coerceIn(0, 1),
                startMs = start,
                endMs = end,
            )
            mutate { s -> s.copy(audioTracks = s.audioTracks + track) }
            selectAudioTrack(track.id)
        }
    }

    fun updateAudioVolume(id: String, volumePercent: Int, reduceNoise: Boolean) {
        val vol = volumePercent.coerceIn(0, 1000)
        mutate(pushHistory = false) { s ->
            s.copy(
                audioTracks = s.audioTracks.map { au ->
                    if (au.id != id) au
                    else if (au.volumeKeyframes.isNotEmpty()) {
                        val local = (_playheadMs.value - au.startMs).coerceIn(0L, (au.endMs - au.startMs).coerceAtLeast(1L))
                        val nearKf = au.volumeKeyframes.firstOrNull {
                            it.id == _selectedVolumeKeyframeId.value && abs(it.timeMs - local) < 180L
                        } ?: au.volumeKeyframes.firstOrNull { abs(it.timeMs - local) < 140L }
                        val updatedKfs = if (nearKf != null) {
                            au.volumeKeyframes.map { if (it.id == nearKf.id) it.copy(volumePercent = vol) else it }
                        } else {
                            val created = VolumeKeyframeNode(timeMs = local, volumePercent = vol)
                            _selectedVolumeKeyframeId.value = created.id
                            (au.volumeKeyframes + created).sortedBy { it.timeMs }
                        }
                        au.copy(reduceNoise = reduceNoise, volumeKeyframes = updatedKfs)
                    } else {
                        au.copy(volumePercent = vol, reduceNoise = reduceNoise)
                    }
                }
            )
        }
    }

    fun addOrUpdateAudioVolumeKeyframeAtPlayhead(audioId: String, volumePercentOverride: Int? = null) {
        val au = _snapshot.value.audioTracks.firstOrNull { it.id == audioId } ?: return
        val local = (_playheadMs.value - au.startMs).coerceIn(0L, (au.endMs - au.startMs).coerceAtLeast(1L))
        val evaluatedVol = volumePercentOverride ?: VolumeKeyframeEvaluator.evaluate(
            keyframes = au.volumeKeyframes,
            localTimeMs = local,
            baseVolumePercent = au.volumePercent,
        )
        mutate { s ->
            s.copy(
                audioTracks = s.audioTracks.map { item ->
                    if (item.id != audioId) item
                    else {
                        val existing = item.volumeKeyframes.firstOrNull { abs(it.timeMs - local) < 140L }
                        val next = if (existing != null) {
                            _selectedVolumeKeyframeId.value = existing.id
                            item.volumeKeyframes.map { if (it.id == existing.id) it.copy(volumePercent = evaluatedVol) else it }
                        } else {
                            val created = VolumeKeyframeNode(timeMs = local, volumePercent = evaluatedVol)
                            _selectedVolumeKeyframeId.value = created.id
                            (item.volumeKeyframes + created).sortedBy { it.timeMs }
                        }
                        item.copy(volumeKeyframes = next)
                    }
                }
            )
        }
    }

    fun deleteAudioVolumeKeyframeAtPlayhead(audioId: String) {
        val au = _snapshot.value.audioTracks.firstOrNull { it.id == audioId } ?: return
        val local = (_playheadMs.value - au.startMs).coerceIn(0L, (au.endMs - au.startMs).coerceAtLeast(1L))
        val targetKf = au.volumeKeyframes.firstOrNull { it.id == _selectedVolumeKeyframeId.value }
            ?: au.volumeKeyframes.firstOrNull { abs(it.timeMs - local) < 140L }
            ?: return
        mutate { s ->
            s.copy(
                audioTracks = s.audioTracks.map {
                    if (it.id == audioId) it.copy(volumeKeyframes = it.volumeKeyframes.filterNot { k -> k.id == targetKf.id }) else it
                }
            )
        }
        if (_selectedVolumeKeyframeId.value == targetKf.id) _selectedVolumeKeyframeId.value = null
    }

    fun deleteAllAudioVolumeKeyframes(audioId: String) {
        mutate { s ->
            s.copy(
                audioTracks = s.audioTracks.map {
                    if (it.id == audioId) it.copy(volumeKeyframes = emptyList()) else it
                }
            )
        }
        _selectedVolumeKeyframeId.value = null
    }

    fun selectAudioVolumeKeyframe(audioId: String, keyframeId: String) {
        val au = _snapshot.value.audioTracks.firstOrNull { it.id == audioId } ?: return
        val kf = au.volumeKeyframes.firstOrNull { it.id == keyframeId } ?: return
        selectAudioTrack(audioId)
        _selectedVolumeKeyframeId.value = keyframeId
        _playheadMs.value = (au.startMs + kf.timeMs).coerceIn(0L, totalTimelineDurationMs())
    }

    fun duplicateAudioTrack(id: String) {
        val src = _snapshot.value.audioTracks.firstOrNull { it.id == id } ?: return
        val copy = src.copy(id = UUID.randomUUID().toString())
        mutate { s -> s.copy(audioTracks = s.audioTracks + copy) }
        selectAudioTrack(copy.id)
    }

    fun splitAudioAtPlayhead(id: String) {
        val au = _snapshot.value.audioTracks.firstOrNull { it.id == id } ?: return
        if (_snapshot.value.isAudioTrackLocked(au.trackIndex)) {
            _statusMessage.value = "A${au.trackIndex + 1} is locked."
            return
        }
        val t = _playheadMs.value
        if (!isPlayheadInsideRange(t, au.startMs, au.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        if (t < au.startMs + 200L || t > au.endMs - 200L) {
            _statusMessage.value = "Move playhead further inside audio to split."
            return
        }
        val localMs = t - au.startMs
        val first = au.copy(
            endMs = t,
            volumeKeyframes = au.volumeKeyframes.filter { it.timeMs <= localMs },
        )
        val second = au.copy(
            id = UUID.randomUUID().toString(),
            startMs = t,
            sourceStartMs = au.sourceStartMs + localMs,
            volumeKeyframes = au.volumeKeyframes.filter { it.timeMs >= localMs }.map { it.copy(timeMs = it.timeMs - localMs) },
        )
        mutate { s ->
            s.copy(audioTracks = s.audioTracks.flatMap { if (it.id == id) listOf(first, second) else listOf(it) })
        }
        selectAudioTrack(second.id)
        _statusMessage.value = "Split at ${formatSplitTimeMs(t)}"
    }

    fun deleteAudioTrack(id: String) {
        val au = _snapshot.value.audioTracks.firstOrNull { it.id == id }
        if (au != null && _snapshot.value.isAudioTrackLocked(au.trackIndex)) {
            _statusMessage.value = "A${au.trackIndex + 1} is locked."
            return
        }
        mutate { s -> s.copy(audioTracks = s.audioTracks.filterNot { it.id == id }) }
        if (_selectedAudioId.value == id) _selectedAudioId.value = null
    }

    fun addTextOrCaption(text: String, isCaption: Boolean) {
        val clean = text.trim().ifBlank { if (isCaption) "LUNA Auto Caption" else "LUNA Text" }
        val dur = totalTimelineDurationMs()
        val start = _playheadMs.value.coerceIn(0L, (dur - 500L).coerceAtLeast(0L))
        val end = (start + 3_500L).coerceAtMost(dur).coerceAtLeast((start + 500L).coerceAtMost(dur))
        val item = TextTrackItem(text = clean, isCaption = isCaption, startMs = start, endMs = end)
        mutate { s -> s.copy(textTracks = s.textTracks + item) }
        selectTextTrack(item.id)
    }

    fun updateTextTrack(item: TextTrackItem) {
        mutate(pushHistory = false) { s ->
            s.copy(textTracks = s.textTracks.map { if (it.id == item.id) item else it })
        }
    }

    fun splitTextAtPlayhead(id: String) {
        if (_snapshot.value.isTextTrackLocked()) {
            _statusMessage.value = "TEXT track is locked."
            return
        }
        val tx = _snapshot.value.textTracks.firstOrNull { it.id == id } ?: return
        val t = _playheadMs.value
        if (!isPlayheadInsideRange(t, tx.startMs, tx.endMs)) {
            _statusMessage.value = "Move playhead onto clip first"
            return
        }
        if (t < tx.startMs + 200L || t > tx.endMs - 200L) {
            _statusMessage.value = "Move playhead further inside text to split."
            return
        }
        val localMs = t - tx.startMs
        val first = tx.copy(
            endMs = t,
            keyframes = tx.keyframes.filter { it.timeMs <= localMs },
        )
        val second = tx.copy(
            id = UUID.randomUUID().toString(),
            startMs = t,
            keyframes = tx.keyframes.filter { it.timeMs >= localMs }.map { it.copy(timeMs = it.timeMs - localMs) },
        )
        mutate { s ->
            s.copy(textTracks = s.textTracks.flatMap { if (it.id == id) listOf(first, second) else listOf(it) })
        }
        selectTextTrack(second.id)
        _statusMessage.value = "Split at ${formatSplitTimeMs(t)}"
    }

    fun generateAutoCaptions() {
        val dur = totalTimelineDurationMs()
        val half = dur / 2L
        val generated = listOf(
            TextTrackItem(text = "Cinema grade initialized", isCaption = true, startMs = 0L, endMs = half.coerceAtLeast(1_200L)),
            TextTrackItem(text = "Smooth easing keyframes active", isCaption = true, startMs = half, endMs = dur),
        )
        mutate { s -> s.copy(textTracks = s.textTracks.filterNot { it.isCaption } + generated) }
        _statusMessage.value = "Generated synced timeline captions."
    }

    fun deleteTextTrack(id: String) {
        if (_snapshot.value.isTextTrackLocked()) {
            _statusMessage.value = "TEXT track is locked."
            return
        }
        mutate { s -> s.copy(textTracks = s.textTracks.filterNot { it.id == id }) }
        if (_selectedTextId.value == id) _selectedTextId.value = null
    }

    fun toggleEndingCard() {
        mutate { s -> s.copy(hasEndingCard = !s.hasEndingCard) }
    }

    fun setCanvasBackground(argb: Long) {
        mutate { it.copy(canvasBackgroundArgb = argb) }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        redoStack.addLast(_snapshot.value)
        _snapshot.value = prev
        ProxyEffectPreviewCache.invalidateAll()
        syncUndoRedoFlags()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(_snapshot.value)
        _snapshot.value = next
        ProxyEffectPreviewCache.invalidateAll()
        syncUndoRedoFlags()
    }

    // --- XML CC Vault & Import/Export ---
    fun saveOrCreatePreset(preset: CcPreset, isNew: Boolean) {
        viewModelScope.launch {
            if (isNew || preset.id.isBlank()) {
                val clean = preset.copy(sourceType = "user_cc").clamped()
                repository.createPreset(clean).onSuccess { newId ->
                    val created = clean.copy(id = newId)
                    _statusMessage.value = "Saved \"${created.name}\" to My CCs"
                    applyPreset(created)
                }
            } else {
                repository.updatePreset(preset).onSuccess {
                    updateMatchingClipsCc(preset)
                    _statusMessage.value = "Updated \"${preset.name}\""
                }
            }
        }
    }

    fun renameCcPreset(preset: CcPreset, newName: String) {
        val cleanName = newName.trim().take(80)
        if (cleanName.isBlank()) return
        val slug = cleanName.lowercase(java.util.Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "renamed_cc" }
        val ext = if (preset.presetFormat == "CUBE_LUT" && preset.lutData.isNotBlank()) "cube" else "xml"
        val updated = preset.copy(
            name = cleanName,
            fileName = "$slug.$ext",
            updatedAtMillis = System.currentTimeMillis(),
        ).clamped()
        viewModelScope.launch {
            if (preset.id.isNotBlank()) {
                repository.updatePreset(updated)
            }
            updateMatchingClipsCc(updated)
            _statusMessage.value = "Renamed to \"${updated.name}\""
        }
    }

    fun duplicateCcPreset(preset: CcPreset) {
        val copyName = "${preset.name.take(70)} (Copy)"
        val slug = copyName.lowercase(java.util.Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "copied_cc" }
        val ext = if (preset.presetFormat == "CUBE_LUT" && preset.lutData.isNotBlank()) "cube" else "xml"
        val now = System.currentTimeMillis()
        val copyPreset = preset.copy(
            id = "",
            name = copyName,
            fileName = "$slug.$ext",
            sourceType = "user_cc",
            folderName = preset.folderName.ifBlank { "My CCs" },
            usageCount = 0L,
            createdAtMillis = now,
            updatedAtMillis = now,
        ).clamped()
        viewModelScope.launch {
            repository.createPreset(copyPreset).onSuccess {
                _statusMessage.value = "Duplicated \"${preset.name}\""
            }
        }
    }

    private fun updateMatchingClipsCc(updated: CcPreset) {
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { c ->
                    if (updated.id.isNotBlank() && c.ccPreset?.id == updated.id) {
                        c.copy(ccPreset = updated)
                    } else c
                },
                activePreset = if (updated.id.isNotBlank() && s.activePreset.id == updated.id) updated else s.activePreset,
            )
        }
    }

    fun toggleFavorite(preset: CcPreset) {
        if (preset.id.isBlank()) return
        viewModelScope.launch {
            val nextFav = !preset.isFavorite
            repository.toggleFavorite(preset.id, nextFav)
            updateMatchingClipsCc(preset.copy(isFavorite = nextFav))
        }
    }

    fun deletePreset(presetId: String) {
        if (presetId.isBlank()) return
        viewModelScope.launch {
            repository.deletePreset(presetId)
            _statusMessage.value = "Deleted CC"
        }
    }

    fun importXmlCcsFromUris(
        context: Context,
        uris: List<Uri>,
        applyLastToClip: Boolean = true,
        onImportedAndApplied: () -> Unit = {},
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            data class ParsedEntry(
                val fileName: String,
                val preset: CcPreset,
                val amResult: XmlCcParser.AmXmlParseResult? = null,
            )

            val entries = withContext(Dispatchers.IO) {
                uris.flatMap { uri ->
                    val name = VideoExportManager.queryDisplayName(context, uri) ?: "imported_cc.xml"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    if (bytes.isEmpty()) {
                        emptyList()
                    } else {
                        val utf8 = bytes.toString(java.nio.charset.StandardCharsets.UTF_8)
                            .trimStart('\uFEFF')
                            .trim()
                        if (XmlCcParser.looksLikeAlightMotionXml(name, utf8)) {
                            val amDoc = XmlCcParser.parseAlightMotionDocument(name, utf8)
                            if (amDoc != null) {
                                listOf(ParsedEntry(name, amDoc.preset, amDoc))
                            } else {
                                XmlCcParser.parseMultipleFromBytes(name, bytes).map { ParsedEntry(name, it, null) }
                            }
                        } else {
                            XmlCcParser.parseMultipleFromBytes(name, bytes).map { ParsedEntry(name, it, null) }
                        }
                    }
                }
            }
            if (entries.isEmpty()) {
                val failMsg = XmlCcApplier.FAILED_NO_VALID_EFFECTS_MESSAGE
                _statusMessage.value = failMsg
                recordAmAssistantNotice(failMsg)
                return@launch
            }

            val savedEntries = mutableListOf<ParsedEntry>()
            var invalidAmEncountered = false
            for (entry in entries) {
                if (entry.amResult != null && !entry.amResult.hasAnyValidEdits) {
                    invalidAmEncountered = true
                    continue
                }
                val normalized = entry.preset.copy(
                    sourceType = if (entry.preset.presetFormat == "CUBE_LUT") "imported_cube" else "imported_xml",
                    folderName = entry.preset.folderName.ifBlank { "My CCs" },
                ).clamped()
                repository.createPreset(normalized).onSuccess { newId ->
                    val savedPreset = normalized.copy(id = newId)
                    val savedAm = entry.amResult?.copy(preset = savedPreset)
                    savedEntries += entry.copy(preset = savedPreset, amResult = savedAm)
                }
            }

            if (savedEntries.isEmpty()) {
                val failMsg = if (invalidAmEncountered) {
                    XmlCcApplier.FAILED_NO_VALID_EFFECTS_MESSAGE
                } else {
                    "Could not read selected XML CC or .zip file."
                }
                _statusMessage.value = failMsg
                recordAmAssistantNotice(failMsg)
                return@launch
            }

            if (applyLastToClip) {
                val targetEntry = savedEntries.first()
                val activeClip = activeClipAtPlayhead()
                val applyRes = if (targetEntry.amResult != null) {
                    XmlCcApplier.apply(
                        snapshot = _snapshot.value,
                        targetClipId = activeClip.id,
                        amResult = targetEntry.amResult,
                        fileName = targetEntry.fileName,
                        fitToClip = _snapshot.value.fitPresetToClip,
                    )
                } else {
                    XmlCcApplier.applyPreset(
                        snapshot = _snapshot.value,
                        targetClipId = activeClip.id,
                        preset = targetEntry.preset,
                        fileName = targetEntry.fileName,
                        fitToClip = _snapshot.value.fitPresetToClip,
                    )
                }
                if (applyRes.success && applyRes.updatedSnapshot != null) {
                    mutate { applyRes.updatedSnapshot }
                    _selectedCcTrackId.value = applyRes.appliedTrackId
                    ProxyEffectPreviewCache.invalidateAll()
                    saveProjectImmediately()
                    if (targetEntry.preset.id.isNotBlank()) {
                        repository.incrementUsage(targetEntry.preset.id)
                    }
                    _statusMessage.value = applyRes.message
                    recordAmAssistantNotice(applyRes.message)
                    onImportedAndApplied()
                } else {
                    _statusMessage.value = applyRes.message
                    recordAmAssistantNotice(applyRes.message)
                }
            } else {
                _statusMessage.value = if (savedEntries.size == 1) "Imported 1 CC" else "Imported ${savedEntries.size} CCs"
                onImportedAndApplied()
            }
        }
    }

    fun writeXmlCcToUri(context: Context, preset: CcPreset, destUri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val content = XmlCcParser.serializeToXmlCc(preset)
                    context.contentResolver.openOutputStream(destUri)?.use { it.write(content.toByteArray()) }
                }
            }.onSuccess { _statusMessage.value = "Saved ${preset.name}.xml to local drive." }
        }
    }

    fun startHighQualityExport(config: ExportConfig) {
        val video = _selectedVideo.value
        if (video == null) {
            _exportState.value = ExportUiState.Error("Import a video clip before exporting.")
            return
        }
        val snap = _snapshot.value
        val enrichedConfig = config.copy(
            resolution = com.example.domain.video.ExportResolution.FHD_1080P,
            frameRate = 60,
            codec = com.example.domain.video.ExportCodec.H264,
            aspectPreset = _aspectPreset.value,
            canvasFitMode = _canvasFitMode.value,
            customWidth = _customCanvasWidth.value,
            customHeight = _customCanvasHeight.value,
        )
        _exportState.value = ExportUiState.Rendering(
            0,
            "Preparing Multi-Track Composition (${enrichedConfig.resolution.shortLabel} @ ${enrichedConfig.frameRate}fps)...",
        )
        var pendingExportWarning: String? = null
        exportManager.startCapCutExport(
            sourceVideoUri = video.uri,
            snapshot = snap,
            aspectPreset = _aspectPreset.value,
            canvasFitMode = _canvasFitMode.value,
            config = enrichedConfig,
            onProgress = { pct ->
                _exportState.value = ExportUiState.Rendering(pct, "Exporting ${enrichedConfig.resolution.shortLabel} • ${enrichedConfig.frameRate}fps...")
            },
            onWarning = { warn ->
                pendingExportWarning = warn
                _statusMessage.value = warn
            },
            onSuccess = { record, locationLabel ->
                _exportState.value = ExportUiState.Success(
                    record = record,
                    savedLocationLabel = locationLabel,
                    warningMessage = pendingExportWarning,
                )
                viewModelScope.launch {
                    repository.recordExport(record)
                    if (snap.activePreset.id.isNotBlank()) repository.incrementUsage(snap.activePreset.id)
                }
            },
            onError = { msg -> _exportState.value = ExportUiState.Error(msg) },
        )
    }

    fun startTestPreviewExport(config: ExportConfig) {
        val video = _selectedVideo.value
        if (video == null) {
            _exportState.value = ExportUiState.Error("Import a video clip before previewing export.")
            return
        }
        val snap = _snapshot.value
        val testConfig = config.copy(
            fileName = "luna_preview_test",
            maxDurationMs = 3_000L,
            isPreviewTest = true,
            aspectPreset = _aspectPreset.value,
            canvasFitMode = _canvasFitMode.value,
            customWidth = _customCanvasWidth.value,
            customHeight = _customCanvasHeight.value,
        )
        _exportState.value = ExportUiState.Rendering(
            0,
            "Rendering 3s Test Preview (${testConfig.resolution.shortLabel} @ ${testConfig.frameRate}fps)...",
        )
        exportManager.startCapCutExport(
            sourceVideoUri = video.uri,
            snapshot = snap,
            aspectPreset = _aspectPreset.value,
            canvasFitMode = _canvasFitMode.value,
            config = testConfig,
            onProgress = { pct ->
                _exportState.value = ExportUiState.Rendering(
                    pct,
                    "Rendering 3s Test Preview • ${testConfig.resolution.shortLabel}...",
                )
            },
            onWarning = { warn ->
                _statusMessage.value = warn
            },
            onSuccess = { record, _ ->
                _exportState.value = ExportUiState.TestPreviewReady(
                    uri = Uri.parse(record.localUriString),
                    durationMs = record.durationMs.coerceAtLeast(250L),
                    fileSizeBytes = record.fileSizeBytes,
                    resolutionLabel = record.resolutionLabel,
                )
            },
            onError = { msg -> _exportState.value = ExportUiState.Error(msg) },
        )
    }

    // --- V3 Layout Switcher (Stealth LUNA Pro / LUNA Cut / LUNA Node / LUNA FX) ---
    fun switchEditorLayout(mode: EditorLayoutMode, screenWidthDp: Float) {
        if (mode == EditorLayoutMode.LUNA_FX && screenWidthDp < 600f) {
            _statusMessage.value = "Needs a large screen"
            return
        }
        if (_snapshot.value.editorLayoutMode == mode) return
        _layoutGlitchNonce.value += 1
        _isDrawingBoneMode.value = false
        mutate(pushHistory = false) { it.copy(editorLayoutMode = mode) }
        _statusMessage.value = "Switched to ${mode.displayName}"
    }

    // --- V3 Bones Rigging ---
    fun toggleDrawBonesMode() {
        _isDrawingBoneMode.value = !_isDrawingBoneMode.value
    }

    fun addBoneAtPreview(jointXNorm: Float, jointYNorm: Float) {
        val snap = _snapshot.value
        val parent = _selectedBoneId.value?.let { id -> snap.bones.firstOrNull { it.id == id } }
        val activeTargetId = _selectedClipId.value ?: _selectedOverlayId.value ?: _selectedTextId.value ?: activeClipAtPlayhead().id
        val newBone = RigBone(
            name = "Bone ${snap.bones.size + 1}",
            parentId = parent?.id,
            jointX = jointXNorm.coerceIn(0.05f, 0.95f),
            jointY = jointYNorm.coerceIn(0.05f, 0.95f),
            lengthNorm = 0.20f,
            spinDeg = 0f,
            attachedItemId = parent?.attachedItemId ?: activeTargetId,
        )
        mutate { s -> s.copy(bones = s.bones + newBone) }
        _selectedBoneId.value = newBone.id
        _isDrawingBoneMode.value = false
    }

    fun createRootBone() {
        val snap = _snapshot.value
        val activeTargetId = _selectedClipId.value ?: _selectedOverlayId.value ?: _selectedTextId.value ?: activeClipAtPlayhead().id
        val bone = RigBone(
            name = "Bone ${snap.bones.size + 1}",
            parentId = null,
            jointX = 0.5f,
            jointY = 0.5f,
            lengthNorm = 0.22f,
            spinDeg = 0f,
            attachedItemId = activeTargetId,
        )
        mutate { s -> s.copy(bones = s.bones + bone) }
        _selectedBoneId.value = bone.id
    }

    fun createChildBone() {
        val snap = _snapshot.value
        val parent = _selectedBoneId.value?.let { id -> snap.bones.firstOrNull { it.id == id } }
            ?: snap.bones.lastOrNull()
        val tip = parent?.tipPosition() ?: (0.5f to 0.5f)
        val child = RigBone(
            name = "Bone ${snap.bones.size + 1}",
            parentId = parent?.id,
            jointX = tip.first,
            jointY = tip.second,
            lengthNorm = 0.18f,
            spinDeg = 0f,
            attachedItemId = parent?.attachedItemId ?: activeClipAtPlayhead().id,
        )
        mutate { s -> s.copy(bones = s.bones + child) }
        _selectedBoneId.value = child.id
    }

    fun selectBone(boneId: String?) {
        _selectedBoneId.value = boneId
    }

    fun updateBone(bone: RigBone, commitHistory: Boolean = false) {
        mutate(pushHistory = commitHistory) { s ->
            s.copy(bones = s.bones.map { if (it.id == bone.id) bone else it })
        }
    }

    fun deleteBone(boneId: String) {
        mutate { s ->
            s.copy(bones = s.bones.filterNot { it.id == boneId }.map { if (it.parentId == boneId) it.copy(parentId = null) else it })
        }
        if (_selectedBoneId.value == boneId) {
            _selectedBoneId.value = _snapshot.value.bones.firstOrNull()?.id
        }
    }

    fun attachBoneToSelected(boneId: String, itemId: String?) {
        mutate { s ->
            s.copy(bones = s.bones.map { if (it.id == boneId) it.copy(attachedItemId = itemId) else it })
        }
    }

    // --- V3 Effects Browser & Chain ---
    fun previewCatalogEffectSpec(spec: CatalogEffectSpec?) {
        _previewCatalogEffect.value = spec
    }

    fun addEffectFromCatalog(spec: CatalogEffectSpec) {
        if (spec.shaderKey == "time_slice") {
            _previewCatalogEffect.value = null
            applyNodeTimeslice()
            return
        }
        val activeClip = activeClipAtPlayhead()
        val span = clipSpans().firstOrNull { it.clip.id == activeClip.id }
        val dur = totalTimelineDurationMs()
        val t = _playheadMs.value
        val startMs = span?.startMs ?: t.coerceIn(0L, (dur - 500L).coerceAtLeast(0L))
        val endMs = span?.endMs ?: (startMs + 3_000L).coerceAtMost(dur).coerceAtLeast(startMs + 500L)
        val layer = spec.createLayer(
            startMs = startMs,
            endMs = endMs,
            applyToAllVideos = true,
            targetClipId = activeClip.id,
        )
        mutate { s ->
            val recent = (listOf(spec.shaderKey) + s.effectRecentIds).distinct().take(12)
            val mine = (listOf(spec.shaderKey) + s.myEffectIds).distinct().take(16)
            s.copy(
                effectLayers = s.effectLayers + layer,
                effectRecentIds = recent,
                myEffectIds = mine,
            )
        }
        _previewCatalogEffect.value = null
        clearAllTrackSelections()
        _selectedEffectId.value = layer.id
        _statusMessage.value = "Added ${spec.name} to chain"
    }

    fun applyOrUpdateCutCatalogEffect(spec: CatalogEffectSpec) {
        if (spec.shaderKey == "time_slice") {
            applyNodeTimeslice()
            return
        }
        val activeClip = activeClipAtPlayhead()
        val span = clipSpans().firstOrNull { it.clip.id == activeClip.id }
        val dur = totalTimelineDurationMs()
        val t = _playheadMs.value
        val targetFx = _snapshot.value.effectLayers.firstOrNull {
            it.id == _selectedEffectId.value && it.resolvedShaderKey() == spec.shaderKey
        } ?: _snapshot.value.effectLayers.lastOrNull {
            it.resolvedShaderKey() == spec.shaderKey && t in it.startMs..it.endMs
        }
        if (targetFx != null) {
            _selectedEffectId.value = targetFx.id
            mutate { s ->
                val recent = (listOf(spec.shaderKey) + s.effectRecentIds).distinct().take(12)
                s.copy(effectRecentIds = recent)
            }
            return
        }
        val startMs = span?.startMs ?: t.coerceIn(0L, (dur - 500L).coerceAtLeast(0L))
        val endMs = span?.endMs ?: (startMs + 3_000L).coerceAtMost(dur).coerceAtLeast(startMs + 500L)
        val layer = spec.createLayer(
            startMs = startMs,
            endMs = endMs,
            applyToAllVideos = true,
            targetClipId = activeClip.id,
        )
        mutate { s ->
            val recent = (listOf(spec.shaderKey) + s.effectRecentIds).distinct().take(12)
            val mine = (listOf(spec.shaderKey) + s.myEffectIds).distinct().take(16)
            s.copy(
                effectLayers = s.effectLayers + layer,
                effectRecentIds = recent,
                myEffectIds = mine,
            )
        }
        _selectedEffectId.value = layer.id
    }

    fun toggleEffectEnabled(effectId: String) {
        mutate { s ->
            s.copy(
                effectLayers = s.effectLayers.map {
                    if (it.id == effectId) it.copy(isEnabled = !it.isEnabled) else it
                }
            )
        }
    }

    fun moveEffectOrder(effectId: String, delta: Int) {
        mutate { s ->
            val list = s.effectLayers.toMutableList()
            val idx = list.indexOfFirst { it.id == effectId }
            if (idx < 0) return@mutate s
            val targetIdx = (idx + delta).coerceIn(0, list.lastIndex)
            if (targetIdx == idx) return@mutate s
            val item = list.removeAt(idx)
            list.add(targetIdx, item)
            s.copy(effectLayers = list)
        }
    }

    fun updateEffectParams(
        effectId: String,
        intensity: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        p4: Float,
        commitHistory: Boolean = false,
    ) {
        mutate(pushHistory = commitHistory) { s ->
            s.copy(
                effectLayers = s.effectLayers.map { fx ->
                    if (fx.id != effectId) fx
                    else fx.copy(
                        intensity = intensity.coerceIn(0f, 1f),
                        param1 = p1.coerceIn(0f, 1f),
                        param2 = p2.coerceIn(0f, 1f),
                        param3 = p3.coerceIn(0f, 1f),
                        param4 = p4.coerceIn(0f, 1f),
                    )
                }
            )
        }
    }

    fun resetEffectParams(effectId: String) {
        val fx = _snapshot.value.effectLayers.firstOrNull { it.id == effectId } ?: return
        val spec = LunaEffectsCatalog.resolveSpec(fx) ?: return
        updateEffectParams(
            effectId = effectId,
            intensity = spec.defaultIntensity,
            p1 = spec.param1Spec.toNormalized(spec.param1Spec.defaultValue),
            p2 = spec.param2Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f,
            p3 = spec.param3Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f,
            p4 = spec.param4Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f,
            commitHistory = true,
        )
    }

    fun toggleEffectFavorite(shaderKey: String) {
        mutate(pushHistory = false) { s ->
            val next = if (shaderKey in s.effectFavoriteIds) {
                s.effectFavoriteIds - shaderKey
            } else {
                listOf(shaderKey) + s.effectFavoriteIds
            }
            s.copy(effectFavoriteIds = next)
        }
    }

    // --- V3 CCs (Fit-to-Clip Keyframe Stretching, Folders, Multi-Import) ---
    fun setFitPresetToClip(enabled: Boolean) {
        mutate(pushHistory = false) { it.copy(fitPresetToClip = enabled) }
    }

    fun applyPresetWithFit(preset: CcPreset) {
        val activeClip = activeClipAtPlayhead()
        val fit = _snapshot.value.fitPresetToClip
        val applyRes = XmlCcApplier.applyPreset(
            snapshot = _snapshot.value,
            targetClipId = activeClip.id,
            preset = preset,
            fileName = preset.fileName.ifBlank { preset.name },
            fitToClip = fit,
        )
        if (!applyRes.success || applyRes.updatedSnapshot == null) {
            _statusMessage.value = applyRes.message
            recordAmAssistantNotice(applyRes.message)
            return
        }
        mutate { applyRes.updatedSnapshot }
        _selectedCcTrackId.value = applyRes.appliedTrackId
        ProxyEffectPreviewCache.invalidateAll()
        saveProjectImmediately()
        if (preset.id.isNotBlank()) {
            viewModelScope.launch { repository.incrementUsage(preset.id) }
        }
        val isAmOrXml = preset.ccVersion.contains("Alight Motion", ignoreCase = true) ||
            preset.tags.any { it.equals("AM XML", ignoreCase = true) } ||
            preset.sourceType == "imported_xml"
        if (isAmOrXml) {
            _statusMessage.value = applyRes.message
            recordAmAssistantNotice(applyRes.message)
        } else {
            val layerCount = applyRes.updatedSnapshot.ccTracks.firstOrNull { it.id == applyRes.appliedTrackId }?.layers?.size ?: 1
            val layerNote = if (layerCount > 1) " ($layerCount layers)" else ""
            val unsupportedNote = preset.unsupportedEffects.firstOrNull()?.let { " • $it" }.orEmpty()
            _statusMessage.value = if (applyRes.keyframeCount > 0 && fit) {
                "Applied ${preset.name}$layerNote (keyframes fit)$unsupportedNote"
            } else {
                "Applied ${preset.name}$layerNote$unsupportedNote"
            }
        }
    }

    fun setPresetFolder(preset: CcPreset, folderName: String) {
        val cleanFolder = folderName.trim().take(48).ifBlank { "My CCs" }
        val key = preset.id.ifBlank { preset.name }
        mutate(pushHistory = false) { s ->
            s.copy(presetFolderMap = s.presetFolderMap + (key to cleanFolder))
        }
        if (preset.id.isNotBlank()) {
            viewModelScope.launch {
                val updated = preset.copy(folderName = cleanFolder)
                repository.updatePreset(updated)
                updateMatchingClipsCc(updated)
            }
        }
    }

    fun importPresetsFromUris(context: Context, uris: List<Uri>, onImportedAndApplied: () -> Unit = {}) {
        importXmlCcsFromUris(context, uris, applyLastToClip = true) {
            onImportedAndApplied()
        }
    }

    // --- V3 3-Dot Menu, Composition Settings, Clip/Text Pro Props ---
    fun applyCompositionSettings(
        aspect: AspectPreset,
        customW: Int,
        customH: Int,
        resolutionLabel: String,
        fps: Int,
        backgroundArgb: Long,
    ) {
        hasModifiedInSession = true
        val safeW = customW.coerceIn(240, 4320)
        val safeH = customH.coerceIn(240, 4320)
        val safeFps = fps.coerceIn(1, 120)
        _aspectPreset.value = aspect
        _customCanvasWidth.value = safeW
        _customCanvasHeight.value = safeH
        _projectResolution.value = resolutionLabel
        _projectFps.value = safeFps
        mutate { s ->
            s.copy(
                canvasBackgroundArgb = backgroundArgb,
                customCanvasWidth = safeW,
                customCanvasHeight = safeH,
            )
        }
        saveProjectImmediately()
        _statusMessage.value = "Applied ${aspect.label} • $resolutionLabel • ${safeFps}fps"
    }

    fun flipSelectedHorizontal() {
        val clip = activeClipAtPlayhead()
        val next = clip.transform.copy(mirrorHorizontal = !clip.transform.mirrorHorizontal)
        mutateClip(clip.id) { it.copy(transform = next) }
    }

    fun flipSelectedVertical() {
        val clip = activeClipAtPlayhead()
        val next = clip.transform.copy(flipVertical = !clip.transform.flipVertical)
        mutateClip(clip.id) { it.copy(transform = next) }
    }

    fun applyCanvasFitToSelected(fitMode: CanvasFitMode) {
        hasModifiedInSession = true
        _canvasFitMode.value = fitMode
        val clip = activeClipAtPlayhead()
        when (fitMode) {
            CanvasFitMode.FIT -> {
                val cur = evaluatedClipTransform(clip)
                updateSelectedClipTransform(cur.copy(posX = 0f, posY = 0f, zoomPercent = 100f), pushHistory = true)
            }
            CanvasFitMode.FILL, CanvasFitMode.WIDE_CINEMA -> fillSelectedClipCanvas()
            CanvasFitMode.STRETCH -> {
                val cur = evaluatedClipTransform(clip)
                updateSelectedClipTransform(cur.copy(posX = 0f, posY = 0f, zoomPercent = 100f), pushHistory = true)
            }
        }
        scheduleAutosave()
        _statusMessage.value = "${fitMode.label} to Composition Area"
    }

    fun toggleClippingMaskSelected() {
        val clip = activeClipAtPlayhead()
        val targetMaskOwner = if (clip.clippingMaskClipId != null) {
            null
        } else {
            _snapshot.value.clips.firstOrNull { it.id != clip.id && it.trackIndex < clip.trackIndex }?.id
                ?: _snapshot.value.clips.firstOrNull { it.id != clip.id }?.id
        }
        mutateClip(clip.id) { it.copy(clippingMaskClipId = targetMaskOwner) }
        _statusMessage.value = if (targetMaskOwner != null) "Clipping mask enabled" else "Clipping mask removed"
    }

    fun toggleMagneticSnapping() {
        val next = !_snapshot.value.magneticSnapping
        mutate(pushHistory = false) { it.copy(magneticSnapping = next) }
        _statusMessage.value = if (next) "Magnetic snapping ON" else "Magnetic snapping OFF"
    }

    fun preRenderPreviewCache(
        context: Context,
        includeAllClips: Boolean = false,
        onlySelectedClip: Boolean = false,
    ) {
        val snap = _snapshot.value
        val hasMedia = _selectedVideo.value != null || snap.clips.any { !it.effectiveUriString().isNullOrBlank() }
        if (!hasMedia) {
            _statusMessage.value = "Import a video clip before pre-rendering"
            return
        }
        val targetClipId = if (onlySelectedClip) activeClipAtPlayhead().id else null
        viewModelScope.launch {
            try {
                val (h, fps) = _previewQuality.value.effectiveProxySpec(_autoDroppedTo360p.value)
                _statusMessage.value = if (onlySelectedClip) {
                    "Pre-rendering selected clip (${h}p/${fps}fps)..."
                } else {
                    "Pre-rendering timeline (${h}p/${fps}fps)..."
                }
                restoreProjectThumbnailsIfNeeded(context)
                val rendered = ProxyEffectPreviewCache.preRenderAffectedClips(
                    context = context,
                    snapshot = _snapshot.value,
                    fallbackSourceUri = _selectedVideo.value?.uri,
                    bypassEffects = _bypassEffects.value,
                    proxyHeight = h,
                    proxyFps = fps,
                    includeUnmodifiedClips = includeAllClips || onlySelectedClip,
                    onlyClipId = targetClipId,
                )
                _statusMessage.value = when {
                    rendered > 0 -> "Pre-rendered $rendered clip(s) to ${h}p/${fps}fps smooth cache"
                    ProxyEffectPreviewCache.cachedProxyUris.value.isNotEmpty() -> "Proxy cache ready (${h}p ${fps}fps)"
                    else -> "No heavy effects found • enable \"Include raw clips\" to cache raw 4K video"
                }
            } catch (_: CancellationException) {
                _statusMessage.value = "Pre-render cancelled"
            } catch (err: Throwable) {
                _statusMessage.value = "Pre-render failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun cancelPreRender() {
        ProxyEffectPreviewCache.cancelPreRender()
        _statusMessage.value = "Pre-render cancelled"
    }

    fun clearPreRenderCache(context: Context) {
        viewModelScope.launch {
            val freed = ProxyEffectPreviewCache.clearDiskCache(context)
            val label = when {
                freed >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", freed / (1024.0 * 1024.0))
                freed >= 1024L -> "${freed / 1024L} KB"
                else -> "0 MB"
            }
            _statusMessage.value = "Cleared pre-render cache ($label freed)"
        }
    }

    fun refreshPreRenderStats(context: Context) {
        val eligible = _snapshot.value.clips.count { !it.effectiveUriString().isNullOrBlank() || _selectedVideo.value != null }
        ProxyEffectPreviewCache.refreshCacheStats(context, totalEligibleClips = eligible)
    }

    fun removeInstalledExtension(id: String) {
        LunaDynamicEffectRegistry.removeExtension(id)
        ProxyEffectPreviewCache.invalidateAll()
        _statusMessage.value = "Removed runtime effect extension"
    }

    suspend fun interpretXmlWithAi(
        context: Context,
        uri: Uri,
        modelId: String,
    ): Result<AiXmlInterpretResult> {
        val appCtx = context.applicationContext
        LunaDynamicEffectRegistry.init(appCtx)
        val (fileName, rawText) = withContext(Dispatchers.IO) {
            runCatching {
                val name = VideoExportManager.queryDisplayName(appCtx, uri) ?: "preset.xml"
                val maxBytes = 512 * 1024
                val bytes = appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    val buf = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var total = 0
                    while (total < maxBytes) {
                        val read = input.read(chunk, 0, minOf(chunk.size, maxBytes - total))
                        if (read <= 0) break
                        buf.write(chunk, 0, read)
                        total += read
                    }
                    buf.toByteArray()
                } ?: ByteArray(0)
                name to bytes.toString(java.nio.charset.StandardCharsets.UTF_8)
            }.getOrElse { "preset.xml" to "" }
        }
        if (rawText.isBlank()) {
            return Result.failure(IllegalArgumentException("Could not read XML file (empty or inaccessible)."))
        }
        val activeDur = activeClipAtPlayhead().timelineDurationMs().coerceAtLeast(1_000L)
        return AiXmlPresetInterpreter.interpretXml(
            fileName = fileName,
            rawXmlText = rawText,
            modelId = modelId,
            clipDurationMs = activeDur,
        )
    }

    fun applyAiXmlResult(context: Context, result: AiXmlInterpretResult): String {
        val appCtx = context.applicationContext
        LunaDynamicEffectRegistry.init(appCtx)
        val installed = LunaDynamicEffectRegistry.registerAll(result.newExtensions)

        val activeClip = activeClipAtPlayhead()
        val spanStart = computeTrackSpans(_snapshot.value.clips, activeClip.trackIndex)
            .firstOrNull { it.clip.id == activeClip.id }?.startMs ?: activeClip.timelineStartMs
        val clipDur = activeClip.timelineDurationMs().coerceAtLeast(1_000L)
        val totalTimeline = maxOf(totalTimelineDurationMs(), spanStart + clipDur, 1_000L)

        var workingSnap = _snapshot.value
        var appliedCcName: String? = null

        val baseAm = result.baseAmResult
        if (baseAm != null && baseAm.hasAnyValidEdits) {
            val normalized = baseAm.preset.copy(
                id = baseAm.preset.id.ifBlank { "ai_xml_${UUID.randomUUID().toString().take(8)}" },
                name = result.presetName.ifBlank { baseAm.preset.name },
                sourceType = "imported_xml",
                folderName = "My CCs",
            ).clamped()
            viewModelScope.launch { repository.createPreset(normalized) }
            val applyRes = XmlCcApplier.apply(
                snapshot = workingSnap,
                targetClipId = activeClip.id,
                amResult = baseAm.copy(preset = normalized),
                fileName = result.fileName,
                fitToClip = _snapshot.value.fitPresetToClip,
            )
            if (applyRes.success && applyRes.updatedSnapshot != null) {
                workingSnap = applyRes.updatedSnapshot
                appliedCcName = normalized.name
            }
        } else if (result.ccAdjustments.isNotEmpty()) {
            val cc = result.ccAdjustments
            val synthesized = CcPreset(
                id = "ai_xml_${UUID.randomUUID().toString().take(8)}",
                name = result.presetName.ifBlank { "AI XML Look" },
                fileName = result.fileName,
                description = result.summary.take(180),
                sourceType = "imported_xml",
                presetFormat = "XML_CC",
                ccVersion = "LUNA AI XML (${result.modelUsed})",
                folderName = "My CCs",
                tags = listOf("AI XML", "OpenRouter"),
                brightness = (cc["brightness"] ?: 0f).toDouble(),
                exposure = (cc["exposure"] ?: 0f).toDouble(),
                contrast = (cc["contrast"] ?: 0f).toDouble(),
                saturation = ((cc["saturation"] ?: 0f) + (cc["vibrance"] ?: 0f) * 0.45f).toDouble(),
                hueShift = (cc["hue_shift"] ?: 0f).toDouble(),
                temperature = (cc["temperature"] ?: 0f).toDouble(),
                tint = (cc["tint"] ?: 0f).toDouble(),
                highlights = (cc["highlights"] ?: 0f).toDouble(),
                shadows = (cc["shadows"] ?: 0f).toDouble(),
                vignetteIntensity = (cc["vignette"] ?: 0f).toDouble(),
                glowIntensity = (cc["glow"] ?: 0f).toDouble(),
                blurRadius = (cc["blur"] ?: 0f).toDouble(),
                grainAmount = (cc["grain"] ?: 0f).toDouble(),
                durationMs = clipDur,
            ).clamped()
            viewModelScope.launch { repository.createPreset(synthesized) }
            val applyRes = XmlCcApplier.applyPreset(
                snapshot = workingSnap,
                targetClipId = activeClip.id,
                preset = synthesized,
                fileName = result.fileName,
                fitToClip = _snapshot.value.fitPresetToClip,
            )
            if (applyRes.success && applyRes.updatedSnapshot != null) {
                workingSnap = applyRes.updatedSnapshot
                appliedCcName = synthesized.name
            }
            val hasExtraAdjust = listOf("whites", "blacks", "sharpen", "clarity", "brilliance", "fade").any { cc.containsKey(it) }
            if (hasExtraAdjust) {
                workingSnap = workingSnap.copy(
                    clips = workingSnap.clips.map { clip ->
                        if (clip.id != activeClip.id) clip
                        else clip.copy(
                            adjust = clip.adjust.copy(
                                whites = ((cc["whites"] ?: 0f) * 50f).coerceIn(-50f, 50f),
                                blacks = ((cc["blacks"] ?: 0f) * 50f).coerceIn(-50f, 50f),
                                sharpen = ((cc["sharpen"] ?: 0f) * 100f).coerceIn(0f, 100f),
                                clarity = ((cc["clarity"] ?: 0f) * 50f).coerceIn(-50f, 50f),
                                brilliance = ((cc["brilliance"] ?: 0f) * 50f).coerceIn(-50f, 50f),
                                fade = ((cc["fade"] ?: 0f) * 100f).coerceIn(0f, 100f),
                            )
                        )
                    }
                )
            }
        }

        var addedFxCount = 0
        if (result.effectLayers.isNotEmpty()) {
            val existingSigs = workingSnap.effectLayers
                .map { "${it.resolvedShaderKey().lowercase(java.util.Locale.US)}:${it.startMs}:${it.endMs}" }
                .toMutableSet()
            val newLayers = result.effectLayers.mapNotNull { planned ->
                val sMs = (spanStart + planned.startMs).coerceIn(0L, (totalTimeline - 200L).coerceAtLeast(0L))
                val rawEnd = if (planned.endMs > planned.startMs) spanStart + planned.endMs else spanStart + clipDur
                val eMs = rawEnd.coerceIn(sMs + 200L, totalTimeline)
                val sig = "${planned.shaderKey.lowercase(java.util.Locale.US)}:$sMs:$eMs"
                if (!existingSigs.add(sig)) return@mapNotNull null
                VideoEffectLayer(
                    id = UUID.randomUUID().toString(),
                    intensity = planned.intensity.coerceIn(0.05f, 1f),
                    startMs = sMs,
                    endMs = eMs,
                    applyToAllVideos = true,
                    name = planned.name.ifBlank { planned.shaderKey },
                    shaderKey = planned.shaderKey,
                    isEnabled = true,
                    param1 = planned.p1.coerceIn(0f, 1f),
                    param2 = planned.p2.coerceIn(0f, 1f),
                    param3 = planned.p3.coerceIn(0f, 1f),
                    param4 = planned.p4.coerceIn(0f, 1f),
                    targetClipId = activeClip.id,
                )
            }
            addedFxCount = newLayers.size
            if (newLayers.isNotEmpty()) {
                workingSnap = workingSnap.copy(effectLayers = workingSnap.effectLayers + newLayers)
            }
        }

        if (result.speedMultiplier != null || result.transform != null) {
            workingSnap = workingSnap.copy(
                clips = workingSnap.clips.map { clip ->
                    if (clip.id != activeClip.id) clip
                    else {
                        val nextSpeed = result.speedMultiplier?.let { spd ->
                            SpeedSettings(mode = SpeedMode.NORMAL, normalSpeed = spd.coerceIn(0.1f, 4.0f))
                        } ?: clip.speed
                        val nextTransform = result.transform?.let { tr ->
                            clip.transform.copy(
                                zoomPercent = tr.zoomPercent?.coerceIn(100f, 320f) ?: clip.transform.zoomPercent,
                                posX = tr.posX?.coerceIn(-1f, 1f) ?: clip.transform.posX,
                                posY = tr.posY?.coerceIn(-1f, 1f) ?: clip.transform.posY,
                                rotateDeg = tr.rotateDeg?.coerceIn(-360f, 360f) ?: clip.transform.rotateDeg,
                            )
                        } ?: clip.transform
                        clip.copy(speed = nextSpeed, transform = nextTransform)
                    }
                }
            )
        }

        mutate(pushHistory = true) { workingSnap }
        ProxyEffectPreviewCache.invalidateAll()
        saveProjectImmediately()

        val parts = buildList {
            if (appliedCcName != null) add("CC \"$appliedCcName\"")
            if (addedFxCount > 0) add("$addedFxCount FX layer(s)")
            if (installed.isNotEmpty()) add("${installed.size} new extension(s) installed")
            if (result.speedMultiplier != null) add("Speed ${String.format(java.util.Locale.US, "%.2fx", result.speedMultiplier)}")
            if (result.transform != null) add("Transform")
        }
        val msg = if (parts.isNotEmpty()) {
            "Applied ${result.presetName}: ${parts.joinToString(" • ")}"
        } else {
            "Imported ${result.presetName} (${result.modelUsed})"
        }
        _statusMessage.value = msg
        recordAmAssistantNotice(msg)
        return msg
    }

    fun writeProjectZipToUri(context: Context, destUri: Uri) {
        viewModelScope.launch {
            val snap = _snapshot.value
            val state = PersistedProjectState(
                projectId = _activeProjectId.value,
                title = _projectTitle.value,
                aspectPreset = _aspectPreset.value,
                resolutionLabel = _projectResolution.value,
                fps = _projectFps.value,
                canvasFitMode = _canvasFitMode.value,
                playheadMs = _playheadMs.value,
                timelineZoom = _timelineZoom.value,
                customWidth = _customCanvasWidth.value,
                customHeight = _customCanvasHeight.value,
                thumbnailPath = _activeProjectThumbnailPath.value,
                previewQuality = _previewQuality.value,
                snapshot = snap,
            )
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = Json { prettyPrint = true; encodeDefaults = true }
                    val projectJson = json.encodeToString(state)
                    val presetDesc = XmlCcParser.serializeToXmlCc(snap.activePreset)
                    context.contentResolver.openOutputStream(destUri)?.use { out ->
                        ZipOutputStream(out).use { zos ->
                            zos.putNextEntry(ZipEntry("luna_project.json"))
                            zos.write(projectJson.toByteArray())
                            zos.closeEntry()
                            val ccFile = snap.activePreset.fileName.ifBlank { "active_cc.xml" }
                            zos.putNextEntry(ZipEntry(if (ccFile.endsWith(".xml", true) || ccFile.endsWith(".cc", true)) ccFile else "$ccFile.xml"))
                            zos.write(presetDesc.toByteArray())
                            zos.closeEntry()
                        }
                    }
                }
            }
            result.onSuccess {
                _statusMessage.value = "Shared LUNA project bundle (.zip)"
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to bundle project"
            }
        }
    }

    fun updateSelectedClipProProps(commitHistory: Boolean = false, updater: (VideoClipSegment) -> VideoClipSegment) {
        val target = activeClipAtPlayhead()
        if (_snapshot.value.isVideoTrackLocked(target.trackIndex)) return
        mutate(pushHistory = commitHistory) { s ->
            s.copy(
                clips = s.clips.map {
                    if (it.id == target.id) {
                        val updated = updater(it)
                        updated.copy(
                            depthAmount = updated.depthAmount.coerceIn(0f, 1f),
                            opacity = updated.opacity.coerceIn(0f, 1f),
                        )
                    } else it
                }
            )
        }
    }

    fun updateSelectedTextFontAndSize(fontName: String, fontSizeSp: Float) {
        val textId = _selectedTextId.value ?: return
        if (_snapshot.value.isTextTrackLocked()) return
        mutate(pushHistory = false) { s ->
            s.copy(
                textTracks = s.textTracks.map { tx ->
                    if (tx.id == textId) tx.copy(fontName = fontName, fontSizeSp = fontSizeSp.coerceIn(10f, 96f)) else tx
                }
            )
        }
    }

    fun cancelExport() {
        exportManager.cancelExport()
        _exportState.value = ExportUiState.Idle
    }

    fun resetExportState() { _exportState.value = ExportUiState.Idle }

    fun copyExportToDestination(context: Context, sourceUriString: String, destUri: Uri) {
        viewModelScope.launch {
            val uri = runCatching { Uri.parse(sourceUriString) }.getOrNull() ?: return@launch
            VideoExportManager.copyUriToDestination(context, uri, destUri).onSuccess {
                _statusMessage.value = "Saved rendered MP4 copy."
            }
        }
    }

    fun deleteExportRecord(exportId: String) {
        if (exportId.isBlank()) return
        viewModelScope.launch { repository.deleteExportRecord(exportId) }
    }

    private fun mutateClip(clipId: String, updater: (VideoClipSegment) -> VideoClipSegment) {
        val target = _snapshot.value.clips.firstOrNull { it.id == clipId }
        if (target != null && _snapshot.value.isVideoTrackLocked(target.trackIndex)) {
            _statusMessage.value = "V${target.trackIndex + 1} is locked."
            return
        }
        mutate { s ->
            s.copy(clips = s.clips.map { if (it.id == clipId) updater(it) else it })
        }
    }

    private fun mutate(pushHistory: Boolean = true, transform: (TimelineSnapshot) -> TimelineSnapshot) {
        hasModifiedInSession = true
        val current = _snapshot.value
        val rawUpdated = transform(current)
        val updated = if (rawUpdated.clips != current.clips && rawUpdated.ccTracks.any { it.syncedToTimelineEnd }) {
            val newDur = computeTotalVideoDurationMs(rawUpdated.clips).coerceAtLeast(1_000L)
            rawUpdated.copy(
                ccTracks = rawUpdated.ccTracks.map { t ->
                    if (t.syncedToTimelineEnd) t.copy(startMs = 0L, endMs = newDur) else t
                }
            )
        } else {
            rawUpdated
        }
        if (updated != current) {
            if (pushHistory) {
                undoStack.addLast(current)
                if (undoStack.size > 35) undoStack.removeFirst()
                redoStack.clear()
                syncUndoRedoFlags()
            }
            _snapshot.value = updated
            scheduleAutosave()
        }
    }

    private fun syncUndoRedoFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        _autosaveStatus.value = AutosaveStatus.SAVING
        autosaveJob = viewModelScope.launch {
            delay(350L)
            persistSnapshotNow()
        }
    }

    private fun saveProjectImmediately() {
        autosaveJob?.cancel()
        _autosaveStatus.value = AutosaveStatus.SAVING
        viewModelScope.launch {
            persistSnapshotNow()
        }
    }

    private suspend fun persistSnapshotNow() {
        val syncedSnap = _snapshot.value.copy(
            customCanvasWidth = _customCanvasWidth.value,
            customCanvasHeight = _customCanvasHeight.value,
        )
        val state = PersistedProjectState(
            projectId = _activeProjectId.value,
            title = _projectTitle.value,
            aspectPreset = _aspectPreset.value,
            resolutionLabel = _projectResolution.value,
            fps = _projectFps.value,
            canvasFitMode = _canvasFitMode.value,
            playheadMs = _playheadMs.value,
            timelineZoom = _timelineZoom.value,
            customWidth = _customCanvasWidth.value,
            customHeight = _customCanvasHeight.value,
            thumbnailPath = _activeProjectThumbnailPath.value,
            previewQuality = _previewQuality.value,
            snapshot = syncedSnap,
        )
        repository.saveProjectState(state)
        _autosaveStatus.value = AutosaveStatus.SAVED
    }

    // --- LUNA Floating Assistant Real Timeline & Transformer Actions ---

    fun currentAssistantContext(): AssistantTimelineContext {
        val snap = _snapshot.value
        val active = activeClipAtPlayhead()
        val spans = clipSpans()
        val activeSpan = spans.firstOrNull { it.clip.id == active.id }
        val startMs = activeSpan?.startMs ?: active.timelineStartMs
        val endMs = activeSpan?.endMs ?: (startMs + active.timelineDurationMs())
        val realClips = snap.clips.filter { !it.sourceUriString.isNullOrBlank() }
        return AssistantTimelineContext(
            clipCount = snap.clips.size,
            activeClipId = active.id,
            activeClipName = active.displayName,
            activeClipHasMedia = !active.sourceUriString.isNullOrBlank() || realClips.isNotEmpty(),
            activeClipSourceUri = active.effectiveUriString(),
            activeClipWidth = active.width,
            activeClipHeight = active.height,
            activeClipStartMs = startMs,
            activeClipEndMs = endMs,
            totalDurationMs = totalTimelineDurationMs(),
            playheadMs = _playheadMs.value,
            activeClipSpeed = active.speed.effectiveSpeedMultiplier(),
            activeClipIsReversed = active.isReversed,
        )
    }

    fun applyAssistantCatalogEffect(
        shaderKey: String,
        startMs: Long,
        endMs: Long,
        intensity: Float,
        secondaryParam: Float? = null,
    ): String? {
        if (shaderKey == "time_slice") {
            applyNodeTimeslice()
            return null
        }
        val total = totalTimelineDurationMs().coerceAtLeast(1_000L)
        val safeStart = startMs.coerceIn(0L, (total - 300L).coerceAtLeast(0L))
        val safeEnd = endMs.coerceIn(safeStart + 300L, total)
        val clampedIntensity = intensity.coerceIn(0.10f, 1.0f)
        val activeClip = activeClipAtPlayhead()

        if (shaderKey.startsWith(DynamicEffectExtension.EXT_PREFIX)) {
            val ext = LunaDynamicEffectRegistry.findByShaderKey(shaderKey) ?: return null
            val layer = VideoEffectLayer(
                id = UUID.randomUUID().toString(),
                intensity = clampedIntensity,
                startMs = safeStart,
                endMs = safeEnd,
                applyToAllVideos = true,
                name = ext.name,
                shaderKey = ext.shaderKey(),
                isEnabled = true,
                param1 = secondaryParam?.coerceIn(0f, 1f) ?: ext.defaultP1,
                param2 = ext.defaultP2,
                param3 = ext.defaultP3,
                param4 = ext.defaultP4,
                targetClipId = activeClip.id,
            )
            mutate { s -> s.copy(effectLayers = s.effectLayers + layer) }
            ProxyEffectPreviewCache.invalidateClip(activeClip.id)
            _selectedEffectId.value = layer.id
            _statusMessage.value = "LUNA applied ${ext.name} (${(clampedIntensity * 100).toInt()}%)"
            return layer.id
        }

        val spec = LunaEffectsCatalog.byShaderKey(shaderKey) ?: return null
        val layer = spec.createLayer(
            startMs = safeStart,
            endMs = safeEnd,
            applyToAllVideos = true,
            targetClipId = activeClip.id,
        ).copy(
            intensity = clampedIntensity,
            param1 = clampedIntensity,
            param2 = secondaryParam?.coerceIn(0f, 1f) ?: spec.param2Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f,
        )
        mutate { s ->
            val recent = (listOf(spec.shaderKey) + s.effectRecentIds).distinct().take(12)
            s.copy(
                effectLayers = s.effectLayers + layer,
                effectRecentIds = recent,
            )
        }
        ProxyEffectPreviewCache.invalidateClip(activeClip.id)
        _selectedEffectId.value = layer.id
        _statusMessage.value = "LUNA applied ${spec.name} (${(clampedIntensity * 100).toInt()}%)"
        return layer.id
    }

    fun updateAssistantEffectRangeAndParams(
        effectId: String,
        startMs: Long,
        endMs: Long,
        intensity: Float,
        secondaryParam: Float? = null,
        commitHistory: Boolean = false,
    ) {
        val total = totalTimelineDurationMs().coerceAtLeast(1_000L)
        val safeStart = startMs.coerceIn(0L, (total - 300L).coerceAtLeast(0L))
        val safeEnd = endMs.coerceIn(safeStart + 300L, total)
        val clampedIntensity = intensity.coerceIn(0.10f, 1.0f)
        mutate(pushHistory = commitHistory) { s ->
            s.copy(
                effectLayers = s.effectLayers.map { fx ->
                    if (fx.id != effectId) fx
                    else fx.copy(
                        startMs = safeStart,
                        endMs = safeEnd,
                        intensity = clampedIntensity,
                        param1 = clampedIntensity,
                        param2 = secondaryParam?.coerceIn(0f, 1f) ?: fx.param2,
                    )
                }
            )
        }
        ProxyEffectPreviewCache.invalidateAll()
    }

    fun applyAssistantTransition(
        type: TransitionType,
        durationSec: Float,
        splitAtPlayheadIfSingle: Boolean = true,
    ): Boolean {
        val snap = _snapshot.value
        val v1Clips = snap.clips.filter { it.trackIndex == 0 }.sortedBy { it.timelineStartMs }
        val safeDur = durationSec.coerceIn(0.1f, 0.8f)

        if (v1Clips.size >= 2) {
            val active = activeClipAtPlayhead()
            val idx = v1Clips.indexOfFirst { it.id == active.id }.let {
                if (it >= 0 && it < v1Clips.lastIndex) it else 0
            }
            val afterClip = v1Clips[idx]
            updateTransition(
                afterClipId = afterClip.id,
                type = type,
                durationSec = safeDur,
                applyToAll = false,
            )
            _statusMessage.value = "Applied ${type.label} transition (${String.format(java.util.Locale.US, "%.2fs", safeDur)})"
            return true
        }

        if (splitAtPlayheadIfSingle && v1Clips.size == 1) {
            val onlyClip = v1Clips.first()
            val span = clipSpans().firstOrNull { it.clip.id == onlyClip.id } ?: return false
            val clipLen = span.endMs - span.startMs
            if (clipLen < 450L) {
                _statusMessage.value = "Clip too short to split for transition."
                return false
            }
            val midTarget = _playheadMs.value.coerceIn(span.startMs + 220L, span.endMs - 220L)
            _playheadMs.value = midTarget
            splitSelectedOrActiveClip()
            val updatedV1 = _snapshot.value.clips.filter { it.trackIndex == 0 }.sortedBy { it.timelineStartMs }
            if (updatedV1.size >= 2) {
                val firstId = updatedV1.first().id
                // Keep split + transition under a single clean Undoable step where possible
                mutate(pushHistory = false) { s ->
                    val filtered = s.transitions.filterNot { it.afterClipId == firstId }
                    s.copy(
                        transitions = filtered + TransitionSpec(
                            afterClipId = firstId,
                            type = type,
                            durationSec = safeDur,
                        )
                    )
                }
                _statusMessage.value = "Split clip & applied ${type.label} transition"
                return true
            }
        }
        _statusMessage.value = "Add at least 2 clips or move playhead inside clip for Transition."
        return false
    }

    fun applyAssistantSpeed(
        multiplier: Float,
        velocityPreset: VelocityPreset = VelocityPreset.NONE,
        curvePreset: CurveSpeedPreset = CurveSpeedPreset.CUSTOM,
    ) {
        val target = activeClipAtPlayhead()
        val updatedSpeed = when {
            velocityPreset != VelocityPreset.NONE -> SpeedSettings(
                mode = SpeedMode.VELOCITY,
                velocityPreset = velocityPreset,
                curvePoints = velocityPreset.points,
            )
            curvePreset != CurveSpeedPreset.CUSTOM -> SpeedSettings(
                mode = SpeedMode.CURVE,
                curvePreset = curvePreset,
                curvePoints = curvePreset.points,
                curveBezierSmooth = true,
            )
            else -> SpeedSettings(
                mode = SpeedMode.NORMAL,
                normalSpeed = multiplier.coerceIn(0.1f, 10.0f),
            )
        }
        mutateClip(target.id) { it.copy(speed = updatedSpeed) }
        ProxyEffectPreviewCache.invalidateClip(target.id)
        saveProjectImmediately()
        _statusMessage.value = "Updated clip speed"
    }

    fun applyAssistantCustomAdjust(
        brightnessDelta: Float,
        contrastDelta: Float,
        saturationDelta: Float,
        warmTempDelta: Float,
    ) {
        val target = activeClipAtPlayhead()
        mutateClip(target.id) { clip ->
            val cur = clip.adjust
            clip.copy(
                adjust = cur.copy(
                    brightness = (cur.brightness + brightnessDelta).coerceIn(-50f, 50f),
                    contrast = (cur.contrast + contrastDelta).coerceIn(-50f, 50f),
                    saturation = (cur.saturation + saturationDelta).coerceIn(-50f, 50f),
                    temp = (cur.temp + warmTempDelta).coerceIn(-50f, 50f),
                )
            )
        }
        _statusMessage.value = "Updated clip color adjustments"
    }

    fun applyAssistantZoom(zoomPercent: Float) {
        val target = activeClipAtPlayhead()
        mutateClip(target.id) { clip ->
            clip.copy(transform = clip.transform.copy(zoomPercent = zoomPercent.coerceIn(100f, 300f)))
        }
        _statusMessage.value = "Zoom set to ${zoomPercent.toInt()}%"
    }

    fun upscaleActiveClipWithTransformer(
        context: Context,
        clipId: String?,
        targetResolution: EnhanceResolution,
        sharpnessStrength: Int = 72,
        denoiseStrength: Int = 35,
        onProgress: (Int) -> Unit,
        onComplete: (Result<LunaUpscaleResult>) -> Unit,
    ) {
        val snap = _snapshot.value
        val target = clipId?.let { id -> snap.clips.firstOrNull { it.id == id } } ?: activeClipAtPlayhead()
        val beforeUriStr = target.effectiveUriString()
        if (beforeUriStr.isNullOrBlank()) {
            onComplete(Result.failure(IllegalStateException("Import a video clip before upscaling.")))
            return
        }
        if (snap.isVideoTrackLocked(target.trackIndex)) {
            onComplete(Result.failure(IllegalStateException("V${target.trackIndex + 1} is locked.")))
            return
        }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val srcUri = Uri.parse(beforeUriStr)
                    val info = EnhancerVideoProcessor.probeVideo(context, srcUri)
                    val settings = EnhanceSettings(
                        presetId = "assistant_upscale",
                        denoise = denoiseStrength.coerceIn(0, 100),
                        sharpen = sharpnessStrength.coerceIn(0, 100),
                        colorRestore = 40,
                        motionDeblur = 28,
                        resolution = targetResolution,
                        interpolation = EnhanceInterpolation.ORIGINAL,
                        faceRecovery = false,
                    )
                    val proc = EnhancerVideoProcessor.processWithTransformerBlocking(
                        context = context,
                        projectId = "assist_${target.id.take(8)}",
                        videoSourceUri = srcUri,
                        audioSourceUri = srcUri,
                        originalInfo = info,
                        settings = settings,
                        isCancelled = { false },
                        onProgress = onProgress,
                    ).getOrThrow()

                    val outUri = Uri.fromFile(proc.outputFile)
                    val outInfo = EnhancerVideoProcessor.probeVideo(context, outUri)
                    LunaUpscaleResult(
                        clipId = target.id,
                        clipName = target.displayName,
                        beforeUriString = beforeUriStr,
                        afterUriString = outUri.toString(),
                        inputResolution = proc.inputResolution,
                        outputResolution = proc.outputResolution,
                        targetResolution = targetResolution,
                        durationMs = proc.durationMs.coerceAtLeast(info.durationMs).coerceAtLeast(1_000L),
                    ) to outInfo
                }
            }

            result.fold(
                onSuccess = { (upscaleRes, outInfo) ->
                    var updatedClipRef: VideoClipSegment? = null
                    mutate(pushHistory = true) { s ->
                        s.copy(
                            clips = s.clips.map { c ->
                                if (c.id != target.id) c
                                else {
                                    val newDur = outInfo.durationMs.takeIf { it > 200L } ?: c.sourceDurationMs
                                    val clampedTrimStart = c.trimStartMs.coerceIn(0L, (newDur - 200L).coerceAtLeast(0L))
                                    val clampedTrimEnd = if (c.trimEndMs in (clampedTrimStart + 200L)..newDur) {
                                        c.trimEndMs
                                    } else {
                                        newDur
                                    }
                                    c.copy(
                                        sourceUriString = upscaleRes.afterUriString,
                                        isReversed = false,
                                        reversedUriString = null,
                                        width = outInfo.width,
                                        height = outInfo.height,
                                        sourceDurationMs = newDur,
                                        trimStartMs = clampedTrimStart,
                                        trimEndMs = clampedTrimEnd,
                                    ).also { updatedClipRef = it }
                                }
                            }
                        )
                    }
                    ProxyEffectPreviewCache.invalidateClip(target.id)
                    updatedClipRef?.let { updated ->
                        refreshClipThumbnailsAsync(context, updated)
                        if (updated.trackIndex == 0 && _selectedVideo.value != null) {
                            _selectedVideo.value = _selectedVideo.value?.copy(
                                uri = Uri.parse(upscaleRes.afterUriString),
                                width = outInfo.width,
                                height = outInfo.height,
                            )
                        }
                    }
                    _statusMessage.value = "Upscaled to ${upscaleRes.outputResolution} (${targetResolution.shortLabel})"
                    saveProjectImmediately()
                    onComplete(Result.success(upscaleRes))
                },
                onFailure = { err ->
                    _statusMessage.value = "Upscale failed: ${err.localizedMessage}"
                    onComplete(Result.failure(err))
                },
            )
        }
    }

    fun applyFfxPreset(
        preset: com.example.domain.ffx.FfxPreset,
        applyToAllClips: Boolean = false,
    ) {
        val snap = _snapshot.value
        val targetId = activeClipAtPlayhead().id
        val updatedClips = snap.clips.map { clip ->
            if (applyToAllClips || clip.id == targetId) {
                com.example.domain.ffx.FfxApplier.applyToClip(clip, preset)
            } else {
                clip
            }
        }
        mutate(pushHistory = true) { s -> s.copy(clips = updatedClips) }
        if (applyToAllClips) {
            updatedClips.forEach { ProxyEffectPreviewCache.invalidateClip(it.id) }
        } else {
            ProxyEffectPreviewCache.invalidateClip(targetId)
        }
        _statusMessage.value = if (applyToAllClips) {
            "Applied FFX '${preset.name}' to all clips"
        } else {
            "Applied FFX '${preset.name}' (${preset.type.badge})"
        }
        saveProjectImmediately()
    }

    fun updateActiveClipFfxPreset(preset: com.example.domain.ffx.FfxPreset) {
        val targetId = activeClipAtPlayhead().id
        mutate(pushHistory = false) { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    if (clip.id == targetId) {
                        com.example.domain.ffx.FfxApplier.applyToClip(clip, preset)
                    } else {
                        clip
                    }
                }
            )
        }
        ProxyEffectPreviewCache.invalidateClip(targetId)
    }

    fun removeFfxFromActiveClip() {
        val targetId = activeClipAtPlayhead().id
        mutate(pushHistory = true) { s ->
            s.copy(
                clips = s.clips.map { clip ->
                    if (clip.id == targetId) com.example.domain.ffx.FfxApplier.removeFromClip(clip) else clip
                }
            )
        }
        ProxyEffectPreviewCache.invalidateClip(targetId)
        _statusMessage.value = "Removed FFX preset from clip"
        saveProjectImmediately()
    }

    companion object {
        private const val TAG = "StudioViewModel"

        fun resetClipTransformAndKeyframes(clip: VideoClipSegment): VideoClipSegment =
            clip.copy(
                transform = TransformSettings(),
                keyframes = emptyList(),
            )

        fun isPlayheadInsideRange(playheadMs: Long, startMs: Long, endMs: Long): Boolean =
            playheadMs in startMs..endMs

        fun canSplitAtPlayhead(
            playheadMs: Long,
            startMs: Long,
            endMs: Long,
            minPartMs: Long = 200L,
        ): Boolean = playheadMs >= startMs + minPartMs && playheadMs <= endMs - minPartMs

        fun formatSplitTimeMs(ms: Long): String {
            val totalSec = (ms.coerceAtLeast(0L) / 1000L)
            return String.format(java.util.Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)
        }
    }
}
