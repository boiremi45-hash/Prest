package com.example.ui.studio

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.AdjustSettings
import com.example.data.model.AnimationSettings
import com.example.data.model.AspectPreset
import com.example.data.model.AudioTrackItem
import com.example.data.model.CanvasFitMode
import com.example.data.model.CapCutEffectType
import com.example.data.model.CatalogEffectSpec
import com.example.data.model.CcPreset
import com.example.data.model.ClipTimelineSpan
import com.example.data.model.CropSettings
import com.example.data.model.EasingGraph
import com.example.data.model.EditorLayoutMode
import com.example.data.model.ExportRecord
import com.example.data.model.KeyframeEvaluator
import com.example.data.model.MaskSettings
import com.example.data.model.MotionBlurSettings
import com.example.data.model.OverlayTrackItem
import com.example.data.model.PreviewQuality
import com.example.data.model.RigBone
import com.example.data.model.SmoothReverseConfig
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.StabilizeMode
import com.example.data.model.TextKeyframeEvaluator
import com.example.data.model.TextTrackItem
import com.example.data.model.TimelineSnapshot
import com.example.data.model.TimesliceSettings
import com.example.data.model.TransformSettings
import com.example.data.model.TransitionType
import com.example.data.model.VideoClipSegment
import com.example.data.model.VolumeKeyframeEvaluator
import com.example.data.model.computeTrackSpans
import com.example.data.model.findActiveSpanIndex
import com.example.data.model.findPreviewSpanIndex
import com.example.data.model.isTimelineItemActiveAt
import com.example.domain.video.ExportConfig
import com.example.domain.video.ExportUiState
import com.example.domain.video.LunaShaderParams
import com.example.domain.video.TimesliceCompositor
import com.example.domain.video.TimeslicePreviewFramePool
import com.example.domain.video.UiState
import com.example.domain.video.VideoEffectsEngine
import com.example.domain.video.VideoMetadata
import com.example.ui.components.CcTrackInspectorDialog
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.lunaFontFamilyFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private sealed interface PreviewHitTarget {
    data class Text(val id: String) : PreviewHitTarget
    data class Overlay(val id: String) : PreviewHitTarget
    data class Video(val clipId: String) : PreviewHitTarget
}

