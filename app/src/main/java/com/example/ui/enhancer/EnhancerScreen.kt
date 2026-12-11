package com.example.ui.enhancer

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.domain.enhancer.EnhanceInterpolation
import com.example.domain.enhancer.EnhancePreset
import com.example.domain.enhancer.EnhanceQueueItem
import com.example.domain.enhancer.EnhanceQueueStatus
import com.example.domain.enhancer.EnhanceResolution
import com.example.domain.enhancer.EnhancedProjectRecord
import com.example.domain.enhancer.EnhancerComputeMode
import com.example.domain.enhancer.EnhancerPreCheck
import com.example.domain.enhancer.EnhancerPresets
import com.example.domain.enhancer.LunaEnhancerCoordinator
import com.example.domain.enhancer.huggingface_config
import com.example.ui.home.LunaGlowIconBadge
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianSurfaceLow
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun EnhancerScreen(
    coordinator: LunaEnhancerCoordinator,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSendToTimeline: (Uri) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val appSettings by coordinator.appSettings.collectAsStateWithLifecycle()
    val hasToken by coordinator.hasToken.collectAsStateWithLifecycle()
    val maskedToken by coordinator.maskedToken.collectAsStateWithLifecycle()
    val selectedUri by coordinator.selectedSourceUri.collectAsStateWithLifecycle()
    val selectedName by coordinator.selectedSourceName.collectAsStateWithLifecycle()
    val selectedInfo by coordinator.selectedSourceInfo.collectAsStateWithLifecycle()
    val settings by coordinator.enhanceSettings.collectAsStateWithLifecycle()
    val activeResult by coordinator.activeResult.collectAsStateWithLifecycle()
    val queue by coordinator.queue.collectAsStateWithLifecycle()
    val isQueueRunning by coordinator.isQueueRunning.collectAsStateWithLifecycle()
    val savedProjects by coordinator.savedProjects.collectAsStateWithLifecycle()
    val feedback by coordinator.statusFeedback.collectAsStateWithLifecycle()

    LaunchedEffect(feedback) {
        feedback?.let {
            onShowMessage(it)
            coordinator.clearStatusFeedback()
        }
    }

    var selectedSubTab by remember { mutableIntStateOf(0) } // 0 = Controls, 1 = Batch Queue, 2 = Projects
    var showConsentDialog by remember { mutableStateOf(false) }
    var pendingSplitCloud60s by remember { mutableStateOf(false) }
    var showOver60sDialog by remember { mutableStateOf<Long?>(null) }
    var showMissingTokenDialog by remember { mutableStateOf(false) }

    var pendingExportRecord by remember { mutableStateOf<EnhancedProjectRecord?>(null) }
    val exportMp4Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
        onResult = { destUri ->
            val rec = pendingExportRecord
            pendingExportRecord = null
            if (destUri != null && rec != null) {
                scope.launch {
                    val res = coordinator.exportEnhancedVideoToUri(rec, destUri)
                    onShowMessage(
                        if (res.isSuccess) "Exported enhanced MP4 successfully"
                        else res.exceptionOrNull()?.message ?: "Export failed"
                    )
                }
            }
        },
    )

    val singleVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                coordinator.selectSourceVideo(uri)
            }
        },
    )

    val batchVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                coordinator.addMultipleVideosToQueue(uris)
                selectedSubTab = 1
            }
        },
    )

    val isCloudMode = appSettings.mode == EnhancerComputeMode.CLOUD_HF

    fun launchEnhanceFlow() {
        when (val check = coordinator.checkSingleEnhanceLaunch()) {
            EnhancerPreCheck.NoVideoSelected -> {
                singleVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            EnhancerPreCheck.MissingToken -> {
                showMissingTokenDialog = true
            }
            is EnhancerPreCheck.Exceeds60s -> {
                showOver60sDialog = check.durationSec
            }
            EnhancerPreCheck.Ready -> {
                if (isCloudMode) {
                    pendingSplitCloud60s = false
                    showConsentDialog = true
                } else {
                    coordinator.enqueueCurrentVideo(
                        modeOverride = EnhancerComputeMode.ON_DEVICE,
                        splitCloud60s = false,
                        startImmediately = true,
                    )
                    selectedSubTab = 1
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground),
    ) {
        // Top Header
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(ObsidianSurfaceLow, ObsidianBackground)
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }
                    LunaGlowIconBadge(
                        colors = if (isCloudMode) listOf(CyberCyan, LunaMint) else listOf(LunaMint, CyberCyan),
                        size = 36.dp,
                        glowAlpha = 0.35f,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "LUNA Enhancer",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (isCloudMode) "Hugging Face Cloud AI" else "On-Device GPU Engine",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCloudMode) CyberCyan else LunaMint,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        color = LunaMint.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .border(1.dp, LunaMint.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .clickable {
                                singleVideoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = LunaMint, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (selectedUri == null) "Pick Video" else "Change",
                                style = MaterialTheme.typography.labelMedium,
                                color = LunaMint,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("enhancer_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "LUNA Enhancer Settings",
                            tint = Color.White,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            )
        }

        // Top Mode Switcher: [ON-DEVICE | CLOUD AI - HUGGING FACE]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianSurfaceLow)
                .border(
                    1.dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f))),
                    RoundedCornerShape(16.dp),
                )
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EnhancerComputeMode.entries.forEach { mode ->
                val selected = appSettings.mode == mode
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected && mode == EnhancerComputeMode.CLOUD_HF) {
                                Brush.linearGradient(listOf(CyberCyan.copy(alpha = 0.24f), ElectricViolet.copy(alpha = 0.22f)))
                            } else if (selected) {
                                Brush.linearGradient(listOf(LunaMintContainer, LunaMint.copy(alpha = 0.20f)))
                            } else {
                                Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                            }
                        )
                        .border(
                            width = 1.dp,
                            color = when {
                                selected && mode == EnhancerComputeMode.CLOUD_HF -> CyberCyan.copy(alpha = 0.75f)
                                selected -> LunaMint.copy(alpha = 0.75f)
                                else -> Color.Transparent
                            },
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { coordinator.setComputeMode(mode) }
                        .padding(vertical = 9.dp, horizontal = 8.dp)
                        .testTag("enhancer_mode_toggle_${mode.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (mode == EnhancerComputeMode.CLOUD_HF) Icons.Filled.Cloud else Icons.Filled.Memory,
                        contentDescription = null,
                        tint = if (selected) Color.White else Color(0xFFA0A7C0),
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) Color.White else Color(0xFFA0A7C0),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Main Scrollable Workspace
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            // No-token guard banner when in Cloud AI mode
            if (isCloudMode && !hasToken) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(StudioAmber.copy(alpha = 0.14f))
                            .border(1.dp, StudioAmber.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = StudioAmber, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Add Hugging Face Token to unlock Cloud AI",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(huggingface_config.HF_TOKENS_URL))
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("How to get free token?", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = onOpenSettings,
                                colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = ObsidianBackground),
                                modifier = Modifier.weight(0.75f),
                            ) {
                                Text("Add Token", maxLines = 1, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = { coordinator.setComputeMode(EnhancerComputeMode.ON_DEVICE) },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Text("Use On-Device Enhance instead", color = LunaMint, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Live active Cloud / On-Device status card (always visible regardless of active sub-tab)
            val activeQueueItem = queue.firstOrNull { !it.status.isTerminal && it.status != EnhanceQueueStatus.QUEUED }
            if (activeQueueItem != null) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianSurfaceContainer)
                            .border(
                                1.dp,
                                if (activeQueueItem.mode == EnhancerComputeMode.CLOUD_HF) CyberCyan.copy(alpha = 0.7f) else LunaMint.copy(alpha = 0.7f),
                                RoundedCornerShape(14.dp),
                            )
                            .padding(12.dp)
                            .testTag("enhancer_live_status_card"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${activeQueueItem.status.displayLabel} • ${activeQueueItem.progressPercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (activeQueueItem.mode == EnhancerComputeMode.CLOUD_HF) CyberCyan else LunaMint,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(
                                onClick = { coordinator.cancelActiveProcessing() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text("Cancel", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { (activeQueueItem.progressPercent / 100f).coerceIn(0f, 1f) },
                            color = if (activeQueueItem.mode == EnhancerComputeMode.CLOUD_HF) CyberCyan else LunaMint,
                            trackColor = ObsidianSurfaceHigh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = activeQueueItem.fallbackBanner ?: activeQueueItem.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeQueueItem.fallbackBanner != null) StudioAmber else Color(0xFFDDE2F2),
                        )
                    }
                }
            }

            // Preview / Before-After Divider Stage
            item {
                val result = activeResult
                when {
                    result != null -> {
                        SplitComparePlayerStage(
                            record = result,
                            onSendToTimeline = { onSendToTimeline(Uri.parse(result.enhancedUriString)) },
                            onExportMp4 = {
                                pendingExportRecord = result
                                val base = result.name.substringBeforeLast('.').ifBlank { "luna_enhanced" }
                                exportMp4Launcher.launch("${base}_luna.mp4")
                            },
                        )
                    }
                    selectedUri != null -> {
                        SelectedSourcePreviewCard(
                            name = selectedName,
                            info = selectedInfo,
                            isCloudMode = isCloudMode,
                            spaceId = appSettings.spaceId,
                            maskedToken = maskedToken,
                            onChangeVideo = {
                                singleVideoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                        )
                    }
                    else -> {
                        EmptyVideoPickStage(
                            onPickSingle = {
                                singleVideoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            onPickBatch = { batchVideoPicker.launch(arrayOf("video/*")) },
                        )
                    }
                }
            }

            // Sub-tab Bar: Controls | Batch Queue | Projects
            item {
                TabRow(
                    selectedTabIndex = selectedSubTab,
                    containerColor = ObsidianSurface,
                    contentColor = LunaMint,
                ) {
                    Tab(
                        selected = selectedSubTab == 0,
                        onClick = { selectedSubTab = 0 },
                        text = { Text("Controls", style = MaterialTheme.typography.labelMedium) },
                    )
                    Tab(
                        selected = selectedSubTab == 1,
                        onClick = { selectedSubTab = 1 },
                        text = { Text("Batch Queue (${queue.size})", style = MaterialTheme.typography.labelMedium) },
                    )
                    Tab(
                        selected = selectedSubTab == 2,
                        onClick = { selectedSubTab = 2 },
                        text = { Text("Projects (${savedProjects.size})", style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }

            when (selectedSubTab) {
                0 -> {
                    // Presets Row
                    item {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Text(
                                text = "One-Tap Presets",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(EnhancerPresets.ALL, key = { it.id }) { preset ->
                                    PresetCard(
                                        preset = preset,
                                        selected = settings.presetId == preset.id,
                                        onClick = { coordinator.applyPreset(preset) },
                                    )
                                }
                            }
                        }
                    }

                    // Primary Action Row
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { launchEnhanceFlow() },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = ObsidianBackground,
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        Brush.linearGradient(
                                            if (isCloudMode) listOf(CyberCyan, LunaMint) else listOf(LunaMint, CyberCyan)
                                        )
                                    )
                                    .testTag("enhance_primary_button"),
                            ) {
                                Icon(
                                    imageVector = if (isCloudMode) Icons.Filled.Cloud else Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isCloudMode) "ENHANCE WITH CLOUD AI" else "ENHANCE ON-DEVICE",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    coordinator.enqueueCurrentVideo(
                                        modeOverride = appSettings.mode,
                                        splitCloud60s = true,
                                        startImmediately = false,
                                    )
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(50.dp)
                                    .testTag("add_to_queue_button"),
                            ) {
                                Icon(Icons.Filled.Queue, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("+ Queue")
                            }
                        }
                    }

                    // Sliders
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow)))
                                .border(
                                    1.dp,
                                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.06f))),
                                    RoundedCornerShape(20.dp),
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            EnhancerSliderRow(
                                label = "AI Denoise",
                                value = settings.denoise,
                                onChange = { v -> coordinator.updateEnhanceSettings { it.copy(presetId = "custom", denoise = v) } },
                            )
                            EnhancerSliderRow(
                                label = "AI Sharpen",
                                value = settings.sharpen,
                                onChange = { v -> coordinator.updateEnhanceSettings { it.copy(presetId = "custom", sharpen = v) } },
                            )
                            EnhancerSliderRow(
                                label = "Color Restoration",
                                value = settings.colorRestore,
                                onChange = { v -> coordinator.updateEnhanceSettings { it.copy(presetId = "custom", colorRestore = v) } },
                            )
                            EnhancerSliderRow(
                                label = "Motion Deblur",
                                value = settings.motionDeblur,
                                onChange = { v -> coordinator.updateEnhanceSettings { it.copy(presetId = "custom", motionDeblur = v) } },
                            )
                        }
                    }

                    // Upscaling & Frame Interpolation & Toggles
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow)))
                                .border(
                                    1.dp,
                                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.06f))),
                                    RoundedCornerShape(20.dp),
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "AI Upscaling Target",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                EnhanceResolution.entries.forEach { res ->
                                    val selected = settings.resolution == res
                                    FilterChip(
                                        selected = selected,
                                        onClick = { coordinator.updateEnhanceSettings { it.copy(presetId = "custom", resolution = res) } },
                                        label = { Text(res.shortLabel, style = MaterialTheme.typography.labelSmall) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = LunaMintContainer,
                                            selectedLabelColor = LunaMint,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            Text(
                                text = "Frame Interpolation (Duration Preserved)",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                EnhanceInterpolation.entries.forEach { interp ->
                                    val selected = settings.interpolation == interp
                                    FilterChip(
                                        selected = selected,
                                        onClick = { coordinator.updateEnhanceSettings { it.copy(presetId = "custom", interpolation = interp) } },
                                        label = {
                                            Text(
                                                text = if (interp == EnhanceInterpolation.ORIGINAL) "Orig" else interp.label,
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = LunaMintContainer,
                                            selectedLabelColor = LunaMint,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Face Recovery", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                    Text(
                                        text = if (isCloudMode) "Uses GFPGAN Space (skips gracefully if no face)" else "Face Detector + skin micro-clarity",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = settings.faceRecovery,
                                    onCheckedChange = { checked ->
                                        coordinator.updateEnhanceSettings { it.copy(presetId = "custom", faceRecovery = checked) }
                                    },
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("AI Slow Motion Smoothness", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                    Text(
                                        text = if (isCloudMode) "RIFE motion blending (duration matches source)" else "High-rate smooth frame cadence",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = settings.slowMotion,
                                    onCheckedChange = { checked ->
                                        coordinator.updateEnhanceSettings {
                                            it.copy(
                                                presetId = "custom",
                                                slowMotion = checked,
                                                interpolation = if (checked && it.interpolation == EnhanceInterpolation.ORIGINAL) {
                                                    EnhanceInterpolation.FPS_60
                                                } else it.interpolation,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                1 -> {
                    // Batch Queue Tab
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { batchVideoPicker.launch(arrayOf("video/*")) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Clips")
                            }
                            Button(
                                onClick = {
                                    if (isQueueRunning) {
                                        coordinator.cancelActiveProcessing()
                                    } else {
                                        val queuedCloudNoToken = queue.any {
                                            it.status == EnhanceQueueStatus.QUEUED && it.mode == EnhancerComputeMode.CLOUD_HF
                                        } && !hasToken
                                        if (queuedCloudNoToken) {
                                            showMissingTokenDialog = true
                                        } else {
                                            coordinator.startBatchQueueIfIdle()
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isQueueRunning) MaterialTheme.colorScheme.error else LunaMint,
                                    contentColor = if (isQueueRunning) Color.White else ObsidianBackground,
                                ),
                                modifier = Modifier.weight(1.1f),
                            ) {
                                Text(if (isQueueRunning) "Cancel Active" else "Process Queue", fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { coordinator.clearCompletedQueueItems() }) {
                                Text("Clear")
                            }
                        }
                    }

                    if (queue.isEmpty()) {
                        item {
                            Text(
                                text = "Batch Queue is empty. Add multiple clips to process them sequentially on Hugging Face or On-Device GPU.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    } else {
                        items(queue, key = { it.id }) { qItem ->
                            QueueItemCard(
                                item = qItem,
                                onViewProject = { projId ->
                                    savedProjects.firstOrNull { it.id == projId }?.let {
                                        coordinator.selectProjectAsActive(it)
                                    }
                                },
                                onRemove = { coordinator.removeQueueItem(qItem.id) },
                            )
                        }
                    }
                }

                2 -> {
                    // Saved Enhancer Projects History
                    if (savedProjects.isEmpty()) {
                        item {
                            Text(
                                text = "No enhanced videos yet. Run an On-Device or Hugging Face enhancement above and your results will stay saved here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    } else {
                        items(savedProjects, key = { it.id }) { rec ->
                            EnhancedProjectHistoryCard(
                                record = rec,
                                onPreview = { coordinator.selectProjectAsActive(rec) },
                                onSendToTimeline = { onSendToTimeline(Uri.parse(rec.enhancedUriString)) },
                                onExport = {
                                    pendingExportRecord = rec
                                    val base = rec.name.substringBeforeLast('.').ifBlank { "luna_enhanced" }
                                    exportMp4Launcher.launch("${base}_luna.mp4")
                                },
                                onDelete = { coordinator.tokenStore.deleteProjectRecord(rec.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    // Consent Dialog (MANDATORY before uploading to Hugging Face Cloud)
    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = { showConsentDialog = false },
            containerColor = ObsidianSurfaceHigh,
            title = {
                Text("Upload to Hugging Face Cloud?", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "This will upload your video to Hugging Face Space for AI processing. Video is processed on Hugging Face servers and deleted after. Continue?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFDDE2F2),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConsentDialog = false
                        coordinator.enqueueCurrentVideo(
                            modeOverride = EnhancerComputeMode.CLOUD_HF,
                            splitCloud60s = pendingSplitCloud60s,
                            startImmediately = true,
                        )
                        selectedSubTab = 1
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = ObsidianBackground),
                    modifier = Modifier.testTag("hf_consent_continue_button"),
                ) {
                    Text("Continue", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConsentDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    // >60s Video Split Confirmation Dialog
    val longDurationSec = showOver60sDialog
    if (longDurationSec != null) {
        AlertDialog(
            onDismissRequest = { showOver60sDialog = null },
            containerColor = ObsidianSurfaceHigh,
            title = {
                Text("Clip Exceeds 60s Cloud Limit (${longDurationSec}s)", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "Enhance first 60s with Cloud AI, rest on-device?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFDDE2F2),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOver60sDialog = null
                        pendingSplitCloud60s = true
                        showConsentDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = ObsidianBackground),
                ) {
                    Text("Yes, Cloud 60s + On-Device", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showOver60sDialog = null
                            coordinator.enqueueCurrentVideo(
                                modeOverride = EnhancerComputeMode.ON_DEVICE,
                                splitCloud60s = false,
                                startImmediately = true,
                            )
                            selectedSubTab = 1
                        },
                    ) {
                        Text("All On-Device", color = LunaMint)
                    }
                    TextButton(onClick = { showOver60sDialog = null }) {
                        Text("Cancel")
                    }
                }
            },
        )
    }

    // Missing Token Modal
    if (showMissingTokenDialog) {
        AlertDialog(
            onDismissRequest = { showMissingTokenDialog = false },
            containerColor = ObsidianSurfaceHigh,
            title = {
                Text("Add Hugging Face Token to unlock Cloud AI", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "Cloud AI runs directly on your Hugging Face Space using your own free Hugging Face API token, or you can run real On-Device GPU enhancement immediately.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFDDE2F2),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMissingTokenDialog = false
                        onOpenSettings()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = ObsidianBackground),
                ) {
                    Text("Add Token in Settings", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Column {
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(huggingface_config.HF_TOKENS_URL))
                                )
                            }
                        },
                    ) {
                        Text("How to get free token?", color = CyberCyan)
                    }
                    TextButton(
                        onClick = {
                            showMissingTokenDialog = false
                            coordinator.setComputeMode(EnhancerComputeMode.ON_DEVICE)
                            coordinator.enqueueCurrentVideo(
                                modeOverride = EnhancerComputeMode.ON_DEVICE,
                                splitCloud60s = false,
                                startImmediately = true,
                            )
                            selectedSubTab = 1
                        },
                    ) {
                        Text("On-Device Enhance", color = LunaMint)
                    }
                }
            },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun SplitComparePlayerStage(
    record: EnhancedProjectRecord,
    onSendToTimeline: () -> Unit,
    onExportMp4: () -> Unit,
) {
    val context = LocalContext.current
    val beforePlayer = remember(record.sourceUriString) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            setMediaItem(MediaItem.fromUri(Uri.parse(record.sourceUriString)))
            prepare()
        }
    }
    val afterPlayer = remember(record.enhancedUriString) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            setMediaItem(MediaItem.fromUri(Uri.parse(record.enhancedUriString)))
            prepare()
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var positionMs by remember { mutableLongStateOf(0L) }
    val durationMs = record.durationMs.coerceAtLeast(1000L)

    DisposableEffect(beforePlayer, afterPlayer) {
        onDispose {
            beforePlayer.release()
            afterPlayer.release()
        }
    }

    LaunchedEffect(isPlaying, afterPlayer) {
        while (isPlaying) {
            positionMs = afterPlayer.currentPosition.coerceIn(0L, durationMs)
            val drift = kotlin.math.abs(beforePlayer.currentPosition - positionMs)
            if (drift > 110L) {
                beforePlayer.seekTo(positionMs)
            }
            delay(80L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
    ) {
        if (!record.fallbackNote.isNullOrBlank()) {
            Surface(
                color = StudioAmber.copy(alpha = 0.16f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                Text(
                    text = record.fallbackNote,
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioAmber,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        // Interactive SplitCompare Viewport
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .border(1.dp, OutlineSubtle, RoundedCornerShape(16.dp)),
        ) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx().coerceAtLeast(1f) }
            val dividerX = (splitRatio * widthPx)

            // Layer 1 (Full Width Right): AFTER Enhanced Video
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

            // Layer 2 (Clipped Left [0..splitRatio]): BEFORE Original Video
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(splitRatio.coerceIn(0.02f, 0.98f))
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

            // BEFORE / HUGGING FACE AI labels
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Text(
                    text = "BEFORE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            Surface(
                color = if (record.usedCloudAi) CyberCyan else LunaMint,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
            ) {
                Text(
                    text = if (record.usedCloudAi) "HUGGING FACE AI" else "ON-DEVICE AI",
                    style = MaterialTheme.typography.labelSmall,
                    color = ObsidianBackground,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            // Draggable vertical divider line & handle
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
                    .offset { IntOffset((dividerX - 20f).roundToInt(), 0) }
                    .align(Alignment.CenterStart)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (record.usedCloudAi) CyberCyan else LunaMint)
                    .border(2.dp, Color.White, CircleShape)
                    .pointerInput(widthPx) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            splitRatio = (splitRatio + dragAmount / widthPx).coerceIn(0.05f, 0.95f)
                        }
                    }
                    .testTag("split_compare_handle"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.SwapHoriz,
                    contentDescription = "Drag before after divider",
                    tint = ObsidianBackground,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Play / Pause + Sync Scrub
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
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
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = "Play Pause Compare",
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
                text = String.format(Locale.US, "%.1fs", durationMs / 1000.0),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Real Stats Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianSurfaceContainer)
                .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = record.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = if (record.usedCloudAi) CyberCyan.copy(alpha = 0.2f) else LunaMintContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = if (record.usedCloudAi) "HUGGING FACE AI" else "ON-DEVICE AI",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (record.usedCloudAi) CyberCyan else LunaMint,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatChip("Resolution", "${record.inputResolution} → ${record.outputResolution}")
                StatChip("Frames", "${record.framesProcessed}")
                StatChip("Time", String.format(Locale.US, "%.1fs", record.timeTakenMs / 1000.0))
            }
            Text(
                text = "Model: ${record.modelUsed}",
                style = MaterialTheme.typography.labelSmall,
                color = CyberCyan,
            )
        }

        // Send to LUNA Timeline + Export MP4
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onSendToTimeline,
                colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp)
                    .testTag("send_to_luna_timeline_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Send to LUNA Timeline", fontWeight = FontWeight.Bold, maxLines = 1)
            }
            OutlinedButton(
                onClick = onExportMp4,
                modifier = Modifier
                    .weight(0.9f)
                    .height(48.dp)
                    .testTag("enhancer_export_mp4_button"),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export MP4", maxLines = 1)
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun SelectedSourcePreviewCard(
    name: String,
    info: com.example.domain.enhancer.ProbedVideoInfo?,
    isCloudMode: Boolean,
    spaceId: String,
    maskedToken: String,
    onChangeVideo: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(ObsidianSurfaceContainer, ObsidianSurfaceHigh)
                )
            )
            .border(1.dp, OutlineSubtle, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Ready to Enhance", style = MaterialTheme.typography.labelSmall, color = LunaMint)
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onChangeVideo) {
                Text("Change", color = CyberCyan)
            }
        }
        if (info != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatChip("Source", "${info.width}x${info.height}")
                StatChip("Duration", String.format(Locale.US, "%.1fs", info.durationMs / 1000.0))
                StatChip("FPS", "${info.fps}")
                StatChip("Audio", if (info.hasAudio) "Kept" else "None")
            }
        }
        Text(
            text = if (isCloudMode) {
                "Cloud Space: $spaceId • Token: ${maskedToken.ifBlank { "Not set" }}"
            } else {
                "Engine: On-Device Media3 + OpenGL ES 2.0 Shader Pipeline"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (isCloudMode) CyberCyan else LunaMint,
        )
    }
}

@Composable
private fun EmptyVideoPickStage(
    onPickSingle: () -> Unit,
    onPickBatch: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(
                    listOf(ObsidianSurfaceHigh.copy(alpha = 0.72f), ObsidianSurfaceContainer)
                )
            )
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.08f))),
                RoundedCornerShape(24.dp),
            )
            .clickable(onClick = onPickSingle)
            .padding(22.dp)
            .testTag("enhancer_empty_pick_card"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LunaGlowIconBadge(
            colors = listOf(LunaMint, CyberCyan),
            size = 54.dp,
            glowAlpha = 0.40f,
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = ObsidianBackground, modifier = Modifier.size(28.dp))
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "LUNA Enhancer",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Upscale to 4K, Recover Faces, Denoise & Deblur with Hugging Face Cloud AI or On-Device GPU",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPickSingle,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
            ) {
                Text("Pick Video", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onPickBatch,
                shape = RoundedCornerShape(50),
            ) {
                Text("Batch Add")
            }
        }
    }
}

@Composable
private fun PresetCard(
    preset: EnhancePreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) {
                    Brush.verticalGradient(listOf(LunaMintContainer, ObsidianSurfaceLow))
                } else {
                    Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow))
                }
            )
            .border(
                width = 1.dp,
                brush = if (selected) {
                    Brush.verticalGradient(listOf(LunaMint, LunaMint.copy(alpha = 0.45f)))
                } else {
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f)))
                },
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(12.dp)
            .testTag("enhancer_preset_${preset.id}"),
    ) {
        Surface(
            color = if (selected) LunaMint else ObsidianSurfaceHigh,
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = preset.badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) ObsidianBackground else CyberCyan,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = preset.name,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = preset.description,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EnhancerSliderRow(
    label: String,
    value: Int,
    onChange: (Int) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
            Text("$value%", style = MaterialTheme.typography.labelMedium, color = LunaMint, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(0, 100)) },
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
        )
    }
}

@Composable
private fun QueueItemCard(
    item: EnhanceQueueItem,
    onViewProject: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurfaceContainer)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${item.status.displayLabel} • ${item.progressPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (item.status) {
                        EnhanceQueueStatus.DONE -> LunaMint
                        EnhanceQueueStatus.FAILED -> MaterialTheme.colorScheme.error
                        EnhanceQueueStatus.FALLBACK_DONE -> StudioAmber
                        else -> CyberCyan
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
            val projId = item.outputProjectId
            if (projId != null) {
                TextButton(onClick = { onViewProject(projId) }) {
                    Text("View", color = LunaMint)
                }
            } else if (item.status.isTerminal || item.status == EnhanceQueueStatus.QUEUED) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove from queue", tint = Color.Gray)
                }
            }
        }

        LinearProgressIndicator(
            progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
            color = if (item.mode == EnhancerComputeMode.CLOUD_HF) CyberCyan else LunaMint,
            trackColor = ObsidianSurfaceHigh,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = item.fallbackBanner ?: item.statusDetail,
            style = MaterialTheme.typography.labelSmall,
            color = if (item.fallbackBanner != null) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EnhancedProjectHistoryCard(
    record: EnhancedProjectRecord,
    onPreview: () -> Unit,
    onSendToTimeline: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val thumbBitmap by produceState<ImageBitmap?>(initialValue = null, record.thumbnailPath) {
        value = withContext(Dispatchers.IO) {
            val path = record.thumbnailPath ?: return@withContext null
            val f = File(path)
            if (!f.exists()) return@withContext null
            runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurfaceContainer)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
            .clickable(onClick = onPreview)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 84.dp, height = 64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianSurfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap!!,
                        contentDescription = record.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = LunaMint)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = record.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = if (record.usedCloudAi) CyberCyan else LunaMint,
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Text(
                            text = if (record.usedCloudAi) "HF AI" else "LOCAL",
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianBackground,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = "${record.inputResolution} → ${record.outputResolution} • ${record.framesProcessed} frames",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${record.modelUsed} • ${String.format(Locale.US, "%.1fs", record.timeTakenMs / 1000.0)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete enhanced project", tint = Color.Gray)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                Text("Export MP4", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = onSendToTimeline,
                colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                modifier = Modifier.weight(1.3f),
            ) {
                Text("Send to LUNA Timeline", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
