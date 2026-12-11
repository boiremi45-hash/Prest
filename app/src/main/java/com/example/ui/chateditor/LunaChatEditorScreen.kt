package com.example.ui.chateditor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.domain.chateditor.AttachedClipInfo
import com.example.domain.chateditor.ChatEditorPresets
import com.example.domain.chateditor.ChatMessage
import com.example.domain.chateditor.ChatRole
import com.example.domain.chateditor.EditRecipe
import com.example.domain.chateditor.LunaChatEditorCoordinator
import com.example.domain.chateditor.LunaRecipeCompiler
import com.example.domain.chateditor.RenderedChatVideoResult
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
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun LunaChatEditorScreen(
    coordinator: LunaChatEditorCoordinator,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onEditInTimeline: (LunaRecipeCompiler.CompiledChatEdit) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasGeminiKey by coordinator.hasGeminiKey.collectAsStateWithLifecycle()
    val attachedClips by coordinator.attachedClips.collectAsStateWithLifecycle()
    val attachedMusic by coordinator.attachedMusic.collectAsStateWithLifecycle()
    val messages by coordinator.messages.collectAsStateWithLifecycle()
    val activeRecipe by coordinator.activeRecipe.collectAsStateWithLifecycle()
    val activeCompiledEdit by coordinator.activeCompiledEdit.collectAsStateWithLifecycle()
    val isPlanning by coordinator.isPlanning.collectAsStateWithLifecycle()
    val isGenerating by coordinator.isGenerating.collectAsStateWithLifecycle()
    val generateProgress by coordinator.generateProgress.collectAsStateWithLifecycle()
    val generateStage by coordinator.generateStage.collectAsStateWithLifecycle()
    val snackbarMsg by coordinator.snackbarMessage.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var previewModalResult by remember { mutableStateOf<RenderedChatVideoResult?>(null) }

    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, isPlanning, isGenerating) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(snackbarMsg) {
        snackbarMsg?.let { msg ->
            onShowMessage(msg)
            coordinator.clearSnackbar()
        }
    }

    val pickClipsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                coordinator.addClipsFromUris(uris)
            }
        },
    )

    val pickMusicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) coordinator.attachMusicFromUri(uri)
        },
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground),
    ) {
        // 1. TOP BAR: [LUNA AI - Editing Assistant] + [Export] [Clear]
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(ObsidianSurfaceLow, ObsidianBackground)))
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("chat_editor_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }

                LunaGlowIconBadge(
                    colors = listOf(LunaMint, CyberCyan),
                    size = 38.dp,
                    glowAlpha = 0.38f,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = ObsidianBackground,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LUNA AI",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(LunaMint),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Editing Assistant",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB5C4D8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                OutlinedButton(
                    onClick = { coordinator.export4KFromTopBar() },
                    enabled = !isGenerating && activeRecipe != null && attachedClips.isNotEmpty(),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("chat_editor_top_export"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export", style = MaterialTheme.typography.labelMedium)
                }

                Spacer(modifier = Modifier.width(6.dp))

                TextButton(
                    onClick = { coordinator.clearChat() },
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("chat_editor_top_clear"),
                ) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFD0D5E8),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            )
        }

        // 2. No-Key Banner & 3 Basic Presets (shown when no Gemini key saved)
        AnimatedVisibility(visible = !hasGeminiKey) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurfaceContainer)
                    .border(0.5.dp, OutlineSubtle)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Key,
                            contentDescription = null,
                            tint = StudioAmber,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Using 3 basic presets (No Gemini key)",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    TextButton(
                        onClick = onOpenSettings,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("chat_connect_gemini_banner_btn"),
                    ) {
                        Text(
                            text = "Get & Connect Gemini key",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyberCyan,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ChatEditorPresets.threeBasicPresets, key = { it.id }) { preset ->
                        Surface(
                            color = ObsidianSurfaceHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .border(1.dp, OutlineSubtle, RoundedCornerShape(10.dp))
                                .clickable(enabled = !isGenerating) {
                                    coordinator.selectBasicPreset(preset)
                                }
                                .testTag("chat_basic_preset_${preset.id}"),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LunaMint,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFAAB4CA),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Attached Clips & Optional Music Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface.copy(alpha = 0.6f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    pickClipsLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = LunaMintContainer,
                    contentColor = LunaMint,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(34.dp)
                    .testTag("chat_add_clips_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Clips", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = { pickMusicLauncher.launch(arrayOf("audio/*")) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .height(34.dp)
                    .testTag("chat_add_music_button"),
            ) {
                Icon(Icons.Filled.MusicNote, contentDescription = null, modifier = Modifier.size(15.dp), tint = CyberCyan)
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = attachedMusic?.title?.take(14) ?: "+ Music",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
                if (attachedMusic != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Remove Music",
                        tint = Color.LightGray,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { coordinator.removeMusic() },
                    )
                }
            }

            attachedClips.forEach { clip ->
                ClipPill(
                    clip = clip,
                    onRemove = { coordinator.removeClip(clip.id) },
                )
            }
        }

        // 4. WhatsApp-style Dark Chat Stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(ObsidianBackground, Color(0xFF0A0E17))
                    )
                ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                ChatBubbleRow(
                    message = msg,
                    isGenerating = isGenerating,
                    generateProgress = generateProgress,
                    generateStage = generateStage,
                    onGenerateClick = { recipe -> coordinator.generateEdit(recipeOverride = recipe, export4K = false) },
                    onPreviewClick = { res -> previewModalResult = res },
                    onEditInTimelineClick = {
                        val compiled = activeCompiledEdit ?: run {
                            val r = msg.recipe ?: activeRecipe ?: return@ChatBubbleRow
                            if (attachedClips.isEmpty()) return@ChatBubbleRow
                            LunaRecipeCompiler.compile(r, attachedClips, attachedMusic)
                        }
                        onEditInTimeline(compiled)
                    },
                    onRegenerateClick = { recipe ->
                        coordinator.generateEdit(recipeOverride = recipe, export4K = false)
                    },
                    onExport4KClick = { recipe ->
                        coordinator.generateEdit(recipeOverride = recipe, export4K = true)
                    },
                    onOpenSettings = onOpenSettings,
                )
            }

            if (isPlanning) {
                item(key = "planning_indicator") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        Surface(
                            color = ObsidianSurfaceContainer,
                            shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
                            modifier = Modifier.border(1.dp, OutlineSubtle, RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CyberCyan,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "LUNA AI is planning your edit...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CyberCyan,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Bottom Quick Chips + Input Composer
        Surface(
            color = ObsidianSurface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(ChatEditorPresets.quickPromptChips, key = { it.id }) { chip ->
                        AssistChip(
                            onClick = { coordinator.sendPrompt(chip.prompt) },
                            label = {
                                Text(
                                    text = chip.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = ObsidianSurfaceHigh,
                            ),
                            border = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = OutlineSubtle,
                            ),
                            modifier = Modifier.testTag("chat_quick_chip_${chip.id}"),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = "Tell LUNA how to edit...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF8C96B0),
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (inputText.isNotBlank() && !isPlanning) {
                                    coordinator.sendPrompt(inputText)
                                    inputText = ""
                                }
                            }
                        ),
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ObsidianSurfaceHigh,
                            unfocusedContainerColor = ObsidianSurfaceHigh,
                            focusedBorderColor = CyberCyan,
                            unfocusedBorderColor = OutlineSubtle,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_prompt_input"),
                    )

                    IconButton(
                        onClick = {
                            if (inputText.isNotBlank() && !isPlanning) {
                                coordinator.sendPrompt(inputText)
                                inputText = ""
                            }
                        },
                        enabled = inputText.isNotBlank() && !isPlanning,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (inputText.isNotBlank() && !isPlanning) {
                                    Brush.linearGradient(listOf(LunaMint, CyberCyan))
                                } else {
                                    Brush.linearGradient(listOf(ObsidianSurfaceHigh, ObsidianSurfaceHigh))
                                }
                            )
                            .border(
                                1.dp,
                                if (inputText.isNotBlank() && !isPlanning) Color.White.copy(alpha = 0.40f) else OutlineSubtle,
                                CircleShape,
                            )
                            .testTag("chat_send_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send prompt",
                            tint = if (inputText.isNotBlank() && !isPlanning) ObsidianBackground else Color.Gray,
                        )
                    }
                }
            }
        }
    }

    val modalRes = previewModalResult
    if (modalRes != null) {
        VideoPreviewModal(
            result = modalRes,
            onDismiss = { previewModalResult = null },
        )
    }
}