@OptIn(UnstableApi::class)
@Composable
fun StudioScreen(
    snapshot: TimelineSnapshot,
    spans: List<ClipTimelineSpan>,
    aspectPreset: AspectPreset,
    projectResolution: String,
    projectFps: Int,
    canvasFitMode: CanvasFitMode,
    selectedVideo: VideoMetadata?,
    filmstrip: List<ImageBitmap>,
    clipThumbnails: Map<String, List<ImageBitmap>>,
    autosaveStatus: AutosaveStatus,
    reverseProgress: ReverseProgressState?,
    selectedClipId: String?,
    selectedOverlayId: String?,
    selectedEffectId: String?,
    selectedTextId: String?,
    selectedAudioId: String?,
    keyframeModeEnabled: Boolean,
    selectedKeyframeId: String?,
    selectedVolumeKeyframeId: String?,
    playheadMs: Long,
    totalDurationMs: Long,
    timelineZoom: Float,
    canUndo: Boolean,
    canRedo: Boolean,
    bypassEffects: Boolean,
    presetsState: UiState<List<CcPreset>>,
    exportState: ExportUiState,
    onNavigateBackHome: () -> Unit,
    onPickVideo: () -> Unit,
    onAppendVideoClip: () -> Unit,
    onAppendVideoClipToTrack: (Int) -> Unit,
    onReplaceClipVideo: () -> Unit,
    onPickOverlayMedia: () -> Unit,
    onPickAudioFile: () -> Unit,
    onPickAudioToSlot: (Int) -> Unit,
    onImportCc: () -> Unit,
    onSelectClip: (String?) -> Unit,
    onSelectOverlay: (String?) -> Unit,
    onSelectEffectLayer: (String?) -> Unit,
    onSelectText: (String?) -> Unit,
    onSelectAudio: (String?) -> Unit,
    onSelectClipKeyframe: (String, String) -> Unit,
    onSelectTextKeyframe: (String, String) -> Unit,
    onSelectClipVolumeKeyframe: (String, String) -> Unit,
    onSelectAudioVolumeKeyframe: (String, String) -> Unit,
    onClearAllSelections: () -> Unit,
    onCommitHistory: () -> Unit,
    onUpdatePlayhead: (Long) -> Unit,
    onUpdateZoom: (Float) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSplitClip: () -> Unit,
    onMoveClip: (String, Long) -> Unit,
    onMoveClipToTrack: (String, Int) -> Unit,
    onMoveOverlay: (String, Long) -> Unit,
    onMoveEffect: (String, Long) -> Unit,
    onMoveText: (String, Long) -> Unit,
    onMoveAudio: (String, Long) -> Unit,
    onMoveAudioToSlot: (String, Int) -> Unit,
    onTrimClipEdge: (String, Boolean, Long) -> Unit,
    onTrimOverlayEdge: (String, Boolean, Long) -> Unit,
    onTrimEffectEdge: (String, Boolean, Long) -> Unit,
    onTrimTextEdge: (String, Boolean, Long) -> Unit,
    onTrimAudioEdge: (String, Boolean, Long) -> Unit,
    onAddVideoTrack: () -> Unit,
    onToggleTrackHidden: (String) -> Unit,
    onToggleTrackLocked: (String) -> Unit,
    onToggleTrackMuted: (String) -> Unit,
    onResizeTrackHeight: (String, Float) -> Unit,
    onDuplicateClip: () -> Unit,
    onDeleteClip: () -> Unit,
    onFreezeClip: () -> Unit,
    onReverseClip: () -> Unit,
    onReverseMultipleClips: (List<String>, Boolean, Boolean) -> Unit,
    onSmoothAutoReverse: () -> Unit,
    onUpdateSmoothReverseConfig: (String, SmoothReverseConfig) -> Unit,
    onResetClipAll: () -> Unit,
    onMoveClipToOverlay: () -> Unit,
    onToggleMuteClip: (String) -> Unit,
    onToggleBeat: () -> Unit,
    onUpdateVolume: (Int, Boolean, Boolean) -> Unit,
    onAddClipVolumeKeyframe: () -> Unit,
    onDeleteClipVolumeKeyframe: () -> Unit,
    onDeleteAllClipVolumeKeyframes: () -> Unit,
    onUpdateSpeed: (SpeedSettings) -> Unit,
    onUpdateOpacity: (Float) -> Unit,
    onUpdateTransform: (TransformSettings) -> Unit,
    onFillCanvas: () -> Unit,
    onResetTransform: () -> Unit,
    onApplyPreviewVideoGesture: (Float, Float, Float, Float) -> Unit,
    onUpdateCrop: (CropSettings) -> Unit,
    onUpdateMask: (MaskSettings) -> Unit,
    onUpdateMotionBlur: (MotionBlurSettings) -> Unit,
    onUpdateStabilize: (StabilizeMode) -> Unit,
    onUpdateAnimation: (AnimationSettings) -> Unit,
    onToggleKeyframeMode: () -> Unit,
    onAddTransformKeyframe: () -> Unit,
    onDeleteTransformKeyframe: () -> Unit,
    onDeleteAllTransformKeyframes: () -> Unit,
    onToggleKeyframe: () -> Unit,
    onSetSegmentGraph: (String, EasingGraph) -> Unit,
    onApplyEffect: (CapCutEffectType, Float) -> Unit,
    onSplitEffect: (String) -> Unit,
    onDuplicateEffect: (String) -> Unit,
    onSetEffectObjectTarget: (String, Boolean) -> Unit,
    onDeleteEffect: (String) -> Unit,
    onApplyCapCutTimeslice: () -> Unit,
    onApplyNodeTimeslice: () -> Unit,
    onUpdateTimeslice: (TimesliceSettings, Boolean) -> Unit,
    onToggleTimeslicePreview: () -> Unit,
    onRemoveTimeslice: () -> Unit,
    onSaveTimeslicePreset: () -> Unit,
    onUpdateTransition: (String, TransitionType, Float, Boolean) -> Unit,
    onUpdateAdjust: (AdjustSettings) -> Unit,
    onAutoAdjust: () -> Unit,
    onResetAdjust: () -> Unit,
    onSelectPreset: (CcPreset) -> Unit,
    onChangeFilterIntensity: (Float) -> Unit,
    onUpdateOverlay: (OverlayTrackItem) -> Unit,
    onSplitOverlay: (String) -> Unit,
    onDuplicateOverlay: (String) -> Unit,
    onDeleteOverlay: (String) -> Unit,
    onAddTextOrCaption: (String, Boolean) -> Unit,
    onUpdateTextTrack: (TextTrackItem) -> Unit,
    onUpdateTextTransform: (Float, Float, Float, Float, Float, Boolean) -> Unit,
    onSplitText: (String) -> Unit,
    onGenerateAutoCaptions: () -> Unit,
    onDeleteText: (String) -> Unit,
    onUpdateAudioVolume: (String, Int, Boolean) -> Unit,
    onAddAudioVolumeKeyframe: (String) -> Unit,
    onDeleteAudioVolumeKeyframe: (String) -> Unit,
    onDeleteAllAudioVolumeKeyframes: (String) -> Unit,
    onSplitAudio: (String) -> Unit,
    onDuplicateAudio: (String) -> Unit,
    onDeleteAudio: (String) -> Unit,
    onToggleEndingCard: () -> Unit,
    onSelectAspect: (AspectPreset) -> Unit,
    onSelectBg: (Long) -> Unit,
    onCycleCanvasFit: () -> Unit,
    onToggleBypass: () -> Unit,
    onStartExport: (ExportConfig) -> Unit,
    onCancelExport: () -> Unit,
    onResetExportState: () -> Unit,
    onSaveCopyAs: (ExportRecord) -> Unit,
    onShowToast: (String) -> Unit = {},
    customCanvasWidth: Int = 1080,
    customCanvasHeight: Int = 1920,
    layoutGlitchNonce: Int = 0,
    selectedBoneId: String? = null,
    isDrawingBoneMode: Boolean = false,
    previewCatalogEffect: CatalogEffectSpec? = null,
    onSwitchEditorLayout: (EditorLayoutMode, Float) -> Unit = { _, _ -> },
    onToggleDrawBonesMode: () -> Unit = {},
    onAddBoneAtPreview: (Float, Float) -> Unit = { _, _ -> },
    onCreateRootBone: () -> Unit = {},
    onCreateChildBone: () -> Unit = {},
    onSelectBone: (String?) -> Unit = {},
    onUpdateBone: (RigBone, Boolean) -> Unit = { _, _ -> },
    onDeleteBone: (String) -> Unit = {},
    onAttachBoneToSelected: (String, String?) -> Unit = { _, _ -> },
    onPreviewCatalogEffect: (CatalogEffectSpec?) -> Unit = {},
    onAddEffectFromCatalog: (CatalogEffectSpec) -> Unit = {},
    onApplyOrUpdateCutCatalogEffect: (CatalogEffectSpec) -> Unit = {},
    onToggleEffectEnabled: (String) -> Unit = {},
    onMoveEffectOrder: (String, Int) -> Unit = { _, _ -> },
    onUpdateEffectParams: (String, Float, Float, Float, Float, Float, Boolean) -> Unit = { _, _, _, _, _, _, _ -> },
    onResetEffectParams: (String) -> Unit = {},
    onToggleEffectFavorite: (String) -> Unit = {},
    onSetFitPresetToClip: (Boolean) -> Unit = {},
    onApplyPresetWithFit: (CcPreset) -> Unit = {},
    onTogglePresetFavorite: (CcPreset) -> Unit = {},
    onSetPresetFolder: (CcPreset, String) -> Unit = { _, _ -> },
    onImportMultiplePresets: () -> Unit = {},
    onToggleCcEnabled: () -> Unit = {},
    onUpdateClipCcLive: (CcPreset, Float, Boolean) -> Unit = { _, _, _ -> },
    onSaveClipCc: (String, String, Boolean, CcPreset?, Float?) -> Unit = { _, _, _, _, _ -> },
    onRemoveClipCc: () -> Unit = {},
    onRenameCc: (CcPreset, String) -> Unit = { _, _ -> },
    onDuplicateCc: (CcPreset) -> Unit = {},
    onShareCcXml: (CcPreset) -> Unit = {},
    onDeleteCc: (String) -> Unit = {},
    onApplyCompositionSettings: (AspectPreset, Int, Int, String, Int, Long) -> Unit = { _, _, _, _, _, _ -> },
    onFlipSelectedHorizontal: () -> Unit = {},
    onFlipSelectedVertical: () -> Unit = {},
    onApplyCanvasFitToSelected: (CanvasFitMode) -> Unit = {},
    onToggleClippingMaskSelected: () -> Unit = {},
    onToggleMagneticSnapping: () -> Unit = {},
    onPreRenderPreview: () -> Unit = {},
    onShareProjectZip: () -> Unit = {},
    onUpdateSelectedClipProProps: (Boolean, (VideoClipSegment) -> VideoClipSegment) -> Unit = { _, _ -> },
    previewQuality: PreviewQuality = PreviewQuality.AUTO,
    autoDroppedTo360p: Boolean = false,
    cachedProxyUris: Map<String, String> = emptyMap(),
    isProxyCaching: Boolean = false,
    onChangePreviewQuality: (PreviewQuality) -> Unit = {},
    onReportPreviewFrameDrop: () -> Unit = {},
    onRecoverPreviewQuality: () -> Unit = {},
    onScheduleProxyCacheRefresh: () -> Unit = {},
    selectedCcTrackId: String? = null,
    onSelectCcTrack: (String?) -> Unit = {},
    onToggleCcTrackEnabled: (String) -> Unit = {},
    onToggleCcLayerEnabled: (String, String) -> Unit = { _, _ -> },
    onUpdateCcTrackIntensity: (String, Float, Boolean) -> Unit = { _, _, _ -> },
    onMoveCcTrack: (String, Long) -> Unit = { _, _ -> },
    onTrimCcTrackEdge: (String, Boolean, Long) -> Unit = { _, _, _ -> },
    onDeleteCcTrack: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.toFloat()
    val presetsList = (presetsState as? UiState.Success)?.data.orEmpty()

    val videoTrackCount = snapshot.effectiveVideoTrackCount()
    val trackConfigs = remember(snapshot.trackConfigs, videoTrackCount) { snapshot.normalizedTrackConfigs() }
    val v1Spans = remember(snapshot.clips) { computeTrackSpans(snapshot.clips, 0) }
    val playingSpanIdx = findPreviewSpanIndex(v1Spans, playheadMs)
    val v1ActiveAtPlayhead = playingSpanIdx >= 0 && selectedVideo != null && !snapshot.isVideoTrackHidden(0)
    val previewSpan = if (playingSpanIdx >= 0) v1Spans[playingSpanIdx] else v1Spans.firstOrNull()

    // Upper visible tracks active at playhead (V2, V3, ...), rendered in ascending Z-order above V1
    val upperTrackIndicesWithMedia = remember(snapshot.clips, videoTrackCount) {
        (1 until videoTrackCount).filter { tidx ->
            snapshot.clips.any { it.trackIndex == tidx && !it.sourceUriString.isNullOrBlank() }
        }
    }
    val upperActiveSpansAtPlayhead = remember(snapshot.clips, videoTrackCount, trackConfigs, playheadMs) {
        (1 until videoTrackCount).mapNotNull { tidx ->
            if (snapshot.isVideoTrackHidden(tidx)) null
            else {
                val tsp = computeTrackSpans(snapshot.clips, tidx)
                val idx = findActiveSpanIndex(tsp, playheadMs)
                if (idx >= 0) tsp[idx] else null
            }
        }
    }
    val hasAnyVideoMedia = selectedVideo != null || snapshot.clips.any { !it.sourceUriString.isNullOrBlank() }

    val toolbarSpan = (selectedClipId?.let { id -> spans.firstOrNull { it.clip.id == id } }
        ?: upperActiveSpansAtPlayhead.lastOrNull()
        ?: previewSpan
        ?: spans.first())
    val activeClip: VideoClipSegment = toolbarSpan.clip
    val previewClip: VideoClipSegment = previewSpan?.clip ?: activeClip
    val localPlayheadMs = (playheadMs - toolbarSpan.startMs).coerceIn(0L, activeClip.timelineDurationMs())
    val previewLocalMs = (playheadMs - (previewSpan?.startMs ?: 0L)).coerceIn(0L, previewClip.timelineDurationMs())
    val previewEvalTransform = remember(
        previewClip.id,
        previewClip.keyframes,
        previewClip.transform,
        previewClip.opacity,
        previewClip.adjust,
        previewLocalMs,
        snapshot.filterIntensity,
    ) {
        KeyframeEvaluator.evaluate(
            keyframes = previewClip.keyframes,
            localTimeMs = previewLocalMs,
            baseTransform = previewClip.transform,
            baseOpacity = previewClip.opacity,
            baseAdjust = previewClip.adjust,
            baseFilterIntensity = snapshot.filterIntensity,
        )
    }

    val selectedTextTrack = remember(snapshot.textTracks, selectedTextId) {
        snapshot.textTracks.firstOrNull { it.id == selectedTextId }
    }
    val selectedTextLocalMs = selectedTextTrack?.let {
        (playheadMs - it.startMs).coerceIn(0L, (it.endMs - it.startMs).coerceAtLeast(1L))
    } ?: 0L

    val isPlayheadOnSelectedTarget = remember(playheadMs, toolbarSpan, selectedTextTrack) {
        if (selectedTextTrack != null) {
            playheadMs in selectedTextTrack.startMs..selectedTextTrack.endMs
        } else {
            playheadMs in toolbarSpan.startMs..toolbarSpan.endMs
        }
    }

    val isOnKeyframe = remember(activeClip.keyframes, localPlayheadMs, selectedTextTrack, selectedTextLocalMs, selectedKeyframeId, isPlayheadOnSelectedTarget) {
        if (!isPlayheadOnSelectedTarget) {
            false
        } else if (selectedTextTrack != null) {
            selectedTextTrack.keyframes.any { it.id == selectedKeyframeId || abs(it.timeMs - selectedTextLocalMs) < 140L }
        } else {
            activeClip.keyframes.any { it.id == selectedKeyframeId || abs(it.timeMs - localPlayheadMs) < 140L }
        }
    }
    val betweenKeyframesSeg: Pair<String, EasingGraph>? = remember(
        activeClip.keyframes,
        localPlayheadMs,
        selectedTextTrack,
        selectedTextLocalMs,
    ) {
        if (selectedTextTrack != null) {
            TextKeyframeEvaluator.surroundingSegment(selectedTextTrack.keyframes, selectedTextLocalMs)
                ?.first?.let { it.id to it.easingToNext }
        } else {
            KeyframeEvaluator.surroundingSegment(activeClip.keyframes, localPlayheadMs)
                ?.first?.let { it.id to it.easingToNext }
        }
    }

    var activeSheet by remember { mutableStateOf(ActiveEditorSheet.NONE) }
    var editingTransitionAfterId by remember { mutableStateOf<String?>(null) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showLayoutSwitcher by remember { mutableStateOf(false) }
    var showThreeDotMenu by remember { mutableStateOf(false) }
    var showCompositionSettings by remember { mutableStateOf(false) }
    var showPreviewQualityMenu by remember { mutableStateOf(false) }
    var inspectedCcTrackId by remember { mutableStateOf<String?>(null) }
    var selectedNodeKey by remember { mutableStateOf("video") }
    var isPlaying by remember { mutableStateOf(false) }
    var capcutLoopWindowMs by remember { mutableStateOf<LongRange?>(null) }
    var seekSettlingUntilNs by remember { mutableLongStateOf(0L) }
    var lastDirectSeekedMs by remember { mutableLongStateOf(Long.MIN_VALUE) }

    val (proxyHeight, proxyFps) = remember(previewQuality, autoDroppedTo360p) {
        previewQuality.effectiveProxySpec(autoDroppedTo360p)
    }

    LaunchedEffect(activeSheet, activeClip.id, activeClip.timeslice.enabled, activeClip.timeslice.mode) {
        if (activeSheet != ActiveEditorSheet.TIMESLICE || !activeClip.timeslice.isCapCutModeActive()) {
            capcutLoopWindowMs = null
        }
    }

    LaunchedEffect(snapshot, selectedVideo?.uri, bypassEffects, proxyHeight, proxyFps) {
        if (hasAnyVideoMedia) {
            onScheduleProxyCacheRefresh()
        }
    }

    val latestPlayheadMs by rememberUpdatedState(playheadMs)
    val latestV1Spans by rememberUpdatedState(v1Spans)
    val latestTotalDurationMs by rememberUpdatedState(totalDurationMs)
    val latestOnUpdatePlayhead by rememberUpdatedState(onUpdatePlayhead)
    val latestCapcutLoopWindowMs by rememberUpdatedState(capcutLoopWindowMs)
    val latestOnReportFrameDrop by rememberUpdatedState(onReportPreviewFrameDrop)
    val latestOnRecoverPreviewQuality by rememberUpdatedState(onRecoverPreviewQuality)
    val latestAutoDroppedTo360p by rememberUpdatedState(autoDroppedTo360p)
    val latestPreviewQuality by rememberUpdatedState(previewQuality)

    val hasAnySelection = selectedClipId != null ||
        selectedOverlayId != null ||
        selectedEffectId != null ||
        selectedTextId != null ||
        selectedAudioId != null ||
        selectedCcTrackId != null
    BackHandler(enabled = inspectedCcTrackId != null || showLayoutSwitcher || showThreeDotMenu || showCompositionSettings || activeSheet != ActiveEditorSheet.NONE || hasAnySelection) {
        when {
            inspectedCcTrackId != null -> inspectedCcTrackId = null
            showCompositionSettings -> showCompositionSettings = false
            showThreeDotMenu -> showThreeDotMenu = false
            showLayoutSwitcher -> showLayoutSwitcher = false
            activeSheet != ActiveEditorSheet.NONE -> {
                onPreviewCatalogEffect(null)
                activeSheet = ActiveEditorSheet.NONE
            }
            else -> onClearAllSelections()
        }
    }

    // Compute cumulative ExoPlayer media offset so split/moved V1 clips align GL effect timestamps
    val exoCumulativeStarts = remember(v1Spans) {
        var acc = 0L
        v1Spans.map { sp ->
            val out = acc
            acc += (sp.endMs - sp.startMs).coerceAtLeast(0L)
            out
        }
    }
    val activeSpanIdxForShader = playingSpanIdx.coerceIn(0, v1Spans.lastIndex.coerceAtLeast(0))
    val currentTimelineOffsetMs = if (v1Spans.isNotEmpty()) {
        v1Spans[activeSpanIdxForShader].startMs - exoCumulativeStarts.getOrElse(activeSpanIdxForShader) { 0L }
    } else 0L

    // Respect Preview ON/OFF toggle for CapCut Timeslice (kept in snapshot for Export, hidden in Preview when OFF)
    val hiddenCapCutEffectIds = remember(snapshot.clips) {
        snapshot.clips.filter { it.timeslice.isCapCutModeActive() && !it.timeslice.previewEnabled }
            .mapNotNull { it.timeslice.capcutEffectLayerId }.toSet()
    }
    val hiddenCapCutTransitionClipIds = remember(snapshot.clips) {
        snapshot.clips.filter { it.timeslice.isCapCutModeActive() && !it.timeslice.previewEnabled }
            .mapNotNull { it.timeslice.capcutTransitionAfterClipId }.toSet()
    }
    val previewEffectLayers = remember(snapshot.effectLayers, hiddenCapCutEffectIds, previewCatalogEffect) {
        val base = if (hiddenCapCutEffectIds.isEmpty()) snapshot.effectLayers
        else snapshot.effectLayers.filterNot { it.id in hiddenCapCutEffectIds }
        if (previewCatalogEffect != null && previewCatalogEffect.shaderKey != "time_slice") {
            base + previewCatalogEffect.createLayer(0L, totalDurationMs.coerceAtLeast(1_000L), true)
        } else base
    }
    val previewTransitions = remember(snapshot.transitions, hiddenCapCutTransitionClipIds) {
        if (hiddenCapCutTransitionClipIds.isEmpty()) snapshot.transitions
        else snapshot.transitions.filterNot { it.afterClipId in hiddenCapCutTransitionClipIds }
    }

    // Live mutable reference so OpenGL shader uniforms update at 60fps for V1
    val shaderParamsRef = remember { mutableStateOf(LunaShaderParams()) }
    val transitionWindows = remember(v1Spans, previewTransitions) {
        VideoEffectsEngine.buildTransitionWindows(v1Spans, previewTransitions)
    }
    val capcutGhostWindows = remember(snapshot.clips, bypassEffects) {
        if (bypassEffects) emptyList()
        else VideoEffectsEngine.buildCapCutGhostWindows(snapshot.clips, trackIndex = 0, forPreview = true)
    }
    LaunchedEffect(snapshot, previewClip, currentTimelineOffsetMs, bypassEffects, previewEffectLayers, transitionWindows, capcutGhostWindows) {
        val activeCc = snapshot.effectiveCcFor(previewClip) ?: CcPreset()
        val activeCcIntensity = snapshot.effectiveCcIntensityFor(previewClip)
        shaderParamsRef.value = VideoEffectsEngine.makeShaderParams(
            clip = previewClip,
            adjust = previewClip.adjust,
            filterPreset = activeCc,
            filterIntensity = activeCcIntensity,
            effectLayers = previewEffectLayers,
            transitionWindows = transitionWindows,
            capcutGhostWindows = capcutGhostWindows,
            bypass = bypassEffects,
            timelineOffsetMs = currentTimelineOffsetMs,
            ccEnabled = snapshot.ccEnabled,
            ccTracks = snapshot.ccTracks,
        )
    }

    val exoPlayer = remember(context) {
        buildPreviewExoPlayer(context)
    }
    val audioPlayerA1 = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    val audioPlayerA2 = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(exoPlayer, audioPlayerA1, audioPlayerA2) {
        var windowDropStartMs = android.os.SystemClock.elapsedRealtime()
        var windowDrops = 0
        val dropListener = object : AnalyticsListener {
            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                if (!exoPlayer.isPlaying || latestPreviewQuality != PreviewQuality.AUTO) return
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - windowDropStartMs > 2_000L) {
                    windowDropStartMs = now
                    windowDrops = 0
                }
                windowDrops += droppedFrames
                if (windowDrops >= 8) {
                    windowDrops = 0
                    latestOnReportFrameDrop()
                }
            }
        }
        exoPlayer.addAnalyticsListener(dropListener)
        onDispose {
            exoPlayer.removeAnalyticsListener(dropListener)
            exoPlayer.release()
            audioPlayerA1.release()
            audioPlayerA2.release()
        }
    }

    LaunchedEffect(exoPlayer, proxyHeight) {
        (exoPlayer.trackSelector as? DefaultTrackSelector)?.let { ts ->
            val maxW = if (proxyHeight <= 360) 640 else if (proxyHeight <= 540) 960 else 1280
            ts.setParameters(
                ts.buildUponParameters()
                    .setMaxVideoSize(maxW, proxyHeight.coerceAtLeast(360))
                    .build()
            )
        }
    }

    fun seekV1ToTimelineMs(ms: Long) {
        if (selectedVideo == null && !hasAnyVideoMedia) return
        val spanIdx = findPreviewSpanIndex(latestV1Spans, ms)
        if (spanIdx in latestV1Spans.indices) {
            val sp = latestV1Spans[spanIdx]
            val spanDur = (sp.endMs - sp.startMs).coerceAtLeast(1L)
            val maxLocalTimeline = (spanDur - 25L).coerceAtLeast(0L)
            val localTimeline = (ms - sp.startMs).coerceIn(0L, maxLocalTimeline)
            val localMedia = timelineToSourceMediaMs(sp.clip, localTimeline, spanDur)
            lastDirectSeekedMs = ms
            seekSettlingUntilNs = System.nanoTime() + 220_000_000L
            exoPlayer.seekTo(spanIdx, localMedia)
        }
    }

    // Media-only structural key: slider drags NEVER reload ExoPlayer media items!
    val v1MediaKey = remember(selectedVideo?.uri, v1Spans, cachedProxyUris, bypassEffects) {
        val primaryStr = selectedVideo?.uri?.toString().orEmpty()
        v1Spans.map { sp ->
            val c = sp.clip
            val cached = if (!bypassEffects) cachedProxyUris[c.id] else null
            val uriStr = cached ?: c.effectiveUriString() ?: primaryStr
            val s = if (cached != null) 0L else c.effectiveTrimStartMs().coerceAtLeast(0L)
            val e = if (cached != null) c.baseDurationMs() else c.effectiveTrimEndMs().coerceAtLeast(s + 250L)
            "${c.id}|$uriStr|$s|$e|${c.isFrozen}"
        }
    }

    // Bind V1 media items in timeline order (preferring cached 540p/30fps proxy MP4s when ready)
    LaunchedEffect(v1MediaKey) {
        val primaryUri = selectedVideo?.uri ?: return@LaunchedEffect
        val items = v1Spans.map { sp ->
            val clip = sp.clip
            val cachedStr = if (!bypassEffects) cachedProxyUris[clip.id] else null
            if (cachedStr != null) {
                val cu = runCatching { android.net.Uri.parse(cachedStr) }.getOrNull() ?: primaryUri
                MediaItem.Builder().setUri(cu).build()
            } else {
                val u = clip.effectiveUriString()?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() } ?: primaryUri
                val effStart = clip.effectiveTrimStartMs().coerceAtLeast(0L)
                val effEnd = clip.effectiveTrimEndMs().coerceAtLeast(effStart + 250L)
                val effSrcDur = clip.effectiveSourceDurationMs().coerceAtLeast(effEnd)
                val mb = MediaItem.Builder().setUri(u)
                if (effStart > 30L || effEnd < effSrcDur - 30L) {
                    mb.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(effStart)
                            .setEndPositionMs(effEnd)
                            .build()
                    )
                }
                mb.build()
            }
        }
        val wasPlaying = isPlaying
        seekSettlingUntilNs = System.nanoTime() + 260_000_000L
        exoPlayer.setMediaItems(items, false)
        exoPlayer.prepare()
        val curIdx = findPreviewSpanIndex(v1Spans, latestPlayheadMs)
        if (curIdx >= 0 && curIdx < items.size) {
            val sp = v1Spans[curIdx]
            val spanDur = (sp.endMs - sp.startMs).coerceAtLeast(1L)
            val maxLocalTimeline = (spanDur - 25L).coerceAtLeast(0L)
            val localTimeline = (latestPlayheadMs - sp.startMs).coerceIn(0L, maxLocalTimeline)
            val localMedia = timelineToSourceMediaMs(sp.clip, localTimeline, spanDur)
            exoPlayer.seekTo(curIdx, localMedia)
        }
        exoPlayer.playWhenReady = wasPlaying && findActiveSpanIndex(v1Spans, latestPlayheadMs) >= 0
    }

    val isPreviewClipBakedProxy = !bypassEffects && cachedProxyUris.containsKey(previewClip.id)
    val activeChainSignature = remember(previewEffectLayers) {
        previewEffectLayers.filter { it.isEnabled }.joinToString(",") { "${it.id}:${it.resolvedShaderKey()}" }
    }
    // Attach GPU Effects pipeline once per structural chain/LUT/proxy configuration
    LaunchedEffect(
        selectedVideo?.uri,
        previewClip.id,
        isPreviewClipBakedProxy,
        proxyHeight,
        proxyFps,
        bypassEffects,
        snapshot.ccEnabled,
        snapshot.ccTracks,
        activeChainSignature,
        previewCatalogEffect?.shaderKey,
        previewClip.ccPreset,
        previewClip.ccIntensity,
        snapshot.activePreset.id,
        snapshot.activePreset.lutData,
        snapshot.filterIntensity,
        previewClip.adjust.rgbCurves,
        previewClip.adjust.hsl,
        previewClip.adjust.colorWheel,
        previewClip.adjust.highlights,
        previewClip.adjust.shadows,
        previewClip.adjust.whites,
        previewClip.adjust.blacks,
        previewClip.adjust.brilliance,
        previewClip.adjust.fade,
        previewClip.stabilize,
    ) {
        if (selectedVideo == null) return@LaunchedEffect
        val activeCc = snapshot.effectiveCcFor(previewClip) ?: CcPreset()
        val activeCcIntensity = snapshot.effectiveCcIntensityFor(previewClip)
        val fx = VideoEffectsEngine.buildPreviewEffects(
            context = context,
            activeClip = previewClip,
            allClips = snapshot.clips,
            transitions = previewTransitions,
            effectLayers = previewEffectLayers,
            overlays = snapshot.overlays,
            texts = snapshot.textTracks,
            adjust = previewClip.adjust,
            filterPreset = activeCc,
            filterIntensity = activeCcIntensity,
            shaderParamsProvider = { shaderParamsRef.value },
            bypass = bypassEffects || isPreviewClipBakedProxy,
            bones = snapshot.bones,
            targetHeight = proxyHeight,
            targetFps = proxyFps,
            ccTracks = snapshot.ccTracks,
            ccEnabled = snapshot.ccEnabled,
        )
        exoPlayer.setVideoEffects(fx)
        if (!isPlaying) {
            seekV1ToTimelineMs(playheadMs)
        }
    }

    // Immediate V1 frame refresh on clip property or CC track edits when paused
    LaunchedEffect(
        previewClip.id,
        previewClip.adjust,
        previewClip.ccPreset,
        previewClip.ccIntensity,
        snapshot.ccEnabled,
        snapshot.ccTracks,
        snapshot.activePreset,
        snapshot.filterIntensity,
        snapshot.effectLayers,
        previewClip.transform,
        previewClip.mask,
        previewClip.motionBlur,
        previewClip.animation,
        previewClip.opacity,
        previewClip.keyframes,
        previewClip.speed,
        v1Spans,
    ) {
        if (selectedVideo != null && !isPlaying) {
            seekV1ToTimelineMs(latestPlayheadMs)
        }
    }

    // Paused playhead seek sync (skips playback ticks & skips duplicate seeks already issued by scrub/tap)
    LaunchedEffect(if (isPlaying) -1L else playheadMs, isPlaying, v1Spans) {
        if (selectedVideo != null && !isPlaying && playheadMs != lastDirectSeekedMs) {
            seekV1ToTimelineMs(playheadMs)
        }
    }

    // Update live V1 playback speed, audio pitch, track mute, and interpolated clip Volume Keyframes without 60Hz churn
    val v1TrackMuted = snapshot.isVideoTrackMuted(0)
    val hasDynamicV1Audio = (!bypassEffects && previewClip.speed.mode != SpeedMode.NORMAL) ||
        previewClip.volumeKeyframes.isNotEmpty()
    val v1AudioTimeKeyMs = if (hasDynamicV1Audio) (previewLocalMs / 40L) * 40L else 0L
    var lastAppliedV1Speed by remember(exoPlayer) { mutableFloatStateOf(-1f) }
    var lastAppliedV1Pitch by remember(exoPlayer) { mutableFloatStateOf(-1f) }
    var lastAppliedV1Volume by remember(exoPlayer) { mutableFloatStateOf(-1f) }
    LaunchedEffect(
        previewClip.id,
        previewClip.speed,
        previewClip.volumePercent,
        previewClip.volumeKeyframes,
        previewClip.isMuted,
        v1TrackMuted,
        v1AudioTimeKeyMs,
        bypassEffects,
    ) {
        val spanDur = ((previewSpan?.endMs ?: 0L) - (previewSpan?.startMs ?: 0L)).coerceAtLeast(1L)
        val spd = if (bypassEffects) {
            1f
        } else if (previewClip.speed.mode == SpeedMode.NORMAL) {
            previewClip.speed.effectiveSpeedMultiplier().coerceIn(0.1f, 8f)
        } else {
            val tp = (previewLocalMs.toFloat() / spanDur.toFloat()).coerceIn(0f, 1f)
            val sp = previewClip.speed.sourceProgressAtTimelineProgress(tp)
            previewClip.speed.speedAtProgress(sp).coerceIn(0.1f, 8f)
        }
        val pitch = if (!bypassEffects && previewClip.speed.changeAudioPitch) spd.coerceIn(0.4f, 2.5f) else 1f
        if (abs(spd - lastAppliedV1Speed) > 0.01f || abs(pitch - lastAppliedV1Pitch) > 0.01f) {
            lastAppliedV1Speed = spd
            lastAppliedV1Pitch = pitch
            exoPlayer.playbackParameters = PlaybackParameters(spd, pitch)
        }
        val evalVol = VolumeKeyframeEvaluator.evaluate(
            keyframes = previewClip.volumeKeyframes,
            localTimeMs = previewLocalMs,
            baseVolumePercent = previewClip.volumePercent,
        )
        val targetVol = if (previewClip.isMuted || v1TrackMuted) 0f else (evalVol / 100f).coerceIn(0f, 1f)
        if (abs(targetVol - lastAppliedV1Volume) > 0.005f) {
            lastAppliedV1Volume = targetVol
            exoPlayer.volume = targetVol
        }
    }

    // Sync Audio Track 1 (A1) & Audio Track 2 (A2) simultaneously during playback (respecting Hide & Mute per track)
    AudioSlotPreviewSync(
        audioPlayer = audioPlayerA1,
        audioTracks = snapshot.audioTracks,
        slotIndex = 0,
        isTrackMuted = snapshot.isAudioTrackMuted(0) || snapshot.isAudioTrackHidden(0),
        playheadMs = playheadMs,
        isPlaying = isPlaying,
    )
    AudioSlotPreviewSync(
        audioPlayer = audioPlayerA2,
        audioTracks = snapshot.audioTracks,
        slotIndex = 1,
        isTrackMuted = snapshot.isAudioTrackMuted(1) || snapshot.isAudioTrackHidden(1),
        playheadMs = playheadMs,
        isPlaying = isPlaying,
    )

    // Single-Source-of-Truth monotonic playhead clock (zero 00:00->00:01->00:00 bounce, buffering hold, 0.8s loop window & frame-drop monitor)
    LaunchedEffect(isPlaying, hasAnyVideoMedia, capcutLoopWindowMs) {
        if (!isPlaying || !hasAnyVideoMedia) {
            exoPlayer.playWhenReady = false
            exoPlayer.pause()
            return@LaunchedEffect
        }
        if (exoPlayer.playbackState == Player.STATE_IDLE) {
            exoPlayer.prepare()
        }
        val initialTotal = latestTotalDurationMs.coerceAtLeast(1_000L)
        val initialLoop = capcutLoopWindowMs
        var clockMs = if (initialLoop != null) {
            latestPlayheadMs.coerceIn(initialLoop.first, initialLoop.last)
        } else {
            latestPlayheadMs.coerceIn(0L, initialTotal)
        }
        if (initialLoop == null && (clockMs >= initialTotal - 100L || exoPlayer.playbackState == Player.STATE_ENDED)) {
            clockMs = 0L
            latestOnUpdatePlayhead(0L)
            seekV1ToTimelineMs(0L)
        } else if (initialLoop != null && clockMs >= initialLoop.last - 20L) {
            clockMs = initialLoop.first
            latestOnUpdatePlayhead(clockMs)
            seekV1ToTimelineMs(clockMs)
        }
        var lastSpanIdx = findActiveSpanIndex(latestV1Spans, clockMs)
        var prevFrameNanos = 0L
        var stallAccumMs = 0L
        var stallCount = 0
        var healthyAccumMs = 0L

        fun stopAtTotalDuration() {
            exoPlayer.playWhenReady = false
            exoPlayer.pause()
            audioPlayerA1.pause()
            audioPlayerA2.pause()
            exoPlayer.setSeekParameters(SeekParameters.EXACT)
            latestOnUpdatePlayhead(0L)
            seekV1ToTimelineMs(0L)
            isPlaying = false
        }

        while (isPlaying) {
            val frameNanos = withFrameNanos { it }
            val dtMs = if (prevFrameNanos == 0L) 16L else ((frameNanos - prevFrameNanos) / 1_000_000L).coerceIn(1L, 120L)
            prevFrameNanos = frameNanos

            val spList = latestV1Spans
            val durTotal = latestTotalDurationMs.coerceAtLeast(1_000L)
            val loopWin = latestCapcutLoopWindowMs

            // Auto-drop to 360p on sustained stalls, and recover to 540p after 3s of >28fps playback
            if (latestPreviewQuality == PreviewQuality.AUTO && exoPlayer.isPlaying && exoPlayer.playbackState == Player.STATE_READY) {
                if (!latestAutoDroppedTo360p) {
                    healthyAccumMs = 0L
                    stallAccumMs += dtMs
                    if (dtMs > 90L) {
                        stallCount++
                        if (stallCount >= 6) {
                            stallCount = 0
                            stallAccumMs = 0L
                            latestOnReportFrameDrop()
                        }
                    } else if (stallAccumMs > 2_200L) {
                        stallAccumMs = 0L
                        stallCount = 0
                    }
                } else {
                    stallAccumMs = 0L
                    stallCount = 0
                    if (dtMs <= 36L) {
                        healthyAccumMs += dtMs
                        if (healthyAccumMs >= 3_000L) {
                            healthyAccumMs = 0L
                            latestOnRecoverPreviewQuality()
                        }
                    } else if (dtMs > 50L) {
                        healthyAccumMs = 0L
                    }
                }
            }

            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                exoPlayer.prepare()
            }

            val activeIdx = findActiveSpanIndex(spList, clockMs)
            if (activeIdx >= 0) {
                val activeSp = spList[activeIdx]
                val activeSpanDur = (activeSp.endMs - activeSp.startMs).coerceAtLeast(1L)
                if (exoPlayer.currentMediaItemIndex != activeIdx) {
                    val isSmoothGaplessBoundary = activeIdx > 0 &&
                        exoPlayer.currentMediaItemIndex == activeIdx - 1 &&
                        abs(activeSp.startMs - spList[activeIdx - 1].endMs) <= 50L &&
                        (clockMs - activeSp.startMs) < 150L &&
                        exoPlayer.isPlaying
                    if (!isSmoothGaplessBoundary) {
                        val maxLocalTimeline = (activeSpanDur - 25L).coerceAtLeast(0L)
                        val localTimeline = (clockMs - activeSp.startMs).coerceIn(0L, maxLocalTimeline)
                        seekSettlingUntilNs = frameNanos + 200_000_000L
                        exoPlayer.seekTo(activeIdx, timelineToSourceMediaMs(activeSp.clip, localTimeline, activeSpanDur))
                    }
                }
                if (exoPlayer.playbackState == Player.STATE_ENDED && activeIdx == spList.lastIndex && loopWin == null) {
                    stopAtTotalDuration()
                    break
                }
                if (!exoPlayer.isPlaying && exoPlayer.playbackState != Player.STATE_ENDED) {
                    exoPlayer.playWhenReady = true
                    exoPlayer.play()
                }

                val exoIdx = exoPlayer.currentMediaItemIndex.coerceIn(0, spList.lastIndex)
                val exoSp = spList[exoIdx]
                val exoSpanDur = (exoSp.endMs - exoSp.startMs).coerceAtLeast(1L)
                if (!bypassEffects && exoSp.clip.speed.mode != SpeedMode.NORMAL) {
                    val spFrac = (exoPlayer.currentPosition.toFloat() / exoSp.clip.baseDurationMs().coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                    val instSpd = exoSp.clip.speed.speedAtProgress(spFrac).coerceIn(0.1f, 8f)
                    val pitch = if (exoSp.clip.speed.changeAudioPitch) instSpd.coerceIn(0.4f, 2.5f) else 1f
                    exoPlayer.playbackParameters = PlaybackParameters(instSpd, pitch)
                }

                if (exoPlayer.playbackState == Player.STATE_BUFFERING) {
                    // Hold playhead steady while buffering instead of bouncing backward
                    continue
                }

                val isSettling = frameNanos < seekSettlingUntilNs
                if (!isSettling &&
                    lastSpanIdx in spList.indices && exoIdx > lastSpanIdx &&
                    spList[exoIdx].startMs > spList[lastSpanIdx].endMs + 40L &&
                    clockMs < spList[exoIdx].startMs - 40L
                ) {
                    exoPlayer.pause()
                    clockMs = (spList[lastSpanIdx].endMs + dtMs).coerceAtMost(durTotal)
                    lastSpanIdx = -1
                } else {
                    val timelineOffsetInSpan = sourceMediaToTimelineMs(exoSp.clip, exoPlayer.currentPosition, exoSpanDur)
                    val exoTimelinePos = (exoSp.startMs + timelineOffsetInSpan).coerceIn(0L, durTotal)
                    val bogusZeroSnap = clockMs > exoSp.startMs + 220L && exoTimelinePos <= exoSp.startMs + 35L
                    clockMs = if (isSettling || bogusZeroSnap || !exoPlayer.isPlaying) {
                        (clockMs + dtMs).coerceIn(0L, durTotal)
                    } else if (abs(exoTimelinePos - clockMs) <= 280L) {
                        maxOf(clockMs, exoTimelinePos).coerceIn(0L, durTotal)
                    } else {
                        // Exo drifted significantly behind monotonic clock: gently realign clock forward
                        (clockMs + dtMs).coerceIn(0L, durTotal)
                    }
                    lastSpanIdx = exoIdx
                }
            } else {
                if (exoPlayer.isPlaying) exoPlayer.pause()
                clockMs = (clockMs + dtMs).coerceIn(0L, durTotal)
                val enteringIdx = findActiveSpanIndex(spList, clockMs)
                if (enteringIdx >= 0) {
                    lastSpanIdx = enteringIdx
                    val entSp = spList[enteringIdx]
                    val entSpanDur = (entSp.endMs - entSp.startMs).coerceAtLeast(1L)
                    seekSettlingUntilNs = frameNanos + 200_000_000L
                    exoPlayer.seekTo(
                        enteringIdx,
                        timelineToSourceMediaMs(entSp.clip, (clockMs - entSp.startMs).coerceAtLeast(0L), entSpanDur),
                    )
                    exoPlayer.play()
                }
            }

            if (loopWin != null && clockMs >= loopWin.last) {
                clockMs = loopWin.first
                latestOnUpdatePlayhead(clockMs)
                seekV1ToTimelineMs(clockMs)
                lastSpanIdx = findActiveSpanIndex(spList, clockMs)
                continue
            }

            val reachedEnd = (exoPlayer.playbackState == Player.STATE_ENDED && clockMs >= durTotal - 100L) ||
                clockMs >= durTotal - 16L
            if (reachedEnd && loopWin == null) {
                stopAtTotalDuration()
                break
            }
            if (clockMs != latestPlayheadMs) {
                latestOnUpdatePlayhead(clockMs)
            }
        }
    }

    // Active Overlays & Texts visible at playheadMs (respecting TEXT track Hide toggle!)
    val activeOverlays = remember(snapshot.overlays, playheadMs) {
        snapshot.overlays.filter { ov ->
            val hasNext = snapshot.overlays.any { o -> o.id != ov.id && abs(o.startMs - ov.endMs) <= 20L }
            isTimelineItemActiveAt(ov.startMs, ov.endMs, playheadMs, hasNext)
        }
    }
    val textTrackHidden = snapshot.isTextTrackHidden()
    val activeTexts = remember(snapshot.textTracks, playheadMs, textTrackHidden) {
        if (textTrackHidden) {
            emptyList()
        } else {
            snapshot.textTracks.filter { tx ->
                val hasNext = snapshot.textTracks.any { o -> o.id != tx.id && abs(o.startMs - tx.endMs) <= 20L }
                isTimelineItemActiveAt(tx.startMs, tx.endMs, playheadMs, hasNext)
            }
        }
    }

    val effectiveStageRatio = remember(aspectPreset, customCanvasWidth, customCanvasHeight) {
        if (aspectPreset == AspectPreset.CUSTOM) {
            (customCanvasWidth.coerceAtLeast(240).toFloat() / customCanvasHeight.coerceAtLeast(240).toFloat())
                .coerceIn(0.35f, 3.0f)
        } else {
            aspectPreset.ratio.coerceIn(0.35f, 3.0f)
        }
    }

    Box(modifier = modifier.fillMaxSize().background(ObsidianBackground)) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground),
    ) {
        // 1. LUNA V3 TOP BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianBackground)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onNavigateBackHome, modifier = Modifier.minimumInteractiveComponentSize()) {
                Icon(Icons.Filled.Close, contentDescription = "Close editor", tint = Color.White)
            }
            IconButton(
                onClick = { activeSheet = ActiveEditorSheet.EFFECTS_BROWSER },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("top_search_effects"),
            ) {
                Icon(Icons.Filled.Search, contentDescription = "Search Effects & Tools", tint = Color.White)
            }
            if (autosaveStatus != AutosaveStatus.IDLE) {
                Surface(
                    color = ObsidianSurfaceContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .border(
                            1.dp,
                            if (autosaveStatus == AutosaveStatus.SAVED) CyberCyan.copy(alpha = 0.45f) else OutlineSubtle,
                            RoundedCornerShape(8.dp),
                        )
                        .testTag("autosave_status_pill"),
                ) {
                    Text(
                        text = if (autosaveStatus == AutosaveStatus.SAVING) "Saving..." else "Autosaved",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (autosaveStatus == AutosaveStatus.SAVED) CyberCyan else TextSecondary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Surface(
                color = ObsidianSurfaceContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .border(1.dp, CyberCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .clickable { showLayoutSwitcher = true }
                    .testTag("layout_switcher_button"),
            ) {
                Text(
                    text = snapshot.editorLayoutMode.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = CyberCyan,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                color = ObsidianSurfaceContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clickable { showCompositionSettings = true },
            ) {
                Text(
                    text = projectResolution,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Button(
                onClick = {
                    if (selectedVideo == null) {
                        onPickVideo()
                    } else {
                        onResetExportState()
                        showExportSheet = true
                    }
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = ObsidianBackground),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(34.dp).testTag("export_video_button"),
            ) {
                Text("Export", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
            }
            IconButton(
                onClick = { showThreeDotMenu = true },
                modifier = Modifier.size(36.dp).testTag("three_dot_menu_button"),
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Studio Menu", tint = Color.White)
            }
        }

        // Main Workspace (supports side-by-side desktop LUNA FX panel on >= 600dp screens)
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {

        // 2. VIDEO PREVIEW STAGE (Overlays & Texts sit ABOVE PlayerView with stationary gesture hit layer -> zero shake!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.46f)
                .background(Color(snapshot.canvasBackgroundArgb)),
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(effectiveStageRatio, matchHeightConstraintsFirst = true)
                    .clipToBounds()
                    .background(Color(snapshot.canvasBackgroundArgb)),
                contentAlignment = Alignment.Center,
            ) {
                val halfW = with(density) { (maxWidth.toPx() * 0.5f).coerceAtLeast(1f) }
                val halfH = with(density) { (maxHeight.toPx() * 0.5f).coerceAtLeast(1f) }

                // A. V1 Base Video Player Layer + Stacked Upper Video Tracks (V2, V3, V4+ rendered ON TOP!)
                if (hasAnyVideoMedia) {
                    val punchFraction = if (previewClip.cutFlashPunchOnStart && previewLocalMs in 0L..55L) {
                        1f - (previewLocalMs / 55f)
                    } else 0f
                    val previewTimesliceActive = !bypassEffects &&
                        !isPreviewClipBakedProxy &&
                        previewClip.timeslice.isNodeModeActive() &&
                        previewClip.timeslice.previewEnabled
                    val timeslicePool = remember { TimeslicePreviewFramePool() }
                    var timesliceCacheTick by remember { mutableIntStateOf(0) }
                    val effClipUri = remember(previewClip.id, previewClip.isReversed, previewClip.reversedUriString, selectedVideo?.uri) {
                        previewClip.effectiveUriString()?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
                            ?: selectedVideo?.uri
                    }
                    val effTrimStart = previewClip.effectiveTrimStartMs()
                    val effTrimEnd = previewClip.effectiveTrimEndMs()
                    val previewSpanDur = ((previewSpan?.endMs ?: 0L) - (previewSpan?.startMs ?: 0L)).coerceAtLeast(1L)
                    val currentSourceTimeMs = effTrimStart + timelineToSourceMediaMs(previewClip, previewLocalMs, previewSpanDur)
                    val warmCenterBucket = if (isPlaying) (currentSourceTimeMs / 650L) * 650L else currentSourceTimeMs
                    LaunchedEffect(
                        previewTimesliceActive,
                        effClipUri,
                        effTrimStart,
                        effTrimEnd,
                        warmCenterBucket,
                        projectFps,
                        previewClip.timeslice.sliceCount,
                        previewClip.timeslice.sliceAngleDeg,
                        previewClip.timeslice.frameInterval,
                        previewClip.timeslice.frameOffset,
                        previewClip.timeslice.sliceFeather,
                        previewClip.timeslice.animate,
                    ) {
                        if (previewTimesliceActive && effClipUri != null) {
                            val cacheKey = "${effClipUri}_${effTrimStart}_${effTrimEnd}"
                            timeslicePool.ensureWindowFrames(
                                context = context,
                                uri = effClipUri,
                                cacheKey = cacheKey,
                                clipStartMs = effTrimStart,
                                clipEndMs = effTrimEnd,
                                centerTimeMs = currentSourceTimeMs,
                                settings = previewClip.timeslice,
                                fps = projectFps.toFloat(),
                                onBatchDecoded = { timesliceCacheTick++ },
                            )
                        }
                    }

                    AndroidView(
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(com.example.R.layout.luna_player_view, null) as PlayerView).apply {
                                useController = false
                                isClickable = false
                                isFocusable = false
                                setKeepContentOnPlayerReset(true)
                                resizeMode = when (canvasFitMode) {
                                    CanvasFitMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    CanvasFitMode.FILL, CanvasFitMode.WIDE_CINEMA -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    CanvasFitMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                }
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                player = exoPlayer
                            }
                        },
                        update = { pv ->
                            pv.resizeMode = when (canvasFitMode) {
                                CanvasFitMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                CanvasFitMode.FILL, CanvasFitMode.WIDE_CINEMA -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                CanvasFitMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (v1ActiveAtPlayhead) previewEvalTransform.opacity.coerceIn(0f, 1f) else 0f)
                            .graphicsLayer {
                                val punchScale = 1f + punchFraction * 0.08f
                                val boneDelta = VideoEffectsEngine.computeBoneTransformForItem(previewClip.id, snapshot.bones)
                                val baseScale = (previewEvalTransform.zoomPercent / 100f).coerceIn(0.10f, 5f) * previewClip.crop.scaleCrop * punchScale
                                val sxRatio = if (previewClip.transform.scaleXLinked) 1f else (previewClip.transform.scaleXPercent / previewClip.transform.zoomPercent.coerceAtLeast(1f))
                                val syRatio = if (previewClip.transform.scaleXLinked) 1f else (previewClip.transform.scaleYPercent / previewClip.transform.zoomPercent.coerceAtLeast(1f))
                                val mirrorSign = if (previewClip.transform.mirrorHorizontal) -1f else 1f
                                val flipVSign = if (previewClip.transform.flipVertical) -1f else 1f
                                transformOrigin = TransformOrigin(previewClip.transform.pivotX.coerceIn(0f, 1f), previewClip.transform.pivotY.coerceIn(0f, 1f))
                                translationX = (previewEvalTransform.posX + boneDelta.offsetX) * halfW
                                translationY = -(previewEvalTransform.posY + boneDelta.offsetY) * halfH
                                scaleX = baseScale * sxRatio * mirrorSign
                                scaleY = baseScale * syRatio * flipVSign
                                rotationZ = previewEvalTransform.rotateDeg + previewClip.crop.rotateDeg + boneDelta.rotationDeg
                            },
                    )
                    if (previewTimesliceActive && v1ActiveAtPlayhead) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(previewEvalTransform.opacity.coerceIn(0f, 1f))
                                .graphicsLayer {
                                    val punchScale = 1f + punchFraction * 0.08f
                                    val boneDelta = VideoEffectsEngine.computeBoneTransformForItem(previewClip.id, snapshot.bones)
                                    val baseScale = (previewEvalTransform.zoomPercent / 100f).coerceIn(0.10f, 5f) * previewClip.crop.scaleCrop * punchScale
                                    val sxRatio = if (previewClip.transform.scaleXLinked) 1f else (previewClip.transform.scaleXPercent / previewClip.transform.zoomPercent.coerceAtLeast(1f))
                                    val syRatio = if (previewClip.transform.scaleXLinked) 1f else (previewClip.transform.scaleYPercent / previewClip.transform.zoomPercent.coerceAtLeast(1f))
                                    val mirrorSign = if (previewClip.transform.mirrorHorizontal) -1f else 1f
                                    val flipVSign = if (previewClip.transform.flipVertical) -1f else 1f
                                    transformOrigin = TransformOrigin(previewClip.transform.pivotX.coerceIn(0f, 1f), previewClip.transform.pivotY.coerceIn(0f, 1f))
                                    translationX = (previewEvalTransform.posX + boneDelta.offsetX) * halfW
                                    translationY = -(previewEvalTransform.posY + boneDelta.offsetY) * halfH
                                    scaleX = baseScale * sxRatio * mirrorSign
                                    scaleY = baseScale * syRatio * flipVSign
                                    rotationZ = previewEvalTransform.rotateDeg + previewClip.crop.rotateDeg + boneDelta.rotationDeg
                                },
                        ) {
                            val tick = timesliceCacheTick
                            val srcMs = currentSourceTimeMs
                            if (tick >= 0) {
                                drawIntoCanvas { canvas ->
                                    TimesliceCompositor.drawTimesliceFrame(
                                        canvas = canvas.nativeCanvas,
                                        width = size.width,
                                        height = size.height,
                                        baseTimeMs = srcMs,
                                        clipStartMs = effTrimStart,
                                        clipEndMs = effTrimEnd,
                                        settings = previewClip.timeslice,
                                        fps = projectFps.toFloat(),
                                        fitMode = canvasFitMode,
                                        frameProvider = { reqMs -> timeslicePool.getNearestBitmap(reqMs) },
                                    )
                                }
                            }
                        }
                    }
                    if (punchFraction > 0.01f && v1ActiveAtPlayhead) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = (punchFraction * 0.72f).coerceIn(0f, 0.75f))),
                        )
                    }

                    // Upper Video Tracks (V2, V3, V4+...) composited in Z-order ON TOP of V1!
                    upperTrackIndicesWithMedia.forEach { trackIdx ->
                        key(trackIdx) {
                            UpperVideoTrackPreviewLayer(
                                trackIndex = trackIdx,
                                snapshot = snapshot,
                                canvasFitMode = canvasFitMode,
                                projectFps = projectFps,
                                proxyHeight = proxyHeight,
                                proxyFps = proxyFps,
                                cachedProxyUris = cachedProxyUris,
                                bypassEffects = bypassEffects,
                                playheadMs = playheadMs,
                                isPlaying = isPlaying,
                                selectedClipId = selectedClipId,
                                halfW = halfW,
                                halfH = halfH,
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(ObsidianSurfaceContainer)
                            .border(1.dp, OutlineSubtle, RoundedCornerShape(16.dp))
                            .clickable(onClick = onPickVideo)
                            .padding(horizontal = 24.dp, vertical = 20.dp)
                            .testTag("pick_video_button"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Filled.VideoLibrary, null, tint = CyberCyan, modifier = Modifier.size(34.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Import Video Clip", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text("Tap to load clip into LUNA Cut timeline", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }

                // B. Active Overlays / Images Layer (rendered ABOVE PlayerView strictly within [startMs, endMs)!)
                activeOverlays.forEach { ov ->
                    key(ov.id) {
                        val frameStep = if (ov.isVideo) ((playheadMs - ov.startMs).coerceAtLeast(0L) / 120L) else 0L
                    val processedBitmap by produceState<ImageBitmap?>(
                        initialValue = null,
                        ov.id,
                        ov.uriString,
                        ov.autoRemoveBg,
                        ov.chromaEnabled,
                        ov.chromaColorArgb,
                        ov.chromaIntensity,
                        ov.chromaShadow,
                        frameStep,
                    ) {
                        val bmp = withContext(Dispatchers.IO) {
                            VideoEffectsEngine.decodeOverlayBitmap(
                                context = context,
                                item = ov.copy(opacity = 1f),
                                timeMs = (playheadMs - ov.startMs).coerceAtLeast(0L),
                            )?.asImageBitmap()
                        }
                        if (bmp != null) value = bmp
                    }
                    val isSel = ov.id == selectedOverlayId
                    val boxSizeDp = (maxWidth * ov.scale.coerceIn(0.18f, 1.8f))
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset {
                                IntOffset((ov.posX * halfW).roundToInt(), (-ov.posY * halfH).roundToInt())
                            }
                            .size(boxSizeDp)
                            .graphicsLayer {
                                rotationZ = ov.rotationDeg
                                alpha = ov.opacity.coerceIn(0.05f, 1f)
                            }
                            .then(
                                if (isSel) {
                                    Modifier.border(2.dp, CyberCyan, RoundedCornerShape(6.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("preview_overlay_${ov.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (processedBitmap != null) {
                            Image(
                                bitmap = processedBitmap!!,
                                contentDescription = ov.displayName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(ObsidianSurfaceContainer.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(ov.displayName, style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                        if (isSel) {
                            Text(
                                text = "Drag • Pinch • Rotate",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = CyberCyan,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .background(ObsidianBackground.copy(alpha = 0.72f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    }
                }

                // C. Active Texts & Captions Layer (strictly visible ONLY between startMs and endMs!)
                activeTexts.forEach { tx ->
                    key(tx.id) {
                        val localTxMs = (playheadMs - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
                        val evalTx = TextKeyframeEvaluator.evaluate(tx.keyframes, localTxMs, tx)
                        val isSel = tx.id == selectedTextId
                        val bgModifier = when {
                            isSel -> Modifier
                                .border(1.5.dp, Color.White, RoundedCornerShape(6.dp))
                                .background(ObsidianBackground.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                            tx.isCaption -> Modifier.background(ObsidianBackground.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                            else -> Modifier
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .offset {
                                    IntOffset((evalTx.posX * halfW).roundToInt(), (-evalTx.posY * halfH).roundToInt())
                                }
                                .graphicsLayer {
                                    val s = evalTx.scale.coerceIn(0.35f, 3.5f)
                                    scaleX = s
                                    scaleY = s
                                    rotationZ = evalTx.rotationDeg
                                    alpha = evalTx.opacity.coerceIn(0f, 1f)
                                }
                                .then(bgModifier)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("preview_text_${tx.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tx.text,
                                fontFamily = lunaFontFamilyFor(tx.fontName),
                                fontSize = tx.fontSizeSp.coerceIn(10f, 96f).sp,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (tx.bold) FontWeight.Bold else FontWeight.Normal,
                                ),
                                color = Color(tx.colorArgb),
                            )
                        }
                    }
                }

                // C2. Interactive Bones Rig Overlay when Bones tool or drawing is active
                if (activeSheet == ActiveEditorSheet.BONES || isDrawingBoneMode) {
                    BonesPreviewOverlay(
                        bones = snapshot.bones,
                        selectedBoneId = selectedBoneId,
                        isDrawingBoneMode = isDrawingBoneMode,
                        onTapAddJoint = onAddBoneAtPreview,
                        onSelectBone = { onSelectBone(it) },
                    )
                }

                // D. Stationary Preview Hit-Test + Drag/Pinch/Rotate Layer ABOVE Video Tracks, Overlays & Texts
                val latestActiveTexts by rememberUpdatedState(activeTexts)
                val latestActiveOverlays by rememberUpdatedState(activeOverlays)
                val latestUpperActiveSpans by rememberUpdatedState(upperActiveSpansAtPlayhead)
                val latestSelTextId by rememberUpdatedState(selectedTextId)
                val latestSelOverlayId by rememberUpdatedState(selectedOverlayId)
                val latestSelClipId by rememberUpdatedState(selectedClipId)
                val latestHasAnyVideo by rememberUpdatedState(hasAnyVideoMedia)
                val latestV1HasActiveClip by rememberUpdatedState(v1ActiveAtPlayhead)
                val latestPreviewClip by rememberUpdatedState(previewClip)
                val latestFilterIntensity by rememberUpdatedState(snapshot.filterIntensity)
                val latestPlayheadPos by rememberUpdatedState(playheadMs)
                val latestOnUpdateTextTransform by rememberUpdatedState(onUpdateTextTransform)
                val latestOnUpdateOverlay by rememberUpdatedState(onUpdateOverlay)
                val latestOnSelectText by rememberUpdatedState(onSelectText)
                val latestOnSelectOverlay by rememberUpdatedState(onSelectOverlay)
                val latestOnSelectClip by rememberUpdatedState(onSelectClip)
                val latestOnApplyPreviewVideoGesture by rememberUpdatedState(onApplyPreviewVideoGesture)
                val latestOnCommit by rememberUpdatedState(onCommitHistory)

                if (latestHasAnyVideo || latestActiveTexts.isNotEmpty() || latestActiveOverlays.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(halfW, halfH) {
                                val hitPadPx = with(density) { 26.dp.toPx() }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val pt = down.position
                                    val curPlayMs = latestPlayheadPos

                                    // Hit-test topmost Texts -> Overlays -> Upper Video Tracks (V(N)..V2) -> V1 Base Video
                                    val textsOrdered = latestActiveTexts.sortedByDescending { it.id == latestSelTextId }
                                    val hitText = textsOrdered.firstOrNull { tx ->
                                        val loc = (curPlayMs - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
                                        val ev = TextKeyframeEvaluator.evaluate(tx.keyframes, loc, tx)
                                        val cx = halfW + ev.posX * halfW
                                        val cy = halfH - ev.posY * halfH
                                        val hw = maxOf(
                                            with(density) { 64.dp.toPx() },
                                            tx.text.length * with(density) { 6.dp.toPx() } * ev.scale,
                                        ) + hitPadPx
                                        val hh = with(density) { 26.dp.toPx() } * ev.scale + hitPadPx
                                        abs(pt.x - cx) <= hw && abs(pt.y - cy) <= hh
                                    }

                                    val hitOverlay = if (hitText == null) {
                                        val ovOrdered = latestActiveOverlays.sortedByDescending { it.id == latestSelOverlayId }
                                        ovOrdered.firstOrNull { ov ->
                                            val cx = halfW + ov.posX * halfW
                                            val cy = halfH - ov.posY * halfH
                                            val halfSide = (halfW * ov.scale.coerceIn(0.2f, 1.8f)) + hitPadPx
                                            abs(pt.x - cx) <= halfSide && abs(pt.y - cy) <= halfSide
                                        }
                                    } else null

                                    val hitUpperVideo = if (hitText == null && hitOverlay == null) {
                                        val orderedUpper = latestUpperActiveSpans
                                            .sortedWith(
                                                compareByDescending<ClipTimelineSpan> { it.clip.id == latestSelClipId }
                                                    .thenByDescending { it.clip.trackIndex }
                                            )
                                        orderedUpper.firstOrNull { sp ->
                                            val clip = sp.clip
                                            val locMs = (curPlayMs - sp.startMs).coerceIn(0L, clip.timelineDurationMs())
                                            val ev = KeyframeEvaluator.evaluate(
                                                clip.keyframes, locMs, clip.transform, clip.opacity, clip.adjust, latestFilterIntensity
                                            )
                                            val cx = halfW + ev.posX * halfW
                                            val cy = halfH - ev.posY * halfH
                                            val s = (ev.zoomPercent / 100f).coerceIn(0.10f, 5f) * clip.crop.scaleCrop
                                            val hw = halfW * s + hitPadPx
                                            val hh = halfH * s + hitPadPx
                                            abs(pt.x - cx) <= hw && abs(pt.y - cy) <= hh
                                        }
                                    } else null

                                    val target: PreviewHitTarget? = when {
                                        hitText != null -> PreviewHitTarget.Text(hitText.id)
                                        hitOverlay != null -> PreviewHitTarget.Overlay(hitOverlay.id)
                                        hitUpperVideo != null -> PreviewHitTarget.Video(hitUpperVideo.clip.id)
                                        latestHasAnyVideo && latestV1HasActiveClip -> PreviewHitTarget.Video(latestPreviewClip.id)
                                        latestUpperActiveSpans.isNotEmpty() -> PreviewHitTarget.Video(latestUpperActiveSpans.last().clip.id)
                                        else -> null
                                    }
                                    if (target == null) return@awaitEachGesture

                                    down.consume()
                                    var moved = false
                                    val initTxEval = hitText?.let { tx ->
                                        val loc = (curPlayMs - tx.startMs).coerceIn(0L, (tx.endMs - tx.startMs).coerceAtLeast(1L))
                                        TextKeyframeEvaluator.evaluate(tx.keyframes, loc, tx)
                                    }
                                    var liveTxPosX = initTxEval?.posX ?: 0f
                                    var liveTxPosY = initTxEval?.posY ?: 0f
                                    var liveTxScale = initTxEval?.scale ?: 1f
                                    var liveTxRot = initTxEval?.rotationDeg ?: 0f
                                    val liveTxOp = initTxEval?.opacity ?: 1f
                                    var liveOverlay = hitOverlay

                                    do {
                                        val event = awaitPointerEvent()
                                        val pan = event.calculatePan()
                                        val zoom = event.calculateZoom()
                                        val rotation = event.calculateRotation()
                                        val pinchActive = event.changes.count { it.pressed } >= 2 &&
                                            event.calculateCentroidSize(useCurrent = false) > 0f

                                        val minPan = if (target is PreviewHitTarget.Video) 0.5f else 0.25f
                                        val hasTransform = abs(pan.x) > minPan || abs(pan.y) > minPan ||
                                            (pinchActive && (abs(zoom - 1f) > 0.002f || (target !is PreviewHitTarget.Video && abs(rotation) > 1.2f)))

                                        if (hasTransform) {
                                            if (!moved) {
                                                moved = true
                                                latestOnCommit()
                                                when (target) {
                                                    is PreviewHitTarget.Text -> latestOnSelectText(target.id)
                                                    is PreviewHitTarget.Overlay -> latestOnSelectOverlay(target.id)
                                                    is PreviewHitTarget.Video -> latestOnSelectClip(target.clipId)
                                                }
                                            }
                                            when (target) {
                                                is PreviewHitTarget.Text -> {
                                                    liveTxPosX = (liveTxPosX + pan.x / halfW).coerceIn(-1.2f, 1.2f)
                                                    liveTxPosY = (liveTxPosY - pan.y / halfH).coerceIn(-1.2f, 1.2f)
                                                    if (pinchActive) {
                                                        liveTxScale = (liveTxScale * zoom).coerceIn(0.35f, 3.5f)
                                                        if (abs(rotation) > 1.2f) liveTxRot += rotation
                                                    }
                                                    latestOnUpdateTextTransform(
                                                        liveTxPosX,
                                                        liveTxPosY,
                                                        liveTxScale * 100f,
                                                        liveTxRot,
                                                        liveTxOp,
                                                        false,
                                                    )
                                                }
                                                is PreviewHitTarget.Overlay -> {
                                                    val cur = liveOverlay ?: break
                                                    val next = cur.copy(
                                                        posX = (cur.posX + pan.x / halfW).coerceIn(-1.2f, 1.2f),
                                                        posY = (cur.posY - pan.y / halfH).coerceIn(-1.2f, 1.2f),
                                                        scale = if (pinchActive) (cur.scale * zoom).coerceIn(0.18f, 3.2f) else cur.scale,
                                                        rotationDeg = if (pinchActive && abs(rotation) > 1.2f) (cur.rotationDeg + rotation) else cur.rotationDeg,
                                                    )
                                                    liveOverlay = next
                                                    latestOnUpdateOverlay(next)
                                                }
                                                is PreviewHitTarget.Video -> {
                                                    latestOnApplyPreviewVideoGesture(
                                                        if (pinchActive) zoom else 1f,
                                                        pan.x / halfW,
                                                        -pan.y / halfH,
                                                        0f,
                                                    )
                                                }
                                            }
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })

                                    if (!moved) {
                                        when (target) {
                                            is PreviewHitTarget.Text -> latestOnSelectText(target.id)
                                            is PreviewHitTarget.Overlay -> latestOnSelectOverlay(target.id)
                                            is PreviewHitTarget.Video -> latestOnSelectClip(target.clipId)
                                        }
                                    }
                                }
                            },
                    )
                }
            }

            // Top-left Preview Quality: Auto / Low / High pill
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .border(1.dp, OutlineSubtle, RoundedCornerShape(8.dp))
                        .clickable { showPreviewQualityMenu = true }
                        .testTag("preview_quality_badge"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val badgeLabel = "Preview: ${proxyHeight}p"
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (autoDroppedTo360p) LunaMint else Color.White,
                        )
                        if (isProxyCaching) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(CyberCyan),
                            )
                        }
                    }
                }
                DropdownMenu(
                    expanded = showPreviewQualityMenu,
                    onDismissRequest = { showPreviewQualityMenu = false },
                    modifier = Modifier.background(ObsidianSurfaceHigh),
                ) {
                    PreviewQuality.entries.forEach { q ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = when (q) {
                                        PreviewQuality.AUTO -> "Auto (540p / 30fps)"
                                        PreviewQuality.LOW -> "Low (360p / 24fps)"
                                        PreviewQuality.HIGH -> "High (720p / 30fps)"
                                    },
                                    color = if (q == previewQuality) CyberCyan else Color.White,
                                )
                            },
                            onClick = {
                                showPreviewQualityMenu = false
                                onChangePreviewQuality(q)
                            },
                            modifier = Modifier.testTag("preview_quality_option_${q.name.lowercase()}"),
                        )
                    }
                }
            }

            // Top-right [CC ON / CC OFF] toggle badge
            Surface(
                color = if (!snapshot.ccEnabled) ObsidianSurfaceHigh else ObsidianSurface.copy(alpha = 0.8f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clickable(onClick = onToggleCcEnabled)
                    .testTag("toggle_bypass_button"),
            ) {
                Text(
                    text = if (snapshot.ccEnabled) "CC ON" else "CC OFF",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (snapshot.ccEnabled) CyberCyan else Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // 3. PLAYBACK & KEYFRAME TRANSPORT ROW
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianBackground)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${formatShortTime(playheadMs)} | ${formatShortTime(totalDurationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )

            Spacer(modifier = Modifier.weight(1f))

            IconButton(
                onClick = {
                    if (!hasAnyVideoMedia) {
                        onPickVideo()
                    } else {
                        if (isPlaying) {
                            capcutLoopWindowMs = null
                            isPlaying = false
                        } else {
                            capcutLoopWindowMs = null
                            if (playheadMs >= totalDurationMs - 100L || exoPlayer.playbackState == Player.STATE_ENDED) {
                                onUpdatePlayhead(0L)
                                seekV1ToTimelineMs(0L)
                            }
                            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                                exoPlayer.prepare()
                            }
                            exoPlayer.playWhenReady = true
                            isPlaying = true
                        }
                    }
                },
                modifier = Modifier.size(36.dp).testTag("play_pause_button"),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            if (betweenKeyframesSeg != null) {
                Surface(
                    color = ObsidianSurfaceContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .border(1.dp, CyberCyan, RoundedCornerShape(8.dp))
                        .clickable { activeSheet = ActiveEditorSheet.GRAPHS }
                        .testTag("keyframe_graphs_button"),
                ) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.GraphicEq, null, tint = CyberCyan, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Graphs", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
            }

            // Diamond Keyframe ◆+ Button
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .alpha(if (isPlayheadOnSelectedTarget) 1f else 0.4f)
                    .clickable {
                        if (isPlayheadOnSelectedTarget) {
                            onToggleKeyframe()
                        } else {
                            onShowToast("Move playhead onto clip first")
                        }
                    }
                    .testTag("keyframe_diamond_button"),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(18.dp)) {
                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                    val r = size.minDimension * 0.42f
                    val path = Path().apply {
                        moveTo(c.x, c.y - r)
                        lineTo(c.x + r, c.y)
                        lineTo(c.x, c.y + r)
                        lineTo(c.x - r, c.y)
                        close()
                    }
                    if (isOnKeyframe) {
                        drawPath(path, CyberCyan)
                    } else {
                        drawPath(path, Color.White, style = Stroke(1.8.dp.toPx()))
                    }
                }
            }

            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(34.dp).testTag("toolbar_undo")) {
                Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (canUndo) Color.White else TextSecondary.copy(alpha = 0.35f), modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(34.dp).testTag("toolbar_redo")) {
                Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (canRedo) Color.White else TextSecondary.copy(alpha = 0.35f), modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onCycleCanvasFit, modifier = Modifier.size(34.dp).testTag("toolbar_fit")) {
                Icon(Icons.Filled.Fullscreen, "Cycle Fit/Fill", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }

        // 4. LUNA NODE TOP BAR + MULTI-TRACK FILMSTRIP TIMELINE
        if (snapshot.editorLayoutMode == EditorLayoutMode.LUNA_NODE) {
            LunaNodeTopBar(
                bones = snapshot.bones,
                selectedNodeKey = selectedNodeKey,
                onSelectNodeKey = { keyName ->
                    selectedNodeKey = keyName
                    when (keyName) {
                        "bone" -> activeSheet = ActiveEditorSheet.BONES
                        "audio" -> activeSheet = ActiveEditorSheet.VOLUME
                        else -> activeSheet = ActiveEditorSheet.NODE_INSPECTOR
                    }
                },
                onAddNodeEffect = { activeSheet = ActiveEditorSheet.EFFECTS_BROWSER },
            )
        }
        CapCutTimelineArea(
            spans = spans,
            transitions = snapshot.transitions,
            effectLayers = snapshot.effectLayers,
            overlays = snapshot.overlays,
            audioTracks = snapshot.audioTracks,
            textTracks = snapshot.textTracks,
            ccTracks = snapshot.ccTracks,
            ccEnabled = snapshot.ccEnabled,
            trackConfigs = trackConfigs,
            videoTrackCount = videoTrackCount,
            filmstrip = filmstrip,
            clipThumbnails = clipThumbnails,
            hasEndingCard = snapshot.hasEndingCard,
            playheadMs = playheadMs,
            totalDurationMs = totalDurationMs,
            timelineZoom = timelineZoom,
            selectedClipId = selectedClipId,
            selectedOverlayId = selectedOverlayId,
            selectedEffectId = selectedEffectId,
            selectedTextId = selectedTextId,
            selectedAudioId = selectedAudioId,
            selectedCcTrackId = selectedCcTrackId,
            selectedKeyframeId = selectedKeyframeId,
            selectedVolumeKeyframeId = selectedVolumeKeyframeId,
            onUpdatePlayhead = { ms ->
                onUpdatePlayhead(ms)
                seekV1ToTimelineMs(ms)
            },
            onUpdateZoom = onUpdateZoom,
            onScrubStart = {
                isPlaying = false
                capcutLoopWindowMs = null
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            },
            onScrubEnd = {
                exoPlayer.setSeekParameters(SeekParameters.EXACT)
                seekV1ToTimelineMs(latestPlayheadMs)
            },
            onCommitHistory = onCommitHistory,
            onSelectClip = onSelectClip,
            onSelectClipKeyframe = onSelectClipKeyframe,
            onSelectTextKeyframe = onSelectTextKeyframe,
            onSelectClipVolumeKeyframe = onSelectClipVolumeKeyframe,
            onSelectAudioVolumeKeyframe = onSelectAudioVolumeKeyframe,
            onMoveClip = onMoveClip,
            onMoveClipToTrack = onMoveClipToTrack,
            onMoveOverlay = onMoveOverlay,
            onMoveEffect = onMoveEffect,
            onMoveText = onMoveText,
            onMoveAudio = onMoveAudio,
            onMoveAudioToSlot = onMoveAudioToSlot,
            onMoveCcTrack = onMoveCcTrack,
            onTrimClipEdge = onTrimClipEdge,
            onTrimOverlayEdge = onTrimOverlayEdge,
            onTrimEffectEdge = onTrimEffectEdge,
            onTrimTextEdge = onTrimTextEdge,
            onTrimAudioEdge = onTrimAudioEdge,
            onTrimCcTrackEdge = onTrimCcTrackEdge,
            onToggleMuteClip = onToggleMuteClip,
            onOpenTransition = { afterId ->
                editingTransitionAfterId = afterId
                activeSheet = ActiveEditorSheet.TRANSITIONS
            },
            onAddClipClick = onAppendVideoClip,
            onAddClipToTrack = onAppendVideoClipToTrack,
            onAddAudioToSlot = onPickAudioToSlot,
            onAddVideoTrack = onAddVideoTrack,
            onToggleTrackHidden = onToggleTrackHidden,
            onToggleTrackLocked = onToggleTrackLocked,
            onToggleTrackMuted = onToggleTrackMuted,
            onResizeTrackHeight = onResizeTrackHeight,
            onToggleEndingCard = onToggleEndingCard,
            onOpenSheet = { activeSheet = it },
            onSelectOverlay = onSelectOverlay,
            onSelectEffect = onSelectEffectLayer,
            onSelectText = onSelectText,
            onSelectAudio = onSelectAudio,
            onSelectCcTrack = onSelectCcTrack,
            onInspectCcTrack = { id -> inspectedCcTrackId = id },
            onToggleCcTrackEnabled = onToggleCcTrackEnabled,
            editorLayoutMode = snapshot.editorLayoutMode,
            magneticSnapping = snapshot.magneticSnapping,
            modifier = Modifier.weight(0.54f),
        )

        // 5. BOTTOM CONTEXTUAL PANEL / TOOLBAR
        StudioBottomPanelHost(
            activeSheet = activeSheet,
            onChangeActiveSheet = { activeSheet = it },
            snapshot = snapshot,
            spans = spans,
            activeClip = activeClip,
            toolbarSpan = toolbarSpan,
            presetsList = presetsList,
            clipThumbnails = clipThumbnails,
            reverseProgress = reverseProgress,
            aspectPreset = aspectPreset,
            playheadMs = playheadMs,
            localPlayheadMs = localPlayheadMs,
            selectedClipId = selectedClipId,
            selectedOverlayId = selectedOverlayId,
            selectedEffectId = selectedEffectId,
            selectedTextId = selectedTextId,
            selectedTextTrack = selectedTextTrack,
            selectedTextLocalMs = selectedTextLocalMs,
            selectedAudioId = selectedAudioId,
            selectedKeyframeId = selectedKeyframeId,
            selectedVolumeKeyframeId = selectedVolumeKeyframeId,
            selectedBoneId = selectedBoneId,
            isDrawingBoneMode = isDrawingBoneMode,
            keyframeModeEnabled = keyframeModeEnabled,
            isOnKeyframe = isOnKeyframe,
            isPlayheadOnSelectedTarget = isPlayheadOnSelectedTarget,
            betweenKeyframesSeg = betweenKeyframesSeg,
            editingTransitionAfterId = editingTransitionAfterId,
            previewCatalogEffect = previewCatalogEffect,
            onSelectClip = onSelectClip,
            onSelectOverlay = onSelectOverlay,
            onSelectEffectLayer = onSelectEffectLayer,
            onSelectText = onSelectText,
            onSelectAudio = onSelectAudio,
            onUndo = onUndo,
            onSplitClip = onSplitClip,
            onDuplicateClip = onDuplicateClip,
            onDeleteClip = onDeleteClip,
            onReplaceClipVideo = onReplaceClipVideo,
            onMoveClipToOverlay = onMoveClipToOverlay,
            onFreezeClip = onFreezeClip,
            onReverseClip = onReverseClip,
            onReverseMultipleClips = onReverseMultipleClips,
            onSmoothAutoReverse = onSmoothAutoReverse,
            onUpdateSmoothReverseConfig = onUpdateSmoothReverseConfig,
            onResetClipAll = onResetClipAll,
            onToggleBeat = onToggleBeat,
            onUpdateSpeed = onUpdateSpeed,
            onSetSegmentGraph = onSetSegmentGraph,
            onToggleKeyframeMode = onToggleKeyframeMode,
            onAddTransformKeyframe = onAddTransformKeyframe,
            onDeleteTransformKeyframe = onDeleteTransformKeyframe,
            onDeleteAllTransformKeyframes = onDeleteAllTransformKeyframes,
            onToggleKeyframe = onToggleKeyframe,
            onFillCanvas = onFillCanvas,
            onResetTransform = onResetTransform,
            onUpdateTransform = onUpdateTransform,
            onUpdateTextTransform = onUpdateTextTransform,
            onUpdateCrop = onUpdateCrop,
            onUpdateMask = onUpdateMask,
            onUpdateMotionBlur = onUpdateMotionBlur,
            onUpdateStabilize = onUpdateStabilize,
            onUpdateVolume = onUpdateVolume,
            onAddClipVolumeKeyframe = onAddClipVolumeKeyframe,
            onDeleteClipVolumeKeyframe = onDeleteClipVolumeKeyframe,
            onDeleteAllClipVolumeKeyframes = onDeleteAllClipVolumeKeyframes,
            onUpdateAudioVolume = onUpdateAudioVolume,
            onAddAudioVolumeKeyframe = onAddAudioVolumeKeyframe,
            onDeleteAudioVolumeKeyframe = onDeleteAudioVolumeKeyframe,
            onDeleteAllAudioVolumeKeyframes = onDeleteAllAudioVolumeKeyframes,
            onSplitAudio = onSplitAudio,
            onDuplicateAudio = onDuplicateAudio,
            onDeleteAudio = onDeleteAudio,
            onUpdateOpacity = onUpdateOpacity,
            onUpdateAnimation = onUpdateAnimation,
            onApplyEffect = onApplyEffect,
            onSplitEffect = onSplitEffect,
            onDuplicateEffect = onDuplicateEffect,
            onSetEffectObjectTarget = onSetEffectObjectTarget,
            onDeleteEffect = onDeleteEffect,
            onApplyCapCutTimeslice = onApplyCapCutTimeslice,
            onApplyNodeTimeslice = onApplyNodeTimeslice,
            onUpdateTimeslice = onUpdateTimeslice,
            onToggleTimeslicePreview = onToggleTimeslicePreview,
            onRemoveTimeslice = onRemoveTimeslice,
            onSaveTimeslicePreset = onSaveTimeslicePreset,
            onUpdateTransition = onUpdateTransition,
            onUpdateAdjust = onUpdateAdjust,
            onAutoAdjust = onAutoAdjust,
            onResetAdjust = onResetAdjust,
            onSelectPreset = onSelectPreset,
            onChangeFilterIntensity = onChangeFilterIntensity,
            onImportCc = onImportCc,
            onPickOverlayMedia = onPickOverlayMedia,
            onUpdateOverlay = onUpdateOverlay,
            onSplitOverlay = onSplitOverlay,
            onDuplicateOverlay = onDuplicateOverlay,
            onDeleteOverlay = onDeleteOverlay,
            onAddTextOrCaption = onAddTextOrCaption,
            onUpdateTextTrack = onUpdateTextTrack,
            onSplitText = onSplitText,
            onGenerateAutoCaptions = onGenerateAutoCaptions,
            onDeleteText = onDeleteText,
            onPickAudioFile = onPickAudioFile,
            onSelectAspect = onSelectAspect,
            onSelectBg = onSelectBg,
            onShowToast = onShowToast,
            onToggleDrawBonesMode = onToggleDrawBonesMode,
            onCreateRootBone = onCreateRootBone,
            onCreateChildBone = onCreateChildBone,
            onSelectBone = onSelectBone,
            onUpdateBone = onUpdateBone,
            onDeleteBone = onDeleteBone,
            onAttachBoneToSelected = onAttachBoneToSelected,
            onPreviewCatalogEffect = onPreviewCatalogEffect,
            onAddEffectFromCatalog = onAddEffectFromCatalog,
            onApplyOrUpdateCutCatalogEffect = onApplyOrUpdateCutCatalogEffect,
            onToggleEffectEnabled = onToggleEffectEnabled,
            onMoveEffectOrder = onMoveEffectOrder,
            onUpdateEffectParams = onUpdateEffectParams,
            onResetEffectParams = onResetEffectParams,
            onToggleEffectFavorite = onToggleEffectFavorite,
            onSetFitPresetToClip = onSetFitPresetToClip,
            onApplyPresetWithFit = onApplyPresetWithFit,
            onTogglePresetFavorite = onTogglePresetFavorite,
            onSetPresetFolder = onSetPresetFolder,
            onImportMultiplePresets = onImportMultiplePresets,
            onUpdateClipCcLive = onUpdateClipCcLive,
            onSaveClipCc = onSaveClipCc,
            onRemoveClipCc = onRemoveClipCc,
            onRenameCc = onRenameCc,
            onDuplicateCc = onDuplicateCc,
            onShareCcXml = onShareCcXml,
            onDeleteCc = onDeleteCc,
            onUpdateSelectedClipProProps = onUpdateSelectedClipProProps,
            isCapCutLooping = isPlaying && capcutLoopWindowMs != null,
            onToggleCapCutLoopPreview = {
                if (isPlaying && capcutLoopWindowMs != null) {
                    isPlaying = false
                    capcutLoopWindowMs = null
                } else {
                    val tsSpan = spans.firstOrNull { it.clip.id == activeClip.id && it.clip.timeslice.isCapCutModeActive() }
                        ?: spans.firstOrNull { it.clip.timeslice.isCapCutModeActive() }
                    if (tsSpan != null) {
                        val cutMs = tsSpan.endMs
                        val halfMs = (tsSpan.clip.timeslice.clampedCapCutStretchSec() * 1000f).roundToLong().coerceIn(300L, 500L)
                        val durMax = totalDurationMs.coerceAtLeast(1_000L)
                        val loopStart = (cutMs - halfMs).coerceIn(0L, (durMax - 250L).coerceAtLeast(0L))
                        val loopEnd = (cutMs + halfMs).coerceIn(loopStart + 200L, durMax)
                        onUpdatePlayhead(loopStart)
                        seekV1ToTimelineMs(loopStart)
                        capcutLoopWindowMs = loopStart..loopEnd
                        isPlaying = true
                    }
                }
            },
        )
        } // end left Column inside Workspace Row

        // Desktop LUNA FX Side Inspector Panel on large screens (>= 600dp)
        if (snapshot.editorLayoutMode == EditorLayoutMode.LUNA_FX && screenWidthDp >= 600f) {
            Column(
                modifier = Modifier
                    .width(340.dp)
                    .fillMaxHeight()
                    .background(ObsidianSurface)
                    .border(1.dp, OutlineSubtle),
            ) {
                ProEffectChainPanel(
                    effectLayers = snapshot.effectLayers,
                    onOpenPresets = { activeSheet = ActiveEditorSheet.PRESETS_PRO },
                    onOpenEffectsBrowser = { activeSheet = ActiveEditorSheet.EFFECTS_BROWSER },
                    onToggleEnabled = onToggleEffectEnabled,
                    onMoveOrder = onMoveEffectOrder,
                    onUpdateParams = onUpdateEffectParams,
                    onResetEffect = onResetEffectParams,
                    onDeleteEffect = onDeleteEffect,
                    onClose = { onSwitchEditorLayout(EditorLayoutMode.LUNA_PRO, screenWidthDp) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        } // end Workspace Row
    } // end main Column

    val inspectedCcTrack = inspectedCcTrackId?.let { id ->
        snapshot.ccTracks.firstOrNull { it.id == id }
    }
    if (inspectedCcTrack != null) {
        CcTrackInspectorDialog(
            track = inspectedCcTrack,
            onDismiss = { inspectedCcTrackId = null },
            onToggleTrackEnabled = { onToggleCcTrackEnabled(inspectedCcTrack.id) },
            onIntensityChange = { intensity -> onUpdateCcTrackIntensity(inspectedCcTrack.id, intensity, false) },
            onToggleLayerEnabled = { layerId -> onToggleCcLayerEnabled(inspectedCcTrack.id, layerId) },
            onDeleteTrack = {
                onDeleteCcTrack(inspectedCcTrack.id)
                inspectedCcTrackId = null
            },
        )
    }

    StudioModalHost(
        layoutGlitchNonce = layoutGlitchNonce,
        showLayoutSwitcher = showLayoutSwitcher,
        onDismissLayoutSwitcher = { showLayoutSwitcher = false },
        showThreeDotMenu = showThreeDotMenu,
        onDismissThreeDotMenu = { showThreeDotMenu = false },
        showCompositionSettings = showCompositionSettings,
        onOpenCompositionSettings = { showCompositionSettings = true },
        onDismissCompositionSettings = { showCompositionSettings = false },
        showExportSheet = showExportSheet,
        onOpenExportSheet = { showExportSheet = true },
        onDismissExportSheet = { showExportSheet = false },
        activeSheet = activeSheet,
        snapshot = snapshot,
        activeClip = activeClip,
        spans = spans,
        selectedVideo = selectedVideo,
        hasAnyVideoMedia = hasAnyVideoMedia,
        totalDurationMs = totalDurationMs,
        exportState = exportState,
        reverseProgress = reverseProgress,
        aspectPreset = aspectPreset,
        projectResolution = projectResolution,
        projectFps = projectFps,
        customCanvasWidth = customCanvasWidth,
        customCanvasHeight = customCanvasHeight,
        screenWidthDp = screenWidthDp,
        onPickVideo = onPickVideo,
        onSwitchEditorLayout = onSwitchEditorLayout,
        onShareProjectZip = onShareProjectZip,
        onResetExportState = onResetExportState,
        onPreRenderPreview = onPreRenderPreview,
        previewQuality = previewQuality,
        onChangePreviewQuality = onChangePreviewQuality,
        onFlipSelectedHorizontal = onFlipSelectedHorizontal,
        onFlipSelectedVertical = onFlipSelectedVertical,
        onApplyCanvasFitToSelected = onApplyCanvasFitToSelected,
        onToggleClippingMaskSelected = onToggleClippingMaskSelected,
        onToggleMagneticSnapping = onToggleMagneticSnapping,
        onApplyCompositionSettings = onApplyCompositionSettings,
        onStartExport = onStartExport,
        onCancelExport = onCancelExport,
        onSaveCopyAs = onSaveCopyAs,
    )
    } // end root Box
}

@Composable
private fun StudioBottomPanelHost(
    activeSheet: ActiveEditorSheet,
    onChangeActiveSheet: (ActiveEditorSheet) -> Unit,
    snapshot: TimelineSnapshot,
    spans: List<ClipTimelineSpan>,
    activeClip: VideoClipSegment,
    toolbarSpan: ClipTimelineSpan,
    presetsList: List<CcPreset>,
    clipThumbnails: Map<String, List<ImageBitmap>>,
    reverseProgress: ReverseProgressState?,
    aspectPreset: AspectPreset,
    playheadMs: Long,
    localPlayheadMs: Long,
    selectedClipId: String?,
    selectedOverlayId: String?,
    selectedEffectId: String?,
    selectedTextId: String?,
    selectedTextTrack: TextTrackItem?,
    selectedTextLocalMs: Long,
    selectedAudioId: String?,
    selectedKeyframeId: String?,
    selectedVolumeKeyframeId: String?,
    selectedBoneId: String?,
    isDrawingBoneMode: Boolean,
    keyframeModeEnabled: Boolean,
    isOnKeyframe: Boolean,
    isPlayheadOnSelectedTarget: Boolean,
    betweenKeyframesSeg: Pair<String, EasingGraph>?,
    editingTransitionAfterId: String?,
    previewCatalogEffect: CatalogEffectSpec?,
    onSelectClip: (String?) -> Unit,
    onSelectOverlay: (String?) -> Unit,
    onSelectEffectLayer: (String?) -> Unit,
    onSelectText: (String?) -> Unit,
    onSelectAudio: (String?) -> Unit,
    onUndo: () -> Unit,
    onSplitClip: () -> Unit,
    onDuplicateClip: () -> Unit,
    onDeleteClip: () -> Unit,
    onReplaceClipVideo: () -> Unit,
    onMoveClipToOverlay: () -> Unit,
    onFreezeClip: () -> Unit,
    onReverseClip: () -> Unit,
    onReverseMultipleClips: (List<String>, Boolean, Boolean) -> Unit,
    onSmoothAutoReverse: () -> Unit,
    onUpdateSmoothReverseConfig: (String, SmoothReverseConfig) -> Unit,
    onResetClipAll: () -> Unit,
    onToggleBeat: () -> Unit,
    onUpdateSpeed: (SpeedSettings) -> Unit,
    onSetSegmentGraph: (String, EasingGraph) -> Unit,
    onToggleKeyframeMode: () -> Unit,
    onAddTransformKeyframe: () -> Unit,
    onDeleteTransformKeyframe: () -> Unit,
    onDeleteAllTransformKeyframes: () -> Unit,
    onToggleKeyframe: () -> Unit,
    onFillCanvas: () -> Unit,
    onResetTransform: () -> Unit,
    onUpdateTransform: (TransformSettings) -> Unit,
    onUpdateTextTransform: (Float, Float, Float, Float, Float, Boolean) -> Unit,
    onUpdateCrop: (CropSettings) -> Unit,
    onUpdateMask: (MaskSettings) -> Unit,
    onUpdateMotionBlur: (MotionBlurSettings) -> Unit,
    onUpdateStabilize: (StabilizeMode) -> Unit,
    onUpdateVolume: (Int, Boolean, Boolean) -> Unit,
    onAddClipVolumeKeyframe: () -> Unit,
    onDeleteClipVolumeKeyframe: () -> Unit,
    onDeleteAllClipVolumeKeyframes: () -> Unit,
    onUpdateAudioVolume: (String, Int, Boolean) -> Unit,
    onAddAudioVolumeKeyframe: (String) -> Unit,
    onDeleteAudioVolumeKeyframe: (String) -> Unit,
    onDeleteAllAudioVolumeKeyframes: (String) -> Unit,
    onSplitAudio: (String) -> Unit,
    onDuplicateAudio: (String) -> Unit,
    onDeleteAudio: (String) -> Unit,
    onUpdateOpacity: (Float) -> Unit,
    onUpdateAnimation: (AnimationSettings) -> Unit,
    onApplyEffect: (CapCutEffectType, Float) -> Unit,
    onSplitEffect: (String) -> Unit,
    onDuplicateEffect: (String) -> Unit,
    onSetEffectObjectTarget: (String, Boolean) -> Unit,
    onDeleteEffect: (String) -> Unit,
    onApplyCapCutTimeslice: () -> Unit,
    onApplyNodeTimeslice: () -> Unit,
    onUpdateTimeslice: (TimesliceSettings, Boolean) -> Unit,
    onToggleTimeslicePreview: () -> Unit,
    onRemoveTimeslice: () -> Unit,
    onSaveTimeslicePreset: () -> Unit,
    onUpdateTransition: (String, TransitionType, Float, Boolean) -> Unit,
    onUpdateAdjust: (AdjustSettings) -> Unit,
    onAutoAdjust: () -> Unit,
    onResetAdjust: () -> Unit,
    onSelectPreset: (CcPreset) -> Unit,
    onChangeFilterIntensity: (Float) -> Unit,
    onImportCc: () -> Unit,
    onPickOverlayMedia: () -> Unit,
    onUpdateOverlay: (OverlayTrackItem) -> Unit,
    onSplitOverlay: (String) -> Unit,
    onDuplicateOverlay: (String) -> Unit,
    onDeleteOverlay: (String) -> Unit,
    onAddTextOrCaption: (String, Boolean) -> Unit,
    onUpdateTextTrack: (TextTrackItem) -> Unit,
    onSplitText: (String) -> Unit,
    onGenerateAutoCaptions: () -> Unit,
    onDeleteText: (String) -> Unit,
    onPickAudioFile: () -> Unit,
    onSelectAspect: (AspectPreset) -> Unit,
    onSelectBg: (Long) -> Unit,
    onShowToast: (String) -> Unit,
    onToggleDrawBonesMode: () -> Unit,
    onCreateRootBone: () -> Unit,
    onCreateChildBone: () -> Unit,
    onSelectBone: (String?) -> Unit,
    onUpdateBone: (RigBone, Boolean) -> Unit,
    onDeleteBone: (String) -> Unit,
    onAttachBoneToSelected: (String, String?) -> Unit,
    onPreviewCatalogEffect: (CatalogEffectSpec?) -> Unit,
    onAddEffectFromCatalog: (CatalogEffectSpec) -> Unit,
    onApplyOrUpdateCutCatalogEffect: (CatalogEffectSpec) -> Unit,
    onToggleEffectEnabled: (String) -> Unit,
    onMoveEffectOrder: (String, Int) -> Unit,
    onUpdateEffectParams: (String, Float, Float, Float, Float, Float, Boolean) -> Unit,
    onResetEffectParams: (String) -> Unit,
    onToggleEffectFavorite: (String) -> Unit,
    onSetFitPresetToClip: (Boolean) -> Unit,
    onApplyPresetWithFit: (CcPreset) -> Unit,
    onTogglePresetFavorite: (CcPreset) -> Unit,
    onSetPresetFolder: (CcPreset, String) -> Unit,
    onImportMultiplePresets: () -> Unit,
    onUpdateClipCcLive: (CcPreset, Float, Boolean) -> Unit,
    onSaveClipCc: (String, String, Boolean, CcPreset?, Float?) -> Unit,
    onRemoveClipCc: () -> Unit,
    onRenameCc: (CcPreset, String) -> Unit,
    onDuplicateCc: (CcPreset) -> Unit,
    onShareCcXml: (CcPreset) -> Unit,
    onDeleteCc: (String) -> Unit,
    onUpdateSelectedClipProProps: (Boolean, (VideoClipSegment) -> VideoClipSegment) -> Unit,
    isCapCutLooping: Boolean = false,
    onToggleCapCutLoopPreview: () -> Unit = {},
) {
    when (activeSheet) {
        ActiveEditorSheet.NONE -> {
            when {
                selectedEffectId != null -> {
                    val selFxId = selectedEffectId
                    val selFx = snapshot.effectLayers.firstOrNull { it.id == selFxId }
                    val canSplitFx = selFx != null && StudioViewModel.canSplitAtPlayhead(playheadMs, selFx.startMs, selFx.endMs)
                    CapCutEffectSelectedBar(
                        canSplit = canSplitFx,
                        onBack = { onSelectEffectLayer(null) },
                        onSplit = { onSplitEffect(selFxId) },
                        onAdjust = { onChangeActiveSheet(ActiveEditorSheet.EFFECTS) },
                        onReplace = { onChangeActiveSheet(ActiveEditorSheet.EFFECTS) },
                        onDuplicate = { onDuplicateEffect(selFxId) },
                        onObject = { onChangeActiveSheet(ActiveEditorSheet.EFFECT_OBJECT) },
                        onDelete = { onDeleteEffect(selFxId) },
                    )
                }
                selectedTextId != null -> {
                    val selTxtId = selectedTextId
                    val canSplitTxt = selectedTextTrack != null &&
                        StudioViewModel.canSplitAtPlayhead(playheadMs, selectedTextTrack.startMs, selectedTextTrack.endMs)
                    CapCutTextSelectedBar(
                        canSplit = canSplitTxt,
                        showGraphsButton = betweenKeyframesSeg != null,
                        onBack = { onSelectText(null) },
                        onAddText = {
                            onSelectText(null)
                            onChangeActiveSheet(ActiveEditorSheet.TEXT)
                        },
                        onSplit = { onSplitText(selTxtId) },
                        onStyle = { onChangeActiveSheet(ActiveEditorSheet.TEXT) },
                        onTransform = { onChangeActiveSheet(ActiveEditorSheet.TRANSFORM) },
                        onGraphs = { onChangeActiveSheet(ActiveEditorSheet.GRAPHS) },
                        onAnimations = { onChangeActiveSheet(ActiveEditorSheet.ANIMATIONS) },
                        onDelete = { onDeleteText(selTxtId) },
                    )
                }
                selectedOverlayId != null -> {
                    val selOvId = selectedOverlayId
                    val selOv = snapshot.overlays.firstOrNull { it.id == selOvId }
                    val canSplitOv = selOv != null && StudioViewModel.canSplitAtPlayhead(playheadMs, selOv.startMs, selOv.endMs)
                    CapCutOverlaySelectedBar(
                        canSplit = canSplitOv,
                        onBack = { onSelectOverlay(null) },
                        onOpenOverlayTools = { onChangeActiveSheet(ActiveEditorSheet.OVERLAY) },
                        onTransform = { onChangeActiveSheet(ActiveEditorSheet.TRANSFORM) },
                        onSplit = { onSplitOverlay(selOvId) },
                        onDuplicate = { onDuplicateOverlay(selOvId) },
                        onDelete = { onDeleteOverlay(selOvId) },
                    )
                }
                selectedAudioId != null -> {
                    val selAuId = selectedAudioId
                    val selAu = snapshot.audioTracks.firstOrNull { it.id == selAuId }
                    val canSplitAu = selAu != null && StudioViewModel.canSplitAtPlayhead(playheadMs, selAu.startMs, selAu.endMs)
                    CapCutAudioSelectedBar(
                        canSplit = canSplitAu,
                        onBack = { onSelectAudio(null) },
                        onVolume = { onChangeActiveSheet(ActiveEditorSheet.AUDIO_VOLUME) },
                        onSplit = { onSplitAudio(selAuId) },
                        onDuplicate = { onDuplicateAudio(selAuId) },
                        onDelete = { onDeleteAudio(selAuId) },
                    )
                }
                selectedClipId != null -> {
                    if (snapshot.editorLayoutMode == EditorLayoutMode.LUNA_PRO) {
                        LunaProBottomBar(
                            clip = activeClip,
                            onOpacityBlending = { onChangeActiveSheet(ActiveEditorSheet.OPACITY) },
                            onAnimate = { onChangeActiveSheet(ActiveEditorSheet.ANIMATIONS) },
                            onToggleRemoveBg = {
                                onUpdateSelectedClipProProps(true) { it.copy(removeBackground = !it.removeBackground) }
                            },
                            onOpenDepth = { onChangeActiveSheet(ActiveEditorSheet.REMOVE_BG_DEPTH) },
                            onMoveTransform = { onChangeActiveSheet(ActiveEditorSheet.TRANSFORM) },
                            onToggleMotionTrack = {
                                onUpdateSelectedClipProProps(true) { it.copy(motionTrackEnabled = !it.motionTrackEnabled) }
                            },
                            onOpenBones = { onChangeActiveSheet(ActiveEditorSheet.BONES) },
                            onOpenEffects = { onChangeActiveSheet(ActiveEditorSheet.PRO_EFFECT_CHAIN) },
                            onReplace = onReplaceClipVideo,
                        )
                    } else if (snapshot.editorLayoutMode == EditorLayoutMode.LUNA_NODE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianBackground)
                                .height(54.dp)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Inspector",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.Black,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LunaMint)
                                    .clickable { onChangeActiveSheet(ActiveEditorSheet.NODE_INSPECTOR) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                            Text(
                                text = "Effects (${snapshot.effectLayers.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ObsidianSurfaceContainer)
                                    .clickable { onChangeActiveSheet(ActiveEditorSheet.PRO_EFFECT_CHAIN) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                            Text(
                                text = "Presets",
                                style = MaterialTheme.typography.labelLarge,
                                color = CyberCyan,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ObsidianSurfaceContainer)
                                    .clickable { onChangeActiveSheet(ActiveEditorSheet.PRESETS_PRO) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    } else {
                        val canSplit = StudioViewModel.canSplitAtPlayhead(playheadMs, toolbarSpan.startMs, toolbarSpan.endMs)
                        CapCutClipSelectedBar(
                            clip = activeClip,
                            canSplit = canSplit,
                            showGraphsButton = betweenKeyframesSeg != null,
                            onBack = { onSelectClip(null) },
                            onSplit = onSplitClip,
                            onDelete = onDeleteClip,
                            onBeatToggle = onToggleBeat,
                            onDuplicate = onDuplicateClip,
                            onReplace = onReplaceClipVideo,
                            onMoveToOverlay = onMoveClipToOverlay,
                            onFreeze = onFreezeClip,
                            onReverseToggle = onReverseClip,
                            onSmoothReverse = onSmoothAutoReverse,
                            onResetClipAll = onResetClipAll,
                            onOpenSheet = onChangeActiveSheet,
                        )
                    }
                }
                else -> {
                    if (snapshot.editorLayoutMode == EditorLayoutMode.LUNA_PRO) {
                        LunaProBottomBar(
                            clip = activeClip,
                            onOpacityBlending = { onChangeActiveSheet(ActiveEditorSheet.OPACITY) },
                            onAnimate = { onChangeActiveSheet(ActiveEditorSheet.ANIMATIONS) },
                            onToggleRemoveBg = {
                                onUpdateSelectedClipProProps(true) { it.copy(removeBackground = !it.removeBackground) }
                            },
                            onOpenDepth = { onChangeActiveSheet(ActiveEditorSheet.REMOVE_BG_DEPTH) },
                            onMoveTransform = { onChangeActiveSheet(ActiveEditorSheet.TRANSFORM) },
                            onToggleMotionTrack = {
                                onUpdateSelectedClipProProps(true) { it.copy(motionTrackEnabled = !it.motionTrackEnabled) }
                            },
                            onOpenBones = { onChangeActiveSheet(ActiveEditorSheet.BONES) },
                            onOpenEffects = { onChangeActiveSheet(ActiveEditorSheet.PRO_EFFECT_CHAIN) },
                            onReplace = onReplaceClipVideo,
                        )
                    } else {
                        CapCutMainBottomBar(
                            onSelectEditClip = { onSelectClip(activeClip.id) },
                            onOpenSheet = onChangeActiveSheet,
                        )
                    }
                }
            }
        }
        ActiveEditorSheet.SPEED -> SpeedToolSheet(activeClip, onUpdateSpeed) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.GRAPHS -> {
            val seg = betweenKeyframesSeg
            if (seg != null) {
                KeyframeGraphsSheet(
                    currentGraph = seg.second,
                    onSelectGraph = { g -> onSetSegmentGraph(seg.first, g) },
                    onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
                )
            } else {
                onChangeActiveSheet(ActiveEditorSheet.NONE)
            }
        }
        ActiveEditorSheet.TRANSFORM -> {
            val selText = selectedTextTrack
            val selOverlay = selectedOverlayId?.let { oid -> snapshot.overlays.firstOrNull { it.id == oid } }
            when {
                selText != null -> {
                    val evalTx = TextKeyframeEvaluator.evaluate(selText.keyframes, selectedTextLocalMs, selText)
                    TransformToolSheet(
                        targetLabel = "Text",
                        evaluatedTransform = TransformSettings(
                            posX = evalTx.posX,
                            posY = evalTx.posY,
                            zoomPercent = evalTx.scale * 100f,
                            rotateDeg = evalTx.rotationDeg,
                        ),
                        opacity = evalTx.opacity,
                        showMirror = false,
                        showOpacity = true,
                        keyframeModeEnabled = keyframeModeEnabled,
                        keyframeCount = selText.keyframes.size,
                        isOnKeyframe = isOnKeyframe,
                        hasSelectedKeyframe = selectedKeyframeId != null && selText.keyframes.any { it.id == selectedKeyframeId },
                        isPlayheadOnTarget = isPlayheadOnSelectedTarget,
                        onOffClipAddKeyframeAttempt = { onShowToast("Move playhead onto clip first") },
                        onToggleKeyframeMode = onToggleKeyframeMode,
                        onAddKeyframe = onAddTransformKeyframe,
                        onDeleteKeyframe = onDeleteTransformKeyframe,
                        onDeleteAllKeyframes = onDeleteAllTransformKeyframes,
                        onFillCanvas = onFillCanvas,
                        onReset = { onUpdateTextTransform(0f, -0.55f, 100f, 0f, 1f, true) },
                        onUpdateTransform = { tr, op ->
                            onUpdateTextTransform(tr.posX, tr.posY, tr.zoomPercent, tr.rotateDeg, op, false)
                        },
                        onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
                    )
                }
                selOverlay != null -> {
                    TransformToolSheet(
                        targetLabel = "Overlay",
                        evaluatedTransform = TransformSettings(
                            posX = selOverlay.posX,
                            posY = selOverlay.posY,
                            zoomPercent = selOverlay.scale * 100f,
                            rotateDeg = selOverlay.rotationDeg,
                        ),
                        opacity = selOverlay.opacity,
                        showMirror = false,
                        showOpacity = true,
                        keyframeModeEnabled = false,
                        keyframeCount = 0,
                        isOnKeyframe = false,
                        hasSelectedKeyframe = false,
                        onToggleKeyframeMode = onToggleKeyframeMode,
                        onAddKeyframe = {},
                        onDeleteKeyframe = {},
                        onDeleteAllKeyframes = {},
                        onFillCanvas = onFillCanvas,
                        onReset = {
                            onUpdateOverlay(selOverlay.copy(posX = 0f, posY = 0f, scale = 0.65f, rotationDeg = 0f, opacity = 1f))
                        },
                        onUpdateTransform = { tr, op ->
                            onUpdateOverlay(
                                selOverlay.copy(
                                    posX = tr.posX,
                                    posY = tr.posY,
                                    scale = (tr.zoomPercent / 100f).coerceIn(0.18f, 3.5f),
                                    rotationDeg = tr.rotateDeg,
                                    opacity = op,
                                )
                            )
                        },
                        onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
                    )
                }
                else -> {
                    val evalClip = KeyframeEvaluator.evaluate(
                        keyframes = activeClip.keyframes,
                        localTimeMs = localPlayheadMs,
                        baseTransform = activeClip.transform,
                        baseOpacity = activeClip.opacity,
                        baseAdjust = activeClip.adjust,
                        baseFilterIntensity = snapshot.filterIntensity,
                    )
                    val evalTr = TransformSettings(
                        posX = evalClip.posX,
                        posY = evalClip.posY,
                        zoomPercent = evalClip.zoomPercent,
                        rotateDeg = evalClip.rotateDeg,
                        mirrorHorizontal = activeClip.transform.mirrorHorizontal,
                    )
                    TransformToolSheet(
                        targetLabel = "Video",
                        evaluatedTransform = evalTr,
                        opacity = evalClip.opacity,
                        showMirror = true,
                        showOpacity = false,
                        keyframeModeEnabled = keyframeModeEnabled,
                        keyframeCount = activeClip.keyframes.size,
                        isOnKeyframe = isPlayheadOnSelectedTarget && activeClip.keyframes.any {
                            it.id == selectedKeyframeId || abs(it.timeMs - localPlayheadMs) < 140L
                        },
                        hasSelectedKeyframe = selectedKeyframeId != null && activeClip.keyframes.any { it.id == selectedKeyframeId },
                        isPlayheadOnTarget = isPlayheadOnSelectedTarget,
                        onOffClipAddKeyframeAttempt = { onShowToast("Move playhead onto clip first") },
                        onToggleKeyframeMode = onToggleKeyframeMode,
                        onAddKeyframe = onAddTransformKeyframe,
                        onDeleteKeyframe = onDeleteTransformKeyframe,
                        onDeleteAllKeyframes = onDeleteAllTransformKeyframes,
                        onFillCanvas = onFillCanvas,
                        onReset = onResetTransform,
                        onUpdateTransform = { tr, _ -> onUpdateTransform(tr) },
                        onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
                    )
                }
            }
        }
        ActiveEditorSheet.CROP -> CropToolSheet(activeClip, onUpdateCrop) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.MASK -> MaskToolSheet(activeClip, onUpdateMask) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.MOTION_BLUR -> MotionBlurToolSheet(activeClip, onUpdateMotionBlur) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.STABILIZE -> StabilizeToolSheet(activeClip, onUpdateStabilize) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.VOLUME -> VolumeToolSheet(
            clip = activeClip,
            localPlayheadMs = localPlayheadMs,
            selectedVolumeKeyframeId = selectedVolumeKeyframeId,
            onUpdateVolume = onUpdateVolume,
            onAddVolumeKeyframe = onAddClipVolumeKeyframe,
            onDeleteVolumeKeyframe = onDeleteClipVolumeKeyframe,
            onDeleteAllVolumeKeyframes = onDeleteAllClipVolumeKeyframes,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.AUDIO_VOLUME -> {
            val selAudio = snapshot.audioTracks.firstOrNull { it.id == selectedAudioId } ?: snapshot.audioTracks.lastOrNull()
            if (selAudio != null) {
                val localAuMs = (playheadMs - selAudio.startMs).coerceIn(0L, (selAudio.endMs - selAudio.startMs).coerceAtLeast(1L))
                AudioTrackVolumeSheet(
                    audio = selAudio,
                    localPlayheadMs = localAuMs,
                    selectedVolumeKeyframeId = selectedVolumeKeyframeId,
                    onUpdateVolume = { vol, rn -> onUpdateAudioVolume(selAudio.id, vol, rn) },
                    onAddVolumeKeyframe = { onAddAudioVolumeKeyframe(selAudio.id) },
                    onDeleteVolumeKeyframe = { onDeleteAudioVolumeKeyframe(selAudio.id) },
                    onDeleteAllVolumeKeyframes = { onDeleteAllAudioVolumeKeyframes(selAudio.id) },
                    onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
                )
            } else {
                onChangeActiveSheet(ActiveEditorSheet.NONE)
            }
        }
        ActiveEditorSheet.OPACITY -> OpacityToolSheet(activeClip, onUpdateOpacity) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.EFFECTS -> EffectsToolSheet(
            activeEffects = snapshot.effectLayers,
            selectedEffectId = selectedEffectId,
            timesliceActive = activeClip.timeslice.enabled,
            onOpenTimeslice = { onChangeActiveSheet(ActiveEditorSheet.TIMESLICE) },
            onApplyEffect = onApplyEffect,
            onApplyCatalogEffect = onApplyOrUpdateCutCatalogEffect,
            onUpdateEffectParams = onUpdateEffectParams,
            onResetEffectParams = onResetEffectParams,
            onOpenEffectsBrowser = { onChangeActiveSheet(ActiveEditorSheet.EFFECTS_BROWSER) },
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.EFFECTS_BROWSER -> EffectsBrowserSheet(
            favoriteIds = snapshot.effectFavoriteIds,
            recentIds = snapshot.effectRecentIds,
            myEffectIds = snapshot.myEffectIds,
            previewSpec = previewCatalogEffect,
            onPreviewEffect = onPreviewCatalogEffect,
            onAddEffect = { spec ->
                onAddEffectFromCatalog(spec)
                onChangeActiveSheet(
                    if (snapshot.editorLayoutMode == EditorLayoutMode.LUNA_PRO) {
                        ActiveEditorSheet.PRO_EFFECT_CHAIN
                    } else {
                        ActiveEditorSheet.NONE
                    }
                )
            },
            onToggleFavorite = onToggleEffectFavorite,
            onOpenTimesliceSheet = { onChangeActiveSheet(ActiveEditorSheet.TIMESLICE) },
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.PRO_EFFECT_CHAIN -> ProEffectChainPanel(
            effectLayers = snapshot.effectLayers,
            onOpenPresets = { onChangeActiveSheet(ActiveEditorSheet.PRESETS_PRO) },
            onOpenEffectsBrowser = { onChangeActiveSheet(ActiveEditorSheet.EFFECTS_BROWSER) },
            onToggleEnabled = onToggleEffectEnabled,
            onMoveOrder = onMoveEffectOrder,
            onUpdateParams = onUpdateEffectParams,
            onResetEffect = onResetEffectParams,
            onDeleteEffect = onDeleteEffect,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.BONES -> {
            val attachTargets = remember(snapshot.clips, snapshot.overlays, snapshot.textTracks) {
                snapshot.clips.map { it.id to it.displayName } +
                    snapshot.overlays.map { it.id to "Layer: ${it.displayName.take(10)}" } +
                    snapshot.textTracks.map { it.id to "Text: ${it.text.take(10)}" }
            }
            BonesToolPanel(
                bones = snapshot.bones,
                selectedBoneId = selectedBoneId,
                isDrawingBoneMode = isDrawingBoneMode,
                attachTargets = attachTargets,
                onToggleDrawBones = onToggleDrawBonesMode,
                onCreateBone = onCreateRootBone,
                onCreateChildBone = onCreateChildBone,
                onSelectBone = onSelectBone,
                onUpdateBone = onUpdateBone,
                onDeleteBone = onDeleteBone,
                onAttachBone = onAttachBoneToSelected,
                onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
            )
        }
        ActiveEditorSheet.PRESETS_PRO -> PresetsProSheet(
            presets = presetsList,
            activePresetId = activeClip.ccPreset?.id?.takeIf { it.isNotBlank() } ?: snapshot.activePreset.id,
            activeClipCc = activeClip.ccPreset ?: snapshot.activePreset.takeIf { it.hasAnyVisualEffect() },
            fitToClip = snapshot.fitPresetToClip,
            recentIds = snapshot.presetRecentIds,
            folderMap = snapshot.presetFolderMap,
            onToggleFitToClip = onSetFitPresetToClip,
            onApplyPresetWithFit = onApplyPresetWithFit,
            onToggleFavorite = onTogglePresetFavorite,
            onAssignFolder = onSetPresetFolder,
            onSaveClipCc = { name, folder -> onSaveClipCc(name, folder, false, null, null) },
            onRenameCc = onRenameCc,
            onDuplicateCc = onDuplicateCc,
            onShareCcXml = onShareCcXml,
            onDeleteCc = onDeleteCc,
            onImportMultiplePresets = onImportMultiplePresets,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.REMOVE_BG_DEPTH -> RemoveBgDepthSheet(
            clip = activeClip,
            onUpdateClip = { updater -> onUpdateSelectedClipProProps(false, updater) },
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.NODE_INSPECTOR -> {
            val evalClip = KeyframeEvaluator.evaluate(
                keyframes = activeClip.keyframes,
                localTimeMs = localPlayheadMs,
                baseTransform = activeClip.transform,
                baseOpacity = activeClip.opacity,
                baseAdjust = activeClip.adjust,
                baseFilterIntensity = snapshot.filterIntensity,
            )
            val evalTr = activeClip.transform.copy(
                posX = evalClip.posX,
                posY = evalClip.posY,
                zoomPercent = evalClip.zoomPercent,
                rotateDeg = evalClip.rotateDeg,
            )
            val targets = remember(snapshot.clips, snapshot.bones, activeClip.id) {
                snapshot.clips.filter { it.id != activeClip.id }.map { it.id to it.displayName } +
                    snapshot.bones.map { it.id to it.name }
            }
            LunaNodeInspectorPanel(
                clip = activeClip,
                evaluatedTransform = evalTr,
                hasKeyframeAtPlayhead = isOnKeyframe,
                linkTargets = targets,
                onUpdateTransform = onUpdateTransform,
                onToggleKeyframe = onToggleKeyframe,
                onUpdateClipProps = { updater -> onUpdateSelectedClipProProps(false, updater) },
                onOpenEffectsBrowser = { onChangeActiveSheet(ActiveEditorSheet.EFFECTS_BROWSER) },
                onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
            )
        }
        ActiveEditorSheet.EFFECT_OBJECT -> {
            val selFx = snapshot.effectLayers.firstOrNull { it.id == selectedEffectId } ?: snapshot.effectLayers.lastOrNull()
            if (selFx != null) {
                EffectObjectToolSheet(
                    applyToAllVideos = selFx.applyToAllVideos,
                    effectLabel = selFx.type.label,
                    onSelectTarget = { all -> onSetEffectObjectTarget(selFx.id, all) },
                    onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
                )
            } else {
                onChangeActiveSheet(ActiveEditorSheet.NONE)
            }
        }
        ActiveEditorSheet.ANIMATIONS -> AnimationsToolSheet(activeClip.animation, onUpdateAnimation) { onChangeActiveSheet(ActiveEditorSheet.NONE) }
        ActiveEditorSheet.TRANSITIONS -> {
            val afterId = editingTransitionAfterId ?: spans.firstOrNull()?.clip?.id ?: activeClip.id
            TransitionsToolSheet(
                afterClipId = afterId,
                currentSpec = snapshot.transitions.firstOrNull { it.afterClipId == afterId },
                onUpdateTransition = onUpdateTransition,
                onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
            )
        }
        ActiveEditorSheet.ADJUST -> AdjustToolSheet(
            adjust = activeClip.adjust,
            onUpdateAdjust = onUpdateAdjust,
            onSmartAuto = onAutoAdjust,
            onReset = onResetAdjust,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.FILTERS -> {
            val activeClipCc = activeClip.ccPreset
                ?: snapshot.activePreset.takeIf { it.hasAnyVisualEffect() }
                ?: CcPreset()
            val activeClipCcIntensity = if (activeClip.ccPreset != null) activeClip.ccIntensity else snapshot.filterIntensity
            FiltersToolSheet(
                presets = presetsList,
                activePreset = activeClipCc,
                filterIntensity = activeClipCcIntensity,
                onSelectPreset = onSelectPreset,
                onChangeIntensity = onChangeFilterIntensity,
                onUpdateClipCcLive = onUpdateClipCcLive,
                onSaveClipCc = onSaveClipCc,
                onRemoveClipCc = onRemoveClipCc,
                onImportCc = onImportCc,
                onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
            )
        }
        ActiveEditorSheet.OVERLAY -> OverlayToolSheet(
            overlays = snapshot.overlays,
            selectedOverlayId = selectedOverlayId,
            onPickOverlayMedia = onPickOverlayMedia,
            onSelectOverlay = onSelectOverlay,
            onUpdateOverlay = onUpdateOverlay,
            onDeleteOverlay = onDeleteOverlay,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.TEXT, ActiveEditorSheet.CAPTIONS -> TextCaptionsToolSheet(
            isCaptionsMode = activeSheet == ActiveEditorSheet.CAPTIONS,
            texts = snapshot.textTracks,
            selectedTextId = selectedTextId,
            onSelectText = onSelectText,
            onAddText = onAddTextOrCaption,
            onUpdateText = onUpdateTextTrack,
            onGenerateAutoCaptions = onGenerateAutoCaptions,
            onDeleteText = onDeleteText,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.AUDIO -> AudioTrackToolSheet(
            audioTracks = snapshot.audioTracks,
            onPickAudioFile = onPickAudioFile,
            onDeleteAudio = onDeleteAudio,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.ASPECT_RATIO, ActiveEditorSheet.BACKGROUND -> AspectBackgroundToolSheet(
            isAspectMode = activeSheet == ActiveEditorSheet.ASPECT_RATIO,
            aspectPreset = aspectPreset,
            canvasBgArgb = snapshot.canvasBackgroundArgb,
            onSelectAspect = onSelectAspect,
            onSelectBg = onSelectBg,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.REVERSE -> ReverseClipsSheet(
            clips = snapshot.clips,
            clipThumbnails = clipThumbnails,
            reverseProgress = reverseProgress,
            onReverseSelected = { ids, revAudio ->
                onReverseMultipleClips(ids, false, revAudio)
            },
            onReverseAll = { revAudio ->
                val allIds = snapshot.clips.filter { !it.sourceUriString.isNullOrBlank() }.map { it.id }
                onReverseMultipleClips(allIds, true, revAudio)
            },
            onSmoothReverse = onSmoothAutoReverse,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.SMOOTH_REVERSE -> SmoothReverseSettingsSheet(
            clip = activeClip,
            onUpdateConfig = onUpdateSmoothReverseConfig,
            onUndo = onUndo,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
        ActiveEditorSheet.TIMESLICE -> TimesliceToolSheet(
            clip = activeClip,
            onApplyCapCutMode = onApplyCapCutTimeslice,
            onApplyNodeMode = onApplyNodeTimeslice,
            onUpdateTimeslice = onUpdateTimeslice,
            onTogglePreview = onToggleTimeslicePreview,
            isCapCutLooping = isCapCutLooping,
            onToggleCapCutLoopPreview = onToggleCapCutLoopPreview,
            onRemoveTimeslice = onRemoveTimeslice,
            onSaveAsPreset = onSaveTimeslicePreset,
            onClose = { onChangeActiveSheet(ActiveEditorSheet.NONE) },
        )
    }
}

@Composable
private fun StudioModalHost(
    layoutGlitchNonce: Int,
    showLayoutSwitcher: Boolean,
    onDismissLayoutSwitcher: () -> Unit,
    showThreeDotMenu: Boolean,
    onDismissThreeDotMenu: () -> Unit,
    showCompositionSettings: Boolean,
    onOpenCompositionSettings: () -> Unit,
    onDismissCompositionSettings: () -> Unit,
    showExportSheet: Boolean,
    onOpenExportSheet: () -> Unit,
    onDismissExportSheet: () -> Unit,
    activeSheet: ActiveEditorSheet,
    snapshot: TimelineSnapshot,
    activeClip: VideoClipSegment,
    spans: List<ClipTimelineSpan>,
    selectedVideo: VideoMetadata?,
    hasAnyVideoMedia: Boolean,
    totalDurationMs: Long,
    exportState: ExportUiState,
    reverseProgress: ReverseProgressState?,
    aspectPreset: AspectPreset,
    projectResolution: String,
    projectFps: Int,
    customCanvasWidth: Int,
    customCanvasHeight: Int,
    screenWidthDp: Float,
    onPickVideo: () -> Unit,
    onSwitchEditorLayout: (EditorLayoutMode, Float) -> Unit,
    onShareProjectZip: () -> Unit,
    onResetExportState: () -> Unit,
    onPreRenderPreview: () -> Unit,
    previewQuality: PreviewQuality = PreviewQuality.AUTO,
    onChangePreviewQuality: (PreviewQuality) -> Unit = {},
    onFlipSelectedHorizontal: () -> Unit,
    onFlipSelectedVertical: () -> Unit,
    onApplyCanvasFitToSelected: (CanvasFitMode) -> Unit,
    onToggleClippingMaskSelected: () -> Unit,
    onToggleMagneticSnapping: () -> Unit,
    onApplyCompositionSettings: (AspectPreset, Int, Int, String, Int, Long) -> Unit,
    onStartExport: (ExportConfig) -> Unit,
    onCancelExport: () -> Unit,
    onSaveCopyAs: (ExportRecord) -> Unit,
) {
    LayoutGlitchOverlay(triggerNonce = layoutGlitchNonce)

    if (showLayoutSwitcher) {
        LayoutSwitcherSheet(
            currentMode = snapshot.editorLayoutMode,
            screenWidthDp = screenWidthDp,
            onSelectMode = { mode -> onSwitchEditorLayout(mode, screenWidthDp) },
            onDismiss = onDismissLayoutSwitcher,
        )
    }

    if (showThreeDotMenu) {
        StudioThreeDotMenuSheet(
            magneticSnapping = snapshot.magneticSnapping,
            hasClippingMask = activeClip.clippingMaskClipId != null,
            previewQuality = previewQuality,
            onChangePreviewQuality = onChangePreviewQuality,
            onOpenCompositionSettings = onOpenCompositionSettings,
            onShareProjectZip = onShareProjectZip,
            onOpenExport = {
                if (selectedVideo == null) onPickVideo() else {
                    onResetExportState()
                    onOpenExportSheet()
                }
            },
            onCollaboratePro = onShareProjectZip,
            onPreRender = onPreRenderPreview,
            onFlipHorizontal = onFlipSelectedHorizontal,
            onFlipVertical = onFlipSelectedVertical,
            onFitToComp = { onApplyCanvasFitToSelected(CanvasFitMode.FIT) },
            onFillToComp = { onApplyCanvasFitToSelected(CanvasFitMode.FILL) },
            onStretchToComp = { onApplyCanvasFitToSelected(CanvasFitMode.STRETCH) },
            onToggleClippingMask = onToggleClippingMaskSelected,
            onToggleMagneticSnapping = onToggleMagneticSnapping,
            onDismiss = onDismissThreeDotMenu,
        )
    }

    if (showCompositionSettings) {
        CompositionSettingsDialog(
            initialAspect = aspectPreset,
            initialCustomWidth = customCanvasWidth,
            initialCustomHeight = customCanvasHeight,
            initialResolution = projectResolution,
            initialFps = projectFps,
            initialBackgroundArgb = snapshot.canvasBackgroundArgb,
            onApply = { asp, w, h, res, fps, bg ->
                onApplyCompositionSettings(asp, w, h, res, fps, bg)
                onDismissCompositionSettings()
            },
            onDismiss = onDismissCompositionSettings,
        )
    }

    if (reverseProgress != null && activeSheet != ActiveEditorSheet.REVERSE) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                color = ObsidianSurfaceHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .border(1.dp, CyberCyan.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Reversing ${reverseProgress.clipName} (${reverseProgress.currentClipIndex}/${reverseProgress.totalClips})",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(
                        progress = { (reverseProgress.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                        color = CyberCyan,
                        trackColor = ObsidianSurfaceContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(reverseProgress.statusLabel, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text("${reverseProgress.percent}%", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
                    }
                }
            }
        }
    }

    if (showExportSheet && (selectedVideo != null || hasAnyVideoMedia)) {
        val exportMeta = selectedVideo ?: spans.firstOrNull { !it.clip.effectiveUriString().isNullOrBlank() }?.let { sp ->
            VideoMetadata(
                uri = android.net.Uri.parse(sp.clip.effectiveUriString()!!),
                displayName = sp.clip.displayName,
                width = sp.clip.width,
                height = sp.clip.height,
                durationMs = sp.clip.sourceDurationMs,
            )
        }
        if (exportMeta != null) {
            ExportModalSheet(
                video = exportMeta,
                timelineDurationMs = totalDurationMs,
                preset = snapshot.activePreset,
                exportState = exportState,
                aspectPreset = aspectPreset,
                projectResolution = projectResolution,
                projectFps = projectFps,
                customWidth = customCanvasWidth,
                customHeight = customCanvasHeight,
                onStartExport = onStartExport,
                onCancelExport = onCancelExport,
                onSaveCopyAs = onSaveCopyAs,
                onDismiss = onDismissExportSheet,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun UpperVideoTrackPreviewLayer(
    trackIndex: Int,
    snapshot: TimelineSnapshot,
    canvasFitMode: CanvasFitMode,
    projectFps: Int,
    proxyHeight: Int,
    proxyFps: Int,
    cachedProxyUris: Map<String, String>,
    bypassEffects: Boolean,
    playheadMs: Long,
    isPlaying: Boolean,
    selectedClipId: String?,
    halfW: Float,
    halfH: Float,
) {
    val context = LocalContext.current
    val trackSpans = remember(snapshot.clips, trackIndex) { computeTrackSpans(snapshot.clips, trackIndex) }
    val activeIdx = findActiveSpanIndex(trackSpans, playheadMs)
    val activeSpan = if (activeIdx >= 0) trackSpans[activeIdx] else null
    val fallbackClip = activeSpan?.clip ?: trackSpans.firstOrNull()?.clip ?: return

    val localMs = activeSpan?.let { (playheadMs - it.startMs).coerceIn(0L, it.clip.timelineDurationMs()) } ?: 0L
    val evalTransform = remember(
        fallbackClip.id,
        fallbackClip.keyframes,
        fallbackClip.transform,
        fallbackClip.opacity,
        fallbackClip.adjust,
        localMs,
        snapshot.filterIntensity,
    ) {
        KeyframeEvaluator.evaluate(
            keyframes = fallbackClip.keyframes,
            localTimeMs = localMs,
            baseTransform = fallbackClip.transform,
            baseOpacity = fallbackClip.opacity,
            baseAdjust = fallbackClip.adjust,
            baseFilterIntensity = snapshot.filterIntensity,
        )
    }

    val upperHiddenCapCutFxIds = remember(snapshot.clips) {
        snapshot.clips.filter { it.timeslice.isCapCutModeActive() && !it.timeslice.previewEnabled }
            .mapNotNull { it.timeslice.capcutEffectLayerId }.toSet()
    }
    val upperHiddenCapCutTransIds = remember(snapshot.clips) {
        snapshot.clips.filter { it.timeslice.isCapCutModeActive() && !it.timeslice.previewEnabled }
            .mapNotNull { it.timeslice.capcutTransitionAfterClipId }.toSet()
    }
    val upperSharedEffects = remember(snapshot.effectLayers, upperHiddenCapCutFxIds) {
        snapshot.effectLayers.filter { it.applyToAllVideos && it.id !in upperHiddenCapCutFxIds }
    }
    val upperVisibleTransitions = remember(snapshot.transitions, upperHiddenCapCutTransIds) {
        if (upperHiddenCapCutTransIds.isEmpty()) snapshot.transitions
        else snapshot.transitions.filterNot { it.afterClipId in upperHiddenCapCutTransIds }
    }
    val currentUpperOffsetMs = activeSpan?.startMs ?: trackSpans.firstOrNull()?.startMs ?: 0L

    val shaderParamsRef = remember { mutableStateOf(LunaShaderParams()) }
    val transitionWindows = remember(trackSpans, upperVisibleTransitions) {
        VideoEffectsEngine.buildTransitionWindows(trackSpans, upperVisibleTransitions)
    }
    val upperGhostWindows = remember(snapshot.clips, trackIndex, bypassEffects) {
        if (bypassEffects) emptyList()
        else VideoEffectsEngine.buildCapCutGhostWindows(snapshot.clips, trackIndex = trackIndex, forPreview = true)
    }
    LaunchedEffect(snapshot, fallbackClip, bypassEffects, upperSharedEffects, transitionWindows, upperGhostWindows, currentUpperOffsetMs) {
        val activeCc = snapshot.effectiveCcFor(fallbackClip) ?: CcPreset()
        val activeCcIntensity = snapshot.effectiveCcIntensityFor(fallbackClip)
        shaderParamsRef.value = VideoEffectsEngine.makeShaderParams(
            clip = fallbackClip,
            adjust = fallbackClip.adjust,
            filterPreset = activeCc,
            filterIntensity = activeCcIntensity,
            effectLayers = upperSharedEffects,
            transitionWindows = transitionWindows,
            capcutGhostWindows = upperGhostWindows,
            bypass = bypassEffects,
            timelineOffsetMs = currentUpperOffsetMs,
            ccEnabled = snapshot.ccEnabled,
            ccTracks = snapshot.ccTracks,
        )
    }

    val upperPlayer = remember(context, trackIndex) {
        buildPreviewExoPlayer(context)
    }
    DisposableEffect(upperPlayer) {
        onDispose { upperPlayer.release() }
    }

    LaunchedEffect(upperPlayer, proxyHeight) {
        (upperPlayer.trackSelector as? DefaultTrackSelector)?.let { ts ->
            val maxW = if (proxyHeight <= 360) 640 else if (proxyHeight <= 540) 960 else 1280
            ts.setParameters(
                ts.buildUponParameters()
                    .setMaxVideoSize(maxW, proxyHeight.coerceAtLeast(360))
                    .build()
            )
        }
    }

    val upperMediaKey = remember(trackSpans, cachedProxyUris, bypassEffects) {
        trackSpans.map { sp ->
            val c = sp.clip
            val cached = if (!bypassEffects) cachedProxyUris[c.id] else null
            val uriStr = cached ?: c.effectiveUriString().orEmpty()
            val s = if (cached != null) 0L else c.effectiveTrimStartMs().coerceAtLeast(0L)
            val e = if (cached != null) c.baseDurationMs() else c.effectiveTrimEndMs().coerceAtLeast(s + 250L)
            "${c.id}|$uriStr|$s|$e|${c.isFrozen}"
        }
    }

    LaunchedEffect(upperMediaKey) {
        val items = trackSpans.mapNotNull { sp ->
            val cachedStr = if (!bypassEffects) cachedProxyUris[sp.clip.id] else null
            if (cachedStr != null) {
                val cu = runCatching { android.net.Uri.parse(cachedStr) }.getOrNull() ?: return@mapNotNull null
                MediaItem.Builder().setUri(cu).build()
            } else {
                val u = sp.clip.effectiveUriString()?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
                    ?: return@mapNotNull null
                val effStart = sp.clip.effectiveTrimStartMs().coerceAtLeast(0L)
                val effEnd = sp.clip.effectiveTrimEndMs().coerceAtLeast(effStart + 250L)
                val effSrcDur = sp.clip.effectiveSourceDurationMs().coerceAtLeast(effEnd)
                val mb = MediaItem.Builder().setUri(u)
                if (effStart > 30L || effEnd < effSrcDur - 30L) {
                    mb.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(effStart)
                            .setEndPositionMs(effEnd)
                            .build()
                    )
                }
                mb.build()
            }
        }
        if (items.isNotEmpty()) {
            upperPlayer.setMediaItems(items, false)
            upperPlayer.prepare()
        }
    }

    val isUpperBakedProxy = !bypassEffects && cachedProxyUris.containsKey(fallbackClip.id)
    val upperChainSignature = remember(upperSharedEffects) {
        upperSharedEffects.filter { it.isEnabled }.joinToString(",") { "${it.id}:${it.resolvedShaderKey()}" }
    }
    LaunchedEffect(
        trackIndex,
        fallbackClip.id,
        isUpperBakedProxy,
        proxyHeight,
        proxyFps,
        bypassEffects,
        snapshot.ccEnabled,
        snapshot.ccTracks,
        upperChainSignature,
        fallbackClip.ccPreset,
        fallbackClip.ccIntensity,
        snapshot.activePreset.id,
        snapshot.activePreset.lutData,
        snapshot.filterIntensity,
        fallbackClip.adjust.rgbCurves,
        fallbackClip.adjust.hsl,
        fallbackClip.adjust.colorWheel,
        fallbackClip.adjust.highlights,
        fallbackClip.adjust.shadows,
        fallbackClip.adjust.whites,
        fallbackClip.adjust.blacks,
        fallbackClip.adjust.brilliance,
        fallbackClip.adjust.fade,
        fallbackClip.stabilize,
    ) {
        val activeCc = snapshot.effectiveCcFor(fallbackClip) ?: CcPreset()
        val activeCcIntensity = snapshot.effectiveCcIntensityFor(fallbackClip)
        val fx = VideoEffectsEngine.buildPreviewEffects(
            context = context,
            activeClip = fallbackClip,
            allClips = snapshot.clips,
            transitions = upperVisibleTransitions,
            effectLayers = upperSharedEffects,
            overlays = snapshot.overlays,
            texts = snapshot.textTracks,
            adjust = fallbackClip.adjust,
            filterPreset = activeCc,
            filterIntensity = activeCcIntensity,
            shaderParamsProvider = { shaderParamsRef.value },
            bypass = bypassEffects || isUpperBakedProxy,
            bones = snapshot.bones,
            targetHeight = proxyHeight,
            targetFps = proxyFps,
            ccTracks = snapshot.ccTracks,
            ccEnabled = snapshot.ccEnabled,
        )
        upperPlayer.setVideoEffects(fx)
    }

    val latestUpperPlayheadMs by rememberUpdatedState(playheadMs)
    val latestUpperTrackSpans by rememberUpdatedState(trackSpans)

    // Paused scrub/seek sync (zero 60Hz relaunches while playing)
    LaunchedEffect(if (isPlaying) -1L else playheadMs, isPlaying, activeIdx, trackSpans) {
        if (isPlaying) return@LaunchedEffect
        upperPlayer.playWhenReady = false
        if (activeIdx in trackSpans.indices) {
            val sp = trackSpans[activeIdx]
            val spanDur = (sp.endMs - sp.startMs).coerceAtLeast(1L)
            val maxLocal = (spanDur - 25L).coerceAtLeast(0L)
            val locTl = (playheadMs - sp.startMs).coerceIn(0L, maxLocal)
            val locMedia = timelineToSourceMediaMs(sp.clip, locTl, spanDur)
            val drift = abs(upperPlayer.currentPosition - locMedia)
            if (upperPlayer.currentMediaItemIndex != activeIdx || drift > 35L) {
                upperPlayer.seekTo(activeIdx, locMedia)
            }
        }
    }

    // Playing drift/preload monitor (polls gently every 120ms without coroutine cancel/relaunch)
    LaunchedEffect(isPlaying, trackSpans) {
        if (!isPlaying) {
            upperPlayer.playWhenReady = false
            return@LaunchedEffect
        }
        while (true) {
            val curMs = latestUpperPlayheadMs
            val spList = latestUpperTrackSpans
            val idx = findActiveSpanIndex(spList, curMs)
            if (idx in spList.indices) {
                val sp = spList[idx]
                val spanDur = (sp.endMs - sp.startMs).coerceAtLeast(1L)
                val maxLocal = (spanDur - 25L).coerceAtLeast(0L)
                val locTl = (curMs - sp.startMs).coerceIn(0L, maxLocal)
                val locMedia = timelineToSourceMediaMs(sp.clip, locTl, spanDur)
                val drift = abs(upperPlayer.currentPosition - locMedia)
                if (upperPlayer.currentMediaItemIndex != idx || drift > 220L) {
                    upperPlayer.seekTo(idx, locMedia)
                }
                if (!upperPlayer.playWhenReady) {
                    upperPlayer.playWhenReady = true
                }
            } else {
                if (upperPlayer.playWhenReady) {
                    upperPlayer.playWhenReady = false
                }
                val upcomingIdx = spList.indexOfFirst {
                    it.startMs > curMs && (it.startMs - curMs) <= 550L
                }
                if (upcomingIdx in spList.indices && upperPlayer.currentMediaItemIndex != upcomingIdx) {
                    upperPlayer.seekTo(upcomingIdx, 0L)
                }
            }
            kotlinx.coroutines.delay(120L)
        }
    }

    val isTrackMuted = snapshot.isVideoTrackMuted(trackIndex)
    val hasDynamicUpperAudio = (!bypassEffects && fallbackClip.speed.mode != SpeedMode.NORMAL) ||
        fallbackClip.volumeKeyframes.isNotEmpty()
    val upperAudioTimeKeyMs = if (hasDynamicUpperAudio) (localMs / 40L) * 40L else 0L
    var lastUpperSpeed by remember(upperPlayer) { mutableFloatStateOf(-1f) }
    var lastUpperPitch by remember(upperPlayer) { mutableFloatStateOf(-1f) }
    var lastUpperVolume by remember(upperPlayer) { mutableFloatStateOf(-1f) }
    LaunchedEffect(
        fallbackClip.id,
        fallbackClip.speed,
        fallbackClip.volumePercent,
        fallbackClip.volumeKeyframes,
        fallbackClip.isMuted,
        isTrackMuted,
        activeSpan != null,
        upperAudioTimeKeyMs,
        bypassEffects,
    ) {
        val spanDur = ((activeSpan?.endMs ?: 0L) - (activeSpan?.startMs ?: 0L)).coerceAtLeast(1L)
        val spd = if (bypassEffects) {
            1f
        } else if (fallbackClip.speed.mode == SpeedMode.NORMAL) {
            fallbackClip.speed.effectiveSpeedMultiplier().coerceIn(0.1f, 8f)
        } else {
            val tp = (localMs.toFloat() / spanDur.toFloat()).coerceIn(0f, 1f)
            val sp = fallbackClip.speed.sourceProgressAtTimelineProgress(tp)
            fallbackClip.speed.speedAtProgress(sp).coerceIn(0.1f, 8f)
        }
        val pitch = if (!bypassEffects && fallbackClip.speed.changeAudioPitch) spd.coerceIn(0.4f, 2.5f) else 1f
        if (abs(spd - lastUpperSpeed) > 0.01f || abs(pitch - lastUpperPitch) > 0.01f) {
            lastUpperSpeed = spd
            lastUpperPitch = pitch
            upperPlayer.playbackParameters = PlaybackParameters(spd, pitch)
        }
        val evalVol = VolumeKeyframeEvaluator.evaluate(
            keyframes = fallbackClip.volumeKeyframes,
            localTimeMs = localMs,
            baseVolumePercent = fallbackClip.volumePercent,
        )
        val targetVol = if (fallbackClip.isMuted || isTrackMuted || activeSpan == null) 0f else (evalVol / 100f).coerceIn(0f, 1f)
        if (abs(targetVol - lastUpperVolume) > 0.005f) {
            lastUpperVolume = targetVol
            upperPlayer.volume = targetVol
        }
    }

    if (activeSpan != null) {
        val punchFraction = if (fallbackClip.cutFlashPunchOnStart && localMs in 0L..55L) {
            1f - (localMs / 55f)
        } else 0f
        val timesliceActive = !bypassEffects &&
            !isUpperBakedProxy &&
            fallbackClip.timeslice.isNodeModeActive() &&
            fallbackClip.timeslice.previewEnabled
        val timeslicePool = remember { TimeslicePreviewFramePool() }
        var timesliceCacheTick by remember { mutableIntStateOf(0) }
        val effUri = remember(fallbackClip.id, fallbackClip.isReversed, fallbackClip.reversedUriString) {
            fallbackClip.effectiveUriString()?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        }
        val effStart = fallbackClip.effectiveTrimStartMs()
        val effEnd = fallbackClip.effectiveTrimEndMs()
        val spanDur = (activeSpan.endMs - activeSpan.startMs).coerceAtLeast(1L)
        val currentSourceMs = effStart + timelineToSourceMediaMs(fallbackClip, localMs, spanDur)
        val warmBucket = if (isPlaying) (currentSourceMs / 650L) * 650L else currentSourceMs

        LaunchedEffect(
            timesliceActive,
            effUri,
            effStart,
            effEnd,
            warmBucket,
            projectFps,
            fallbackClip.timeslice.sliceCount,
            fallbackClip.timeslice.sliceAngleDeg,
            fallbackClip.timeslice.frameInterval,
            fallbackClip.timeslice.frameOffset,
            fallbackClip.timeslice.sliceFeather,
            fallbackClip.timeslice.animate,
        ) {
            if (timesliceActive && effUri != null) {
                timeslicePool.ensureWindowFrames(
                    context = context,
                    uri = effUri,
                    cacheKey = "${effUri}_${effStart}_${effEnd}",
                    clipStartMs = effStart,
                    clipEndMs = effEnd,
                    centerTimeMs = currentSourceMs,
                    settings = fallbackClip.timeslice,
                    fps = projectFps.toFloat(),
                    onBatchDecoded = { timesliceCacheTick++ },
                )
            }
        }

        val isSelected = fallbackClip.id == selectedClipId
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(evalTransform.opacity.coerceIn(0f, 1f))
                .graphicsLayer {
                    val punchScale = 1f + punchFraction * 0.08f
                    val boneDelta = VideoEffectsEngine.computeBoneTransformForItem(fallbackClip.id, snapshot.bones)
                    val baseScale = (evalTransform.zoomPercent / 100f).coerceIn(0.10f, 5f) * fallbackClip.crop.scaleCrop * punchScale
                    val sxRatio = if (fallbackClip.transform.scaleXLinked) 1f else (fallbackClip.transform.scaleXPercent / fallbackClip.transform.zoomPercent.coerceAtLeast(1f))
                    val syRatio = if (fallbackClip.transform.scaleXLinked) 1f else (fallbackClip.transform.scaleYPercent / fallbackClip.transform.zoomPercent.coerceAtLeast(1f))
                    val mirrorSign = if (fallbackClip.transform.mirrorHorizontal) -1f else 1f
                    val flipVSign = if (fallbackClip.transform.flipVertical) -1f else 1f
                    transformOrigin = TransformOrigin(fallbackClip.transform.pivotX.coerceIn(0f, 1f), fallbackClip.transform.pivotY.coerceIn(0f, 1f))
                    translationX = (evalTransform.posX + boneDelta.offsetX) * halfW
                    translationY = -(evalTransform.posY + boneDelta.offsetY) * halfH
                    scaleX = baseScale * sxRatio * mirrorSign
                    scaleY = baseScale * syRatio * flipVSign
                    rotationZ = evalTransform.rotateDeg + fallbackClip.crop.rotateDeg + boneDelta.rotationDeg
                }
                .then(
                    if (isSelected) Modifier.border(2.dp, CyberCyan, RoundedCornerShape(4.dp))
                    else Modifier
                ),
        ) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(com.example.R.layout.luna_player_view, null) as PlayerView).apply {
                        useController = false
                        isClickable = false
                        isFocusable = false
                        setKeepContentOnPlayerReset(true)
                        resizeMode = when (canvasFitMode) {
                            CanvasFitMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            CanvasFitMode.FILL, CanvasFitMode.WIDE_CINEMA -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            CanvasFitMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        }
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = upperPlayer
                    }
                },
                update = { pv ->
                    pv.resizeMode = when (canvasFitMode) {
                        CanvasFitMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        CanvasFitMode.FILL, CanvasFitMode.WIDE_CINEMA -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        CanvasFitMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (timesliceActive) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tick = timesliceCacheTick
                    if (tick >= 0) {
                        drawIntoCanvas { canvas ->
                            TimesliceCompositor.drawTimesliceFrame(
                                canvas = canvas.nativeCanvas,
                                width = size.width,
                                height = size.height,
                                baseTimeMs = currentSourceMs,
                                clipStartMs = effStart,
                                clipEndMs = effEnd,
                                settings = fallbackClip.timeslice,
                                fps = projectFps.toFloat(),
                                fitMode = canvasFitMode,
                                frameProvider = { reqMs -> timeslicePool.getNearestBitmap(reqMs) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AudioSlotPreviewSync(
    audioPlayer: ExoPlayer,
    audioTracks: List<AudioTrackItem>,
    slotIndex: Int,
    isTrackMuted: Boolean,
    playheadMs: Long,
    isPlaying: Boolean,
) {
    val activeTrack: AudioTrackItem? = remember(audioTracks, slotIndex, playheadMs) {
        val slotItems = audioTracks.filter { it.trackIndex.coerceIn(0, 1) == slotIndex }
        slotItems.lastOrNull { au ->
            val hasNext = slotItems.any { o -> o.id != au.id && abs(o.startMs - au.endMs) <= 20L }
            au.uriString != null && isTimelineItemActiveAt(au.startMs, au.endMs, playheadMs, hasNext)
        }
    }
    val latestPlayheadMs by rememberUpdatedState(playheadMs)
    LaunchedEffect(activeTrack?.id, activeTrack?.uriString, isPlaying, isTrackMuted) {
        val track = activeTrack
        val uriStr = track?.uriString
        if (!isPlaying || track == null || uriStr == null || isTrackMuted) {
            audioPlayer.pause()
        } else {
            audioPlayer.setMediaItem(MediaItem.fromUri(uriStr))
            audioPlayer.prepare()
            val seekOffset = (track.sourceStartMs + (latestPlayheadMs - track.startMs)).coerceAtLeast(0L)
            audioPlayer.seekTo(seekOffset)
            val localAu = (latestPlayheadMs - track.startMs).coerceIn(0L, (track.endMs - track.startMs).coerceAtLeast(1L))
            val evalAuVol = VolumeKeyframeEvaluator.evaluate(track.volumeKeyframes, localAu, track.volumePercent)
            audioPlayer.volume = (evalAuVol / 100f).coerceIn(0f, 1f)
            audioPlayer.playWhenReady = true
        }
    }
    val hasDynamicAuVol = activeTrack?.volumeKeyframes?.isNotEmpty() == true
    val auVolTimeKeyMs = if (hasDynamicAuVol && isPlaying) (playheadMs / 40L) * 40L else 0L
    var lastAppliedAuVol by remember(audioPlayer) { mutableFloatStateOf(-1f) }
    LaunchedEffect(activeTrack?.id, activeTrack?.volumePercent, activeTrack?.volumeKeyframes, auVolTimeKeyMs, isPlaying, isTrackMuted) {
        val track = activeTrack ?: return@LaunchedEffect
        if (isPlaying) {
            val targetVol = if (isTrackMuted) {
                0f
            } else {
                val localAu = (latestPlayheadMs - track.startMs).coerceIn(0L, (track.endMs - track.startMs).coerceAtLeast(1L))
                val evalAuVol = VolumeKeyframeEvaluator.evaluate(track.volumeKeyframes, localAu, track.volumePercent)
                (evalAuVol / 100f).coerceIn(0f, 1f)
            }
            if (abs(targetVol - lastAppliedAuVol) > 0.005f) {
                lastAppliedAuVol = targetVol
                audioPlayer.volume = targetVol
            }
        } else {
            lastAppliedAuVol = -1f
        }
    }
}

private fun timelineToSourceMediaMs(
    clip: VideoClipSegment,
    localTimelineMs: Long,
    spanDurationMs: Long,
): Long {
    val baseDur = clip.baseDurationMs().coerceAtLeast(1L)
    if (clip.speed.mode == SpeedMode.NORMAL) {
        val spd = clip.speed.effectiveSpeedMultiplier().coerceIn(0.1f, 8f)
        return (localTimelineMs * spd).toLong().coerceIn(0L, (baseDur - 15L).coerceAtLeast(0L))
    }
    val spanDur = spanDurationMs.coerceAtLeast(1L)
    val tp = (localTimelineMs.toFloat() / spanDur.toFloat()).coerceIn(0f, 1f)
    val sp = clip.speed.sourceProgressAtTimelineProgress(tp)
    return (sp * baseDur).toLong().coerceIn(0L, (baseDur - 15L).coerceAtLeast(0L))
}

private fun sourceMediaToTimelineMs(
    clip: VideoClipSegment,
    sourceMediaMs: Long,
    spanDurationMs: Long,
): Long {
    val baseDur = clip.baseDurationMs().coerceAtLeast(1L)
    if (clip.speed.mode == SpeedMode.NORMAL) {
        val spd = clip.speed.effectiveSpeedMultiplier().coerceIn(0.1f, 8f)
        return (sourceMediaMs / spd).toLong().coerceIn(0L, spanDurationMs.coerceAtLeast(1L))
    }
    val spanDur = spanDurationMs.coerceAtLeast(1L)
    val sp = (sourceMediaMs.toFloat() / baseDur.toFloat()).coerceIn(0f, 1f)
    val tp = clip.speed.timelineProgressAtSourceProgress(sp)
    return (tp * spanDur).toLong().coerceIn(0L, spanDur)
}

private fun formatShortTime(ms: Long): String {
    val sec = (ms.coerceAtLeast(0L) / 1000L)
    return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
}

@OptIn(UnstableApi::class)
private fun buildPreviewExoPlayer(context: android.content.Context): ExoPlayer {
    val trackSelector = DefaultTrackSelector(context).apply {
        setParameters(
            buildUponParameters()
                .setMaxVideoSize(960, 540)
                .build()
        )
    }
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(500, 4_000, 150, 250)
        .build()
    return ExoPlayer.Builder(context)
        .setTrackSelector(trackSelector)
        .setLoadControl(loadControl)
        .build()
        .apply {
            repeatMode = Player.REPEAT_MODE_OFF
            setSeekParameters(SeekParameters.EXACT)
        }
}
