package com.example.ui.assistant

import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.model.TransitionType
import com.example.data.model.VelocityPreset
import com.example.domain.ai.OpenRouterClient
import com.example.domain.ai.OpenRouterModels
import com.example.domain.assistant.AssistantActionKind
import com.example.domain.assistant.AssistantActionSpec
import com.example.domain.assistant.AssistantMessage
import com.example.domain.assistant.AssistantMessageRole
import com.example.domain.assistant.AssistantPlanResult
import com.example.domain.assistant.AssistantSuggestion
import com.example.domain.assistant.LunaAssistantEngine
import com.example.domain.assistant.LunaUpscaleResult
import com.example.domain.enhancer.EnhanceResolution
import com.example.domain.enhancer.LunaEnhancerCoordinator
import com.example.domain.enhancer.SecureTokenStore
import com.example.ui.studio.StudioViewModel
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun LunaFloatingAssistantOverlay(
    viewModel: StudioViewModel,
    bottomClearanceDp: Dp,
    onNavigateEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sheetVisible by remember { mutableStateOf(false) }

    LunaDraggableFloatingOrb(
        bottomClearanceDp = bottomClearanceDp,
        onClick = { sheetVisible = true },
        modifier = modifier,
    )

    if (sheetVisible) {
        LunaAssistantBottomSheet(
            viewModel = viewModel,
            onDismiss = { sheetVisible = false },
            onNavigateEditor = onNavigateEditor,
        )
    }
}