@Composable
private fun ClipPill(
    clip: AttachedClipInfo,
    onRemove: () -> Unit,
) {
    val sec = clip.durationMs / 1000f
    Surface(
        color = ObsidianSurfaceHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .height(34.dp)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Videocam,
                contentDescription = null,
                tint = LunaMint,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "${clip.displayName.substringBeforeLast('.').take(12)} • ${String.format(Locale.US, "%.1fs", sec)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Remove ${clip.displayName}",
                tint = Color(0xFFAAB4CA),
                modifier = Modifier
                    .size(15.dp)
                    .clickable(onClick = onRemove),
            )
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatBubbleRow(
    message: ChatMessage,
    isGenerating: Boolean,
    generateProgress: Int,
    generateStage: String,
    onGenerateClick: (EditRecipe) -> Unit,
    onPreviewClick: (RenderedChatVideoResult) -> Unit,
    onEditInTimelineClick: () -> Unit,
    onRegenerateClick: (EditRecipe) -> Unit,
    onExport4KClick: (EditRecipe) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isUser = message.role == ChatRole.USER
    val bubbleShape = if (isUser) {
        RoundedCornerShape(20.dp, 4.dp, 20.dp, 20.dp)
    } else {
        RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp)
    }
    val bubbleBrush = if (isUser) {
        Brush.verticalGradient(listOf(Color(0xFF124642), Color(0xFF0B2F31)))
    } else {
        Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow))
    }
    val borderBrush = if (isUser) {
        Brush.verticalGradient(listOf(LunaMint.copy(alpha = 0.55f), CyberCyan.copy(alpha = 0.20f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f)))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 330.dp)
                .clip(bubbleShape)
                .background(bubbleBrush)
                .border(1.dp, borderBrush, bubbleShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message.text.replace("**", ""),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
            )

            // Edit Plan -> [Generate] CTA + Progress Bar
            val recipe = message.recipe
            if (message.isPlanReady && recipe != null) {
                Button(
                    onClick = { onGenerateClick(recipe) },
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LunaMint,
                        contentColor = ObsidianBackground,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_generate_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MovieCreation,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isGenerating) "Generating..." else "Generate",
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (isGenerating) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { (generateProgress.coerceIn(0, 100) / 100f) },
                            color = CyberCyan,
                            trackColor = ObsidianSurfaceHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                        )
                        Text(
                            text = "${generateStage.ifBlank { "Rendering..." }} ($generateProgress%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyberCyan,
                        )
                    }
                }
            }

            if (message.showConnectGeminiAction) {
                TextButton(
                    onClick = onOpenSettings,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = "Get and Connect Gemini key →",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyberCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Video Result Player + [Preview] [Edit in Timeline] [Regenerate] [Export 4K]
            val videoResult = message.videoResult
            if (videoResult != null) {
                InlineBubbleVideoPlayer(
                    videoUriString = videoResult.uriString,
                    is4K = videoResult.is4KExport,
                    onExpandClick = { onPreviewClick(videoResult) },
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ResultActionChip(
                        label = "Preview",
                        icon = Icons.Filled.Fullscreen,
                        tint = CyberCyan,
                        onClick = { onPreviewClick(videoResult) },
                        testTag = "chat_result_preview",
                    )
                    ResultActionChip(
                        label = "Edit in Timeline",
                        icon = Icons.Filled.Edit,
                        tint = LunaMint,
                        onClick = onEditInTimelineClick,
                        testTag = "chat_result_edit_timeline",
                    )
                    ResultActionChip(
                        label = "Regenerate",
                        icon = Icons.Filled.Refresh,
                        tint = ElectricViolet,
                        enabled = !isGenerating,
                        onClick = { onRegenerateClick(videoResult.recipe) },
                        testTag = "chat_result_regenerate",
                    )
                    ResultActionChip(
                        label = "Export 4K",
                        icon = Icons.Filled.Download,
                        tint = StudioAmber,
                        enabled = !isGenerating,
                        onClick = { onExport4KClick(videoResult.recipe) },
                        testTag = "chat_result_export_4k",
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun InlineBubbleVideoPlayer(
    videoUriString: String,
    is4K: Boolean,
    onExpandClick: () -> Unit,
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }

    val exoPlayer = remember(videoUriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(videoUriString)))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Tap center Play/Pause
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (!isPlaying) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .border(1.5.dp, LunaMint, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play generated video",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }

        // Resolution Badge + Fullscreen button
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (is4K) "4K UHD" else "HD PREVIEW",
                style = MaterialTheme.typography.labelSmall,
                color = if (is4K) StudioAmber else LunaMint,
                fontWeight = FontWeight.Bold,
            )
        }

        IconButton(
            onClick = onExpandClick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.65f)),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.Fullscreen,
                contentDescription = "Expand preview",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPreviewModal(
    result: RenderedChatVideoResult,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(result.uriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(result.uriString)))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close preview",
                    tint = Color.White,
                )
            }
        }
    }
}