@Composable
private fun LunaDraggableFloatingOrb(
    bottomClearanceDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val orbSize = 58.dp
        val edgePad = 14.dp
        val orbPx = with(density) { orbSize.toPx() }
        val edgePadPx = with(density) { edgePad.toPx() }
        val bottomPadPx = with(density) { bottomClearanceDp.toPx() }
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        val minX = edgePadPx
        val maxX = (widthPx - orbPx - edgePadPx).coerceAtLeast(minX)
        val minY = with(density) { 56.dp.toPx() }.coerceAtMost((heightPx - orbPx - edgePadPx).coerceAtLeast(0f))
        val maxY = (heightPx - orbPx - bottomPadPx).coerceAtLeast(minY)

        var initialized by remember { mutableStateOf(false) }
        var offsetX by remember { mutableFloatStateOf(maxX) }
        var offsetY by remember { mutableFloatStateOf(maxY) }

        LaunchedEffect(maxX, maxY, minX, minY) {
            if (!initialized) {
                offsetX = maxX
                offsetY = maxY
                initialized = true
            } else {
                offsetX = offsetX.coerceIn(minX, maxX)
                offsetY = offsetY.coerceIn(minY, maxY)
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .size(orbSize)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                CyberCyan.copy(alpha = 0.50f),
                                ElectricViolet.copy(alpha = 0.36f),
                                Color.Transparent,
                            ),
                            radius = size.minDimension * 0.92f,
                        ),
                        radius = size.minDimension * 0.92f,
                    )
                }
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    ambientColor = ElectricViolet,
                    spotColor = LunaMint,
                )
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(LunaMint, CyberCyan, ElectricViolet),
                    )
                )
                .border(
                    width = 1.4.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.72f),
                            Color.White.copy(alpha = 0.22f),
                        )
                    ),
                    shape = CircleShape,
                )
                .pointerInput(minX, maxX, minY, maxY) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX = (offsetX + dragAmount.x).coerceIn(minX, maxX)
                        offsetY = (offsetY + dragAmount.y).coerceIn(minY, maxY)
                    }
                }
                .clickable(onClick = onClick)
                .semantics { contentDescription = "Open LUNA Floating Assistant" }
                .testTag("luna_floating_assistant_button"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Canvas(modifier = Modifier.size(24.dp)) {
                    drawArc(
                        color = ObsidianBackground,
                        startAngle = -55f,
                        sweepAngle = 220f,
                        useCenter = false,
                        style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawCircle(
                        color = ObsidianBackground,
                        radius = 2.6.dp.toPx(),
                        center = Offset(size.width * 0.66f, size.height * 0.34f),
                    )
                }
                Text(
                    text = "LUNA",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    color = ObsidianBackground,
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LunaAssistantBottomSheet(
    viewModel: StudioViewModel,
    onDismiss: () -> Unit,
    onNavigateEditor: () -> Unit,
) {
    val context = LocalContext.current
    val coordinator = remember(context) { LunaEnhancerCoordinator.getInstance(context) }
    val tokenStore = coordinator.tokenStore
    val appSettings by coordinator.appSettings.collectAsStateWithLifecycle()
    val availableModels by OpenRouterClient.availableModels.collectAsStateWithLifecycle()
    val installedExtensions by viewModel.installedExtensions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    val timelineCtx = viewModel.currentAssistantContext()
    var inputText by remember { mutableStateOf("") }
    var isThinking by remember { mutableStateOf(false) }
    var thinkingLabel by remember { mutableStateOf("LUNA is checking timeline & preparing action…") }
    var showModelPicker by remember { mutableStateOf(false) }
    var showExtensionsDialog by remember { mutableStateOf(false) }

    val amAssistantLog by viewModel.amAssistantLog.collectAsStateWithLifecycle()
    var seenAmLogCount by remember { mutableIntStateOf(0) }

    val messages = remember {
        mutableStateListOf(
            AssistantMessage(
                role = AssistantMessageRole.LUNA,
                text = if (timelineCtx.activeClipHasMedia) {
                    "Ready on \"${timelineCtx.activeClipName}\". Tap AI Read XML to interpret & extend presets with free OpenRouter models, or ask for Shake, Reverse, Speed, Pre-render, Transitions, or 4K Upscale."
                } else {
                    "Hi! Pick a video clip first or tap AI Read XML to interpret & install preset effects with free OpenRouter models."
                },
            )
        )
    }

    LaunchedEffect(amAssistantLog) {
        if (amAssistantLog.size > seenAmLogCount) {
            amAssistantLog.drop(seenAmLogCount).forEach { notice ->
                messages += AssistantMessage(
                    role = AssistantMessageRole.LUNA,
                    text = notice,
                )
            }
            seenAmLogCount = amAssistantLog.size
        }
    }

    val pickAmXmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                viewModel.importXmlCcsFromUris(
                    context = context,
                    uris = uris,
                    applyLastToClip = true,
                )
            }
        },
    )

    val pickAiXmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null && !isThinking) {
                val modelId = appSettings.selectedOpenRouterModelId
                isThinking = true
                thinkingLabel = "Reading XML with $modelId…"
                messages += AssistantMessage(
                    role = AssistantMessageRole.USER,
                    text = "AI Read XML ($modelId)",
                )
                scope.launch {
                    val res = viewModel.interpretXmlWithAi(context, uri, modelId)
                    isThinking = false
                    thinkingLabel = "LUNA is checking timeline & preparing action…"
                    res.onSuccess { interpreted ->
                        val extNote = if (interpreted.newExtensions.isNotEmpty()) {
                            " Ready to install ${interpreted.newExtensions.size} new runtime effect extension(s)."
                        } else ""
                        messages += AssistantMessage(
                            role = AssistantMessageRole.LUNA,
                            text = "Interpreted \"${interpreted.fileName}\".$extNote Review and apply below.",
                            aiXmlResult = interpreted,
                        )
                    }.onFailure { err ->
                        messages += AssistantMessage(
                            role = AssistantMessageRole.LUNA,
                            text = "Could not interpret XML: ${err.message ?: "Unknown error"}",
                        )
                    }
                }
            }
        },
    )

    val pickVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                viewModel.selectVideo(context, uri)
                messages += AssistantMessage(
                    role = AssistantMessageRole.LUNA,
                    text = "Video loaded onto timeline! You can ask me to edit or upscale it right here, or jump to the Editor.",
                )
            }
        },
    )

    fun updateMessage(id: String, transform: (AssistantMessage) -> AssistantMessage) {
        val idx = messages.indexOfFirst { it.id == id }
        if (idx >= 0) {
            messages[idx] = transform(messages[idx])
        }
    }

    fun executeActionOnMessage(msgId: String, spec: AssistantActionSpec) {
        val ctx = viewModel.currentAssistantContext()
        when (spec.kind) {
            AssistantActionKind.SHAKE,
            AssistantActionKind.CATALOG_EFFECT -> {
                val key = spec.shaderKey ?: "kinetic_shake"
                val layerId = viewModel.applyAssistantCatalogEffect(
                    shaderKey = key,
                    startMs = spec.startMs,
                    endMs = spec.endMs,
                    intensity = spec.intensity,
                    secondaryParam = spec.secondaryParam,
                )
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        isUndone = false,
                        canUndo = true,
                        appliedEffectLayerId = layerId,
                        actionSpec = spec,
                        text = "Applied ${spec.title} (${(spec.intensity * 100).toInt()}%) • ${formatRangeText(spec.startMs, spec.endMs)}.",
                    )
                }
            }

            AssistantActionKind.REVERSE -> {
                if (!ctx.activeClipHasMedia) {
                    updateMessage(msgId) {
                        it.copy(
                            isPendingConfig = false,
                            text = "Please pick a video clip first before reversing.",
                        )
                    }
                    return
                }
                viewModel.toggleReverseSelectedClip(context)
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        isUndone = false,
                        canUndo = true,
                        appliedClipId = ctx.activeClipId,
                        actionSpec = spec,
                        text = "Reversing \"${ctx.activeClipName}\" cleanly end-to-start (same duration, transform reset).",
                    )
                }
            }

            AssistantActionKind.SPEED -> {
                viewModel.applyAssistantSpeed(
                    multiplier = spec.speedMultiplier,
                    velocityPreset = spec.velocityPreset,
                    curvePreset = spec.curvePreset,
                )
                val label = if (spec.velocityPreset != VelocityPreset.NONE) {
                    spec.velocityPreset.label
                } else {
                    "${String.format(Locale.US, "%.1fx", spec.speedMultiplier)} speed"
                }
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        isUndone = false,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Applied $label to \"${ctx.activeClipName}\".",
                    )
                }
            }

            AssistantActionKind.TRANSITION -> {
                val ok = viewModel.applyAssistantTransition(
                    type = spec.transitionType,
                    durationSec = spec.transitionDurationSec,
                    splitAtPlayheadIfSingle = true,
                )
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = ok,
                        isUndone = false,
                        canUndo = ok,
                        actionSpec = spec,
                        text = if (ok) {
                            "Applied ${spec.transitionType.label} transition (${String.format(Locale.US, "%.2fs", spec.transitionDurationSec)})."
                        } else {
                            "Could not apply transition — ensure the clip is long enough or add a second clip."
                        },
                    )
                }
            }

            AssistantActionKind.UPSCALE -> {
                if (!ctx.activeClipHasMedia) {
                    updateMessage(msgId) {
                        it.copy(
                            isPendingConfig = false,
                            text = "Import a video clip first to run Media3 ${spec.upscaleResolution.fullLabel} Upscale.",
                        )
                    }
                    return
                }
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isProcessingUpscale = true,
                        upscaleProgressPercent = 4,
                        actionSpec = spec,
                        text = "Upscaling \"${ctx.activeClipName}\" to ${spec.upscaleResolution.fullLabel} via Media3 Transformer…",
                    )
                }
                viewModel.upscaleActiveClipWithTransformer(
                    context = context,
                    clipId = ctx.activeClipId,
                    targetResolution = spec.upscaleResolution,
                    sharpnessStrength = spec.upscaleSharpness,
                    denoiseStrength = spec.upscaleDenoise,
                    onProgress = { pct ->
                        updateMessage(msgId) { m -> m.copy(upscaleProgressPercent = pct) }
                    },
                    onComplete = { res ->
                        res.fold(
                            onSuccess = { upRes ->
                                updateMessage(msgId) { m ->
                                    m.copy(
                                        isProcessingUpscale = false,
                                        upscaleProgressPercent = 100,
                                        isApplied = true,
                                        canUndo = true,
                                        upscaleResult = upRes,
                                        text = "Upscaled ${upRes.inputResolution} → ${upRes.outputResolution} (${upRes.targetResolution.shortLabel}). Drag the divider below to compare Before / After.",
                                    )
                                }
                            },
                            onFailure = { err ->
                                updateMessage(msgId) { m ->
                                    m.copy(
                                        isProcessingUpscale = false,
                                        text = "Upscale failed: ${err.localizedMessage ?: "Unsupported video stream"}",
                                    )
                                }
                            },
                        )
                    },
                )
            }

            AssistantActionKind.TIMESLICE -> {
                viewModel.applyNodeTimeslice()
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Applied crisp Timeslice freeze slices at playhead.",
                    )
                }
            }

            AssistantActionKind.COLOR_AUTO_ADJUST -> {
                viewModel.applySmartAutoAdjust()
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Applied Smart Auto Color & Contrast balance.",
                    )
                }
            }

            AssistantActionKind.COLOR_ADJUST_CUSTOM -> {
                viewModel.applyAssistantCustomAdjust(
                    brightnessDelta = spec.brightnessDelta,
                    contrastDelta = spec.contrastDelta,
                    saturationDelta = spec.saturationDelta,
                    warmTempDelta = spec.warmTempDelta,
                )
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Applied color tone balance to clip.",
                    )
                }
            }

            AssistantActionKind.SPLIT -> {
                viewModel.splitSelectedOrActiveClip()
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Split active clip at playhead.",
                    )
                }
            }

            AssistantActionKind.ADD_TEXT -> {
                val txt = spec.textContent.ifBlank { "LUNA EDIT" }
                viewModel.addTextOrCaption(txt, isCaption = false)
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Added text overlay \"$txt\" to the timeline.",
                    )
                }
            }

            AssistantActionKind.ZOOM_TRANSFORM -> {
                viewModel.applyAssistantZoom(spec.zoomPercent)
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Updated zoom to ${spec.zoomPercent.toInt()}%.",
                    )
                }
            }

            AssistantActionKind.RESET_TRANSFORM -> {
                viewModel.resetSelectedClipTransform()
                updateMessage(msgId) {
                    it.copy(
                        isPendingConfig = false,
                        isApplied = true,
                        canUndo = true,
                        actionSpec = spec,
                        text = "Reset transform & cleared keyframes.",
                    )
                }
            }

            AssistantActionKind.PRE_RENDER -> {
                if (!ctx.activeClipHasMedia) {
                    updateMessage(msgId) {
                        it.copy(
                            isPendingConfig = false,
                            isApplied = false,
                            text = "Pick a video clip first so I can pre-render smooth preview frames.",
                        )
                    }
                } else {
                    viewModel.preRenderPreviewCache(
                        context = context,
                        includeAllClips = appSettings.preRenderAllClipsEnabled,
                        onlySelectedClip = false,
                    )
                    updateMessage(msgId) {
                        it.copy(
                            isPendingConfig = false,
                            isApplied = true,
                            canUndo = false,
                            actionSpec = spec,
                            text = "Pre-rendering smooth proxy frames in the background. Check live progress on the Pre-render pill at the top-left of the Editor preview.",
                        )
                    }
                }
            }
        }
    }

    fun sendPrompt(rawPrompt: String) {
        val text = rawPrompt.trim()
        if (text.isBlank() || isThinking) return
        inputText = ""
        messages += AssistantMessage(role = AssistantMessageRole.USER, text = text)
        isThinking = true
        thinkingLabel = "LUNA is checking timeline & preparing action…"
        scope.launch {
            val ctx = viewModel.currentAssistantContext()
            val geminiKey = tokenStore.getRawGeminiKey()
            val result = LunaAssistantEngine.interpretPrompt(
                prompt = text,
                timelineContext = ctx,
                geminiApiKey = geminiKey,
                openRouterApiKey = OpenRouterClient.resolveConfiguredApiKey(),
                openRouterModelId = appSettings.selectedOpenRouterModelId,
            )
            isThinking = false
            when (result) {
                is AssistantPlanResult.NotAvailable -> {
                    messages += AssistantMessage(
                        role = AssistantMessageRole.LUNA,
                        text = result.replyText,
                        notAvailableSuggestions = result.suggestions,
                    )
                }

                is AssistantPlanResult.ActionPlan -> {
                    val newMsg = AssistantMessage(
                        role = AssistantMessageRole.LUNA,
                        text = result.replyText,
                        actionSpec = result.action,
                        isPendingConfig = result.shouldAskBeforeApplying,
                    )
                    messages += newMsg
                    if (!result.shouldAskBeforeApplying) {
                        executeActionOnMessage(newMsg.id, result.action)
                    }
                }
            }
        }
    }

    fun applySuggestion(suggestion: AssistantSuggestion) {
        val ctx = viewModel.currentAssistantContext()
        val endMs = ctx.activeClipEndMs.coerceAtLeast(ctx.activeClipStartMs + 600L)
        val spec = AssistantActionSpec(
            kind = suggestion.kind,
            title = suggestion.title,
            summary = suggestion.subtitle,
            shaderKey = suggestion.shaderKey,
            startMs = ctx.activeClipStartMs,
            endMs = endMs,
            intensity = 0.72f,
            speedMultiplier = suggestion.speedMultiplier ?: 1.0f,
            transitionType = suggestion.transitionType ?: TransitionType.DREAMY_FLASH,
            upscaleResolution = suggestion.resolution ?: EnhanceResolution.K4,
            needsTimeRangePrompt = suggestion.kind == AssistantActionKind.SHAKE ||
                suggestion.kind == AssistantActionKind.CATALOG_EFFECT,
            needsParamPrompt = true,
        )
        val askFirst = spec.kind == AssistantActionKind.SHAKE || spec.kind == AssistantActionKind.CATALOG_EFFECT
        val msg = AssistantMessage(
            role = AssistantMessageRole.LUNA,
            text = if (askFirst) {
                "Configure time range & intensity for ${suggestion.title}:"
            } else {
                "Applying ${suggestion.title}…"
            },
            actionSpec = spec,
            isPendingConfig = askFirst,
        )
        messages += msg
        if (!askFirst) {
            executeActionOnMessage(msg.id, spec)
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = Color.White,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.28f)),
            )
        },
        modifier = Modifier.testTag("luna_assistant_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 420.dp, max = 660.dp)
                .imePadding()
                .padding(bottom = 14.dp),
        ) {
            // Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(LunaMint, CyberCyan, ElectricViolet))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "LUNA Assistant",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = if (timelineCtx.activeClipHasMedia) {
                                "Active: ${timelineCtx.activeClipName} • ${timelineCtx.activeClipWidth}×${timelineCtx.activeClipHeight}"
                            } else {
                                "No video clip yet"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (timelineCtx.activeClipHasMedia) LunaMint else StudioAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!timelineCtx.activeClipHasMedia) {
                        OutlinedButton(
                            onClick = {
                                pickVideoLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, LunaMint.copy(alpha = 0.6f)),
                            modifier = Modifier.testTag("assistant_pick_video_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VideoLibrary,
                                contentDescription = "Pick Video",
                                tint = LunaMint,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pick Video", style = MaterialTheme.typography.labelSmall, color = LunaMint)
                        }
                    } else {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onNavigateEditor()
                            },
                            modifier = Modifier.testTag("assistant_open_editor_btn"),
                        ) {
                            Text("Editor", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close LUNA Assistant",
                            tint = Color.White.copy(alpha = 0.72f),
                        )
                    }
                }
            }

            // OpenRouter Free Model Picker + Installed Extensions Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .minimumInteractiveComponentSize()
                        .clickable { showModelPicker = true }
                        .testTag("assistant_model_selector_pill"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, CyberCyan.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (OpenRouterClient.isConfigured()) LunaMint else StudioAmber),
                            )
                            Text(
                                text = OpenRouterModels.displayLabelFor(appSettings.selectedOpenRouterModelId, availableModels),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "Select OpenRouter free model",
                                tint = CyberCyan,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { showExtensionsDialog = true }
                        .testTag("assistant_extensions_pill"),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        color = ElectricViolet.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Extension,
                                contentDescription = "Manage runtime effect extensions",
                                tint = ElectricViolet,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "${installedExtensions.size} FX ext",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // Quick Action Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = !isThinking) {
                            pickAiXmlLauncher.launch(arrayOf("text/xml", "application/xml", "*/*"))
                        }
                        .testTag("assistant_ai_read_xml_chip"),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        color = ElectricViolet.copy(alpha = 0.24f),
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, CyberCyan.copy(alpha = 0.8f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = CyberCyan,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "AI Read XML",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable {
                            pickAmXmlLauncher.launch(arrayOf("text/xml", "application/xml", "*/*"))
                        }
                        .testTag("assistant_import_am_xml_chip"),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        color = LunaMintContainer,
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, LunaMint.copy(alpha = 0.7f)),
                    ) {
                        Text(
                            text = "Import AM XML",
                            style = MaterialTheme.typography.labelSmall,
                            color = LunaMint,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { sendPrompt("Pre-render timeline") }
                        .testTag("assistant_prerender_chip"),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        color = StudioAmber.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, StudioAmber.copy(alpha = 0.65f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = StudioAmber,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Pre-render",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                listOf(
                    "Add Shake",
                    "Reverse Clip",
                    "Speed 0.5x",
                    "Add Transition",
                    "Upscale 4K",
                    "RGB Glitch",
                    "Timeslice",
                ).forEach { quick ->
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { sendPrompt(quick) },
                    ) {
                        Text(
                            text = quick,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Chat Feed
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(messages, key = { it.id }) { msg ->
                    AssistantMessageBubble(
                        message = msg,
                        timelineDurationMs = timelineCtx.totalDurationMs,
                        clipStartMs = timelineCtx.activeClipStartMs,
                        clipEndMs = timelineCtx.activeClipEndMs,
                        hasMedia = timelineCtx.activeClipHasMedia,
                        onPickVideo = {
                            pickVideoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        onApplyConfigured = { updatedSpec ->
                            executeActionOnMessage(msg.id, updatedSpec)
                        },
                        onLiveAdjustEffect = { effId, startMs, endMs, intensity, speedParam ->
                            viewModel.updateAssistantEffectRangeAndParams(
                                effectId = effId,
                                startMs = startMs,
                                endMs = endMs,
                                intensity = intensity,
                                secondaryParam = speedParam,
                                commitHistory = false,
                            )
                        },
                        onToggleAdjust = {
                            updateMessage(msg.id) { it.copy(isExpandingAdjust = !it.isExpandingAdjust) }
                        },
                        onUndo = {
                            viewModel.undo()
                            updateMessage(msg.id) {
                                it.copy(
                                    isUndone = true,
                                    isApplied = false,
                                    aiXmlApplied = false,
                                    isExpandingAdjust = false,
                                    text = "Undid ${it.actionSpec?.title ?: it.aiXmlResult?.presetName ?: "action"}.",
                                )
                            }
                        },
                        onSelectSuggestion = { suggestion ->
                            applySuggestion(suggestion)
                        },
                        onApplyAiXml = {
                            val res = msg.aiXmlResult
                            if (res != null) {
                                val summary = viewModel.applyAiXmlResult(context, res)
                                updateMessage(msg.id) {
                                    it.copy(
                                        aiXmlApplied = true,
                                        isApplied = true,
                                        isUndone = false,
                                        canUndo = true,
                                        text = summary,
                                    )
                                }
                            }
                        },
                        onPreRenderNow = {
                            viewModel.preRenderPreviewCache(
                                context = context,
                                includeAllClips = appSettings.preRenderAllClipsEnabled,
                                onlySelectedClip = false,
                            )
                        },
                    )
                }

                if (isThinking) {
                    item(key = "luna_thinking") {
                        Surface(
                            color = ObsidianSurfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.padding(end = 48.dp),
                        ) {
                            Text(
                                text = thinkingLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = CyberCyan,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }

            // Bottom Prompt Input Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "Ask LUNA (e.g. add shake, reverse, 0.5x speed, upscale 4K)…",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyberCyan,
                        unfocusedBorderColor = OutlineSubtle,
                        focusedContainerColor = ObsidianSurfaceContainer,
                        unfocusedContainerColor = ObsidianSurfaceContainer,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendPrompt(inputText) }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("assistant_prompt_input"),
                )

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (inputText.isNotBlank() && !isThinking) {
                                Brush.linearGradient(listOf(LunaMint, CyberCyan, ElectricViolet))
                            } else {
                                Brush.linearGradient(listOf(ObsidianSurfaceHigh, ObsidianSurfaceHigh))
                            }
                        )
                        .clickable(enabled = inputText.isNotBlank() && !isThinking) {
                            sendPrompt(inputText)
                        }
                        .testTag("assistant_send_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send command to LUNA Assistant",
                        tint = if (inputText.isNotBlank() && !isThinking) ObsidianBackground else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    if (showModelPicker) {
        OpenRouterModelPickerSheet(
            selectedModelId = appSettings.selectedOpenRouterModelId,
            onSelectModel = { modelId ->
                coordinator.setSelectedOpenRouterModel(modelId)
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false },
        )
    }

    if (showExtensionsDialog) {
        InstalledExtensionsDialog(
            extensions = installedExtensions,
            onRemove = { id -> viewModel.removeInstalledExtension(id) },
            onDismiss = { showExtensionsDialog = false },
        )
    }
}

@Composable
private fun AssistantMessageBubble(
    message: AssistantMessage,
    timelineDurationMs: Long,
    clipStartMs: Long,
    clipEndMs: Long,
    hasMedia: Boolean,
    onPickVideo: () -> Unit,
    onApplyConfigured: (AssistantActionSpec) -> Unit,
    onLiveAdjustEffect: (effectId: String, startMs: Long, endMs: Long, intensity: Float, speed: Float) -> Unit,
    onToggleAdjust: () -> Unit,
    onUndo: () -> Unit,
    onSelectSuggestion: (AssistantSuggestion) -> Unit,
    onApplyAiXml: () -> Unit = {},
    onPreRenderNow: () -> Unit = {},
) {
    if (message.role == AssistantMessageRole.USER) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Surface(
                color = LunaMintContainer,
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, LunaMint.copy(alpha = 0.45f)),
                modifier = Modifier.padding(start = 52.dp),
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        return
    }

    Surface(
        color = ObsidianSurfaceContainer,
        shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = when {
                message.notAvailableSuggestions.isNotEmpty() -> StudioAmber.copy(alpha = 0.45f)
                message.isApplied -> LunaMint.copy(alpha = 0.45f)
                else -> OutlineSubtle
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 24.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
            )

            // 1. Live Upscale Progress
            if (message.isProcessingUpscale) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { (message.upscaleProgressPercent / 100f).coerceIn(0f, 1f) },
                        color = CyberCyan,
                        trackColor = ObsidianBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                    )
                    Text(
                        text = "Media3 GPU Enhance & Upscale: ${message.upscaleProgressPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyberCyan,
                    )
                }
            }

            // 2. Real Upscale Before / After Compare Stage
            val upscaleResult = message.upscaleResult
            if (upscaleResult != null) {
                LunaUpscaleBeforeAfterCard(result = upscaleResult)
            }

            // 2b. AI XML Preset Interpretation Card
            val aiXmlResult = message.aiXmlResult
            if (aiXmlResult != null) {
                AiXmlInterpretationCard(
                    result = aiXmlResult,
                    isApplied = message.aiXmlApplied,
                    onApplyAndInstall = onApplyAiXml,
                )
            }

            // 3. Pending Configurator OR Inline "Adjust" Sliders
            val spec = message.actionSpec
            if (spec != null && (message.isPendingConfig || message.isExpandingAdjust)) {
                AssistantActionConfigurator(
                    initialSpec = spec,
                    timelineDurationMs = timelineDurationMs,
                    clipStartMs = clipStartMs,
                    clipEndMs = clipEndMs,
                    hasMedia = hasMedia,
                    isAdjustingExisting = message.isExpandingAdjust && message.appliedEffectLayerId != null,
                    appliedEffectId = message.appliedEffectLayerId,
                    onPickVideo = onPickVideo,
                    onLiveAdjustEffect = onLiveAdjustEffect,
                    onApply = onApplyConfigured,
                    onCloseAdjust = onToggleAdjust,
                )
            }

            // 4. Not Available Yet + 3 Closest Real Suggestions
            if (message.notAvailableSuggestions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.notAvailableSuggestions.forEach { sug ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianSurfaceHigh)
                                .border(1.dp, OutlineSubtle, RoundedCornerShape(12.dp))
                                .clickable { onSelectSuggestion(sug) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sug.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = sug.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = LunaMint.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = "Apply",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = LunaMint,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 5. Undo / Adjust Buttons on Applied Actions
            if (message.isApplied && !message.isUndone && message.canUndo) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onUndo,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                        modifier = Modifier.testTag("assistant_undo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Undo", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }

                    if (spec != null && supportsLiveAdjust(spec.kind)) {
                        OutlinedButton(
                            onClick = onToggleAdjust,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, CyberCyan.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("assistant_adjust_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Adjust",
                                tint = CyberCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (message.isExpandingAdjust) "Hide Adjust" else "Adjust",
                                style = MaterialTheme.typography.labelMedium,
                                color = CyberCyan,
                            )
                        }
                    }

                    if (message.aiXmlApplied && hasMedia) {
                        OutlinedButton(
                            onClick = onPreRenderNow,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, StudioAmber.copy(alpha = 0.65f)),
                            modifier = Modifier.testTag("assistant_post_xml_prerender_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = "Pre-render smooth preview",
                                tint = StudioAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pre-render", style = MaterialTheme.typography.labelMedium, color = StudioAmber)
                        }
                    }
                }
            }
        }
    }
}

private fun supportsLiveAdjust(kind: AssistantActionKind): Boolean =
    kind == AssistantActionKind.SHAKE ||
        kind == AssistantActionKind.CATALOG_EFFECT ||
        kind == AssistantActionKind.SPEED ||
        kind == AssistantActionKind.TRANSITION ||
        kind == AssistantActionKind.UPSCALE

@Composable
private fun AssistantActionConfigurator(
    initialSpec: AssistantActionSpec,
    timelineDurationMs: Long,
    clipStartMs: Long,
    clipEndMs: Long,
    hasMedia: Boolean,
    isAdjustingExisting: Boolean,
    appliedEffectId: String?,
    onPickVideo: () -> Unit,
    onLiveAdjustEffect: (effectId: String, startMs: Long, endMs: Long, intensity: Float, speed: Float) -> Unit,
    onApply: (AssistantActionSpec) -> Unit,
    onCloseAdjust: () -> Unit,
) {
    val maxTimeline = timelineDurationMs.coerceAtLeast(1_000L)
    var startMs by remember(initialSpec) { mutableLongStateOf(initialSpec.startMs.coerceIn(0L, (maxTimeline - 300L).coerceAtLeast(0L))) }
    var endMs by remember(initialSpec) { mutableLongStateOf(initialSpec.endMs.coerceIn(startMs + 300L, maxTimeline)) }
    var intensity by remember(initialSpec) { mutableFloatStateOf(initialSpec.intensity.coerceIn(0.15f, 1.0f)) }
    var speedParam by remember(initialSpec) { mutableFloatStateOf(initialSpec.secondaryParam.coerceIn(0.1f, 1.0f)) }
    var clipSpeedMul by remember(initialSpec) { mutableFloatStateOf(initialSpec.speedMultiplier.coerceIn(0.2f, 4.0f)) }
    var selectedVelocity by remember(initialSpec) { mutableStateOf(initialSpec.velocityPreset) }
    var selectedTransition by remember(initialSpec) { mutableStateOf(initialSpec.transitionType) }
    var transitionDur by remember(initialSpec) { mutableFloatStateOf(initialSpec.transitionDurationSec.coerceIn(0.1f, 0.8f)) }
    var selectedResolution by remember(initialSpec) { mutableStateOf(initialSpec.upscaleResolution) }
    var upscaleSharpen by remember(initialSpec) { mutableStateOf(initialSpec.upscaleSharpness.toFloat()) }

    fun pushLiveIfEditing() {
        if (isAdjustingExisting && appliedEffectId != null) {
            onLiveAdjustEffect(appliedEffectId, startMs, endMs, intensity, speedParam)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurfaceHigh)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (initialSpec.kind) {
            AssistantActionKind.SHAKE,
            AssistantActionKind.CATALOG_EFFECT -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Time Range: ${formatRangeText(startMs, endMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyberCyan,
                    )
                    TextButton(
                        onClick = {
                            startMs = clipStartMs.coerceIn(0L, (maxTimeline - 300L).coerceAtLeast(0L))
                            endMs = clipEndMs.coerceIn(startMs + 300L, maxTimeline)
                            pushLiveIfEditing()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("Full Clip", style = MaterialTheme.typography.labelSmall, color = LunaMint)
                    }
                }
                RangeSlider(
                    value = (startMs / 1000f)..(endMs / 1000f),
                    onValueChange = { range ->
                        val s = (range.start * 1000f).roundToLong().coerceIn(0L, (maxTimeline - 300L).coerceAtLeast(0L))
                        val e = (range.endInclusive * 1000f).roundToLong().coerceIn(s + 300L, maxTimeline)
                        startMs = s
                        endMs = e
                        pushLiveIfEditing()
                    },
                    valueRange = 0f..(maxTimeline / 1000f).coerceAtLeast(1.0f),
                    colors = SliderDefaults.colors(
                        thumbColor = LunaMint,
                        activeTrackColor = LunaMint,
                    ),
                    modifier = Modifier.testTag("assistant_range_slider"),
                )

                Text(
                    text = "${initialSpec.title} Intensity: ${(intensity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                )
                Slider(
                    value = intensity,
                    onValueChange = {
                        intensity = it
                        pushLiveIfEditing()
                    },
                    valueRange = 0.15f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = CyberCyan, activeTrackColor = CyberCyan),
                    modifier = Modifier.testTag("assistant_intensity_slider"),
                )

                if (initialSpec.kind == AssistantActionKind.SHAKE) {
                    Text(
                        text = "Shake Speed: ${(speedParam * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                    Slider(
                        value = speedParam,
                        onValueChange = {
                            speedParam = it
                            pushLiveIfEditing()
                        },
                        valueRange = 0.15f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = ElectricViolet, activeTrackColor = ElectricViolet),
                    )
                }

                Button(
                    onClick = {
                        if (isAdjustingExisting) {
                            onCloseAdjust()
                        } else {
                            onApply(
                                initialSpec.copy(
                                    startMs = startMs,
                                    endMs = endMs,
                                    intensity = intensity,
                                    secondaryParam = speedParam,
                                )
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_apply_button"),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isAdjustingExisting) "Done Adjusting" else "Apply ${initialSpec.title}",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            AssistantActionKind.SPEED -> {
                Text(
                    text = if (selectedVelocity != VelocityPreset.NONE) {
                        "Curve: ${selectedVelocity.label}"
                    } else {
                        "Speed: ${String.format(Locale.US, "%.1fx", clipSpeedMul)}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = CyberCyan,
                )
                Slider(
                    value = clipSpeedMul,
                    onValueChange = {
                        clipSpeedMul = it
                        selectedVelocity = VelocityPreset.NONE
                    },
                    valueRange = 0.2f..4.0f,
                    colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(0.5f, 1.0f, 1.5f, 2.0f).forEach { mul ->
                        FilterChip(
                            selected = selectedVelocity == VelocityPreset.NONE && abs(clipSpeedMul - mul) < 0.08f,
                            onClick = {
                                clipSpeedMul = mul
                                selectedVelocity = VelocityPreset.NONE
                            },
                            label = { Text("${mul}x") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                    FilterChip(
                        selected = selectedVelocity == VelocityPreset.AUTO_VELOCITY,
                        onClick = { selectedVelocity = VelocityPreset.AUTO_VELOCITY },
                        label = { Text("Velocity") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LunaMintContainer,
                            selectedLabelColor = LunaMint,
                        ),
                    )
                    FilterChip(
                        selected = selectedVelocity == VelocityPreset.HERO_DROP,
                        onClick = { selectedVelocity = VelocityPreset.HERO_DROP },
                        label = { Text("Hero Drop") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LunaMintContainer,
                            selectedLabelColor = LunaMint,
                        ),
                    )
                }
                Button(
                    onClick = {
                        onApply(
                            initialSpec.copy(
                                speedMultiplier = clipSpeedMul,
                                velocityPreset = selectedVelocity,
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Apply Speed", fontWeight = FontWeight.Bold)
                }
            }

            AssistantActionKind.TRANSITION -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TransitionType.entries.filter { it != TransitionType.NONE }.forEach { tr ->
                        FilterChip(
                            selected = selectedTransition == tr,
                            onClick = { selectedTransition = tr },
                            label = { Text(tr.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                }
                Text(
                    text = "Transition Duration: ${String.format(Locale.US, "%.2fs", transitionDur)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyberCyan,
                )
                Slider(
                    value = transitionDur,
                    onValueChange = { transitionDur = it },
                    valueRange = 0.1f..0.8f,
                    colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
                )
                Button(
                    onClick = {
                        onApply(
                            initialSpec.copy(
                                transitionType = selectedTransition,
                                transitionDurationSec = transitionDur,
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (initialSpec.needsSplitForTransition) {
                            "Split Clip & Add ${selectedTransition.label}"
                        } else {
                            "Apply ${selectedTransition.label}"
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            AssistantActionKind.UPSCALE -> {
                Text(
                    text = "Target Resolution (Media3 Transformer)",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyberCyan,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EnhanceResolution.entries.forEach { res ->
                        FilterChip(
                            selected = selectedResolution == res,
                            onClick = { selectedResolution = res },
                            label = { Text(res.shortLabel, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                }
                Text(
                    text = "AI Sharpen & Clarity: ${upscaleSharpen.roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
                Slider(
                    value = upscaleSharpen,
                    onValueChange = { upscaleSharpen = it },
                    valueRange = 20f..100f,
                    colors = SliderDefaults.colors(thumbColor = CyberCyan, activeTrackColor = CyberCyan),
                )
                Button(
                    onClick = {
                        if (!hasMedia) {
                            onPickVideo()
                        } else {
                            onApply(
                                initialSpec.copy(
                                    upscaleResolution = selectedResolution,
                                    upscaleSharpness = upscaleSharpen.roundToInt(),
                                )
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasMedia) CyberCyan else LunaMint,
                        contentColor = ObsidianBackground,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_upscale_start_btn"),
                ) {
                    Text(
                        text = if (hasMedia) "Upscale to ${selectedResolution.shortLabel}" else "Pick Video First",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            else -> Unit
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun LunaUpscaleBeforeAfterCard(result: LunaUpscaleResult) {
    val context = LocalContext.current
    val beforePlayer = remember(result.beforeUriString) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            setMediaItem(MediaItem.fromUri(Uri.parse(result.beforeUriString)))
            prepare()
        }
    }
    val afterPlayer = remember(result.afterUriString) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            setMediaItem(MediaItem.fromUri(Uri.parse(result.afterUriString)))
            prepare()
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var positionMs by remember { mutableLongStateOf(0L) }
    val durationMs = result.durationMs.coerceAtLeast(1_000L)

    DisposableEffect(beforePlayer, afterPlayer) {
        onDispose {
            beforePlayer.release()
            afterPlayer.release()
        }
    }

    LaunchedEffect(isPlaying, afterPlayer) {
        while (isPlaying) {
            positionMs = afterPlayer.currentPosition.coerceIn(0L, durationMs)
            val drift = abs(beforePlayer.currentPosition - positionMs)
            if (drift > 110L) {
                beforePlayer.seekTo(positionMs)
            }
            delay(80L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianBackground)
            .border(1.dp, CyberCyan.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black),
        ) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx().coerceAtLeast(1f) }
            val dividerX = splitRatio * widthPx

            // Layer 1 (Right / Full): AFTER Upscaled
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        afterPlayer.setVideoTextureView(this)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Layer 2 (Left Clipped): BEFORE Original
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(splitRatio.coerceIn(0.04f, 0.96f))
                    .clipToBounds(),
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                widthPx.roundToInt(),
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            beforePlayer.setVideoTextureView(this)
                        }
                    },
                    update = { tv ->
                        if (tv.layoutParams.width != widthPx.roundToInt()) {
                            tv.layoutParams = tv.layoutParams.apply { width = widthPx.roundToInt() }
                        }
                    },
                    modifier = Modifier.fillMaxHeight(),
                )
            }

            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            ) {
                Text(
                    text = "BEFORE (${result.inputResolution})",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }

            Surface(
                color = CyberCyan,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            ) {
                Text(
                    text = "AFTER (${result.outputResolution})",
                    style = MaterialTheme.typography.labelSmall,
                    color = ObsidianBackground,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val x = splitRatio * size.width
                drawLine(
                    color = Color.White,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 3f,
                )
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset((dividerX - 18f).roundToInt(), 0) }
                    .align(Alignment.CenterStart)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(CyberCyan)
                    .border(2.dp, Color.White, CircleShape)
                    .pointerInput(widthPx) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            splitRatio = (splitRatio + dragAmount / widthPx).coerceIn(0.05f, 0.95f)
                        }
                    }
                    .testTag("assistant_upscale_compare_handle"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.SwapHoriz,
                    contentDescription = "Drag to compare Before and After",
                    tint = ObsidianBackground,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (isPlaying) {
                        beforePlayer.pause()
                        afterPlayer.pause()
                        isPlaying = false
                    } else {
                        beforePlayer.seekTo(positionMs)
                        afterPlayer.seekTo(positionMs)
                        beforePlayer.play()
                        afterPlayer.play()
                        isPlaying = true
                    }
                },
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = "Play or pause upscale compare",
                    tint = LunaMint,
                )
            }
            Slider(
                value = positionMs.toFloat(),
                onValueChange = { next ->
                    val target = next.toLong().coerceIn(0L, durationMs)
                    positionMs = target
                    beforePlayer.seekTo(target)
                    afterPlayer.seekTo(target)
                },
                valueRange = 0f..durationMs.toFloat(),
                colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${result.targetResolution.shortLabel} HDR",
                style = MaterialTheme.typography.labelSmall,
                color = CyberCyan,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun formatRangeText(startMs: Long, endMs: Long): String =
    String.format(Locale.US, "%.1fs – %.1fs", startMs / 1000f, endMs / 1000f)
