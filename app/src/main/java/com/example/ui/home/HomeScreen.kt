package com.example.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AspectPreset
import com.example.data.model.CcPreset
import com.example.data.model.LunaProjectSummary
import com.example.domain.video.UiState
import com.example.ui.components.CcPreviewThumbnail
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineStrong
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun HomeScreen(
    presetsState: UiState<List<CcPreset>>,
    recentProjects: List<LunaProjectSummary>,
    showCreateDialog: Boolean,
    onDismissCreateDialog: () -> Unit,
    onRequestCreateDialog: () -> Unit,
    onCreateProject: (String, AspectPreset, String, Int) -> Unit,
    onOpenProject: (LunaProjectSummary) -> Unit,
    onDeleteProject: (LunaProjectSummary) -> Unit,
    onSelectTemplate: (CcPreset) -> Unit,
    onNavigateLibrary: () -> Unit,
    onImportCcClick: () -> Unit,
    onOpenChatEditor: () -> Unit = {},
    onOpenEnhancer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    christmasThemeEnabled: Boolean = true,
    reduceMotionEnabled: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val presets = (presetsState as? UiState.Success)?.data.orEmpty()
    var pendingDeleteProject by remember { mutableStateOf<LunaProjectSummary?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(if (christmasThemeEnabled) Color.Transparent else ObsidianBackground),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        // LUNA Top Brand Header (Screenshot 2 / Christmas Glass Pills)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (christmasThemeEnabled) {
                    LiquidGlassContainer(
                        shape = CircleShape,
                        reduceMotion = reduceMotionEnabled,
                    ) {
                        IconButton(
                            onClick = onNavigateLibrary,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = "Browse Preset Library",
                                tint = Color.White,
                            )
                        }
                    }

                    LiquidGlassContainer(
                        shape = RoundedCornerShape(50),
                        reduceMotion = reduceMotionEnabled,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "LUNA",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp),
                                ),
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            LunaCrescentMark(modifier = Modifier.size(24.dp))
                        }
                    }

                    LiquidGlassContainer(
                        shape = RoundedCornerShape(50),
                        reduceMotion = reduceMotionEnabled,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onImportCcClick,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FileUpload,
                                    contentDescription = "Add XML CC",
                                    tint = Color.White,
                                )
                            }
                            IconButton(
                                onClick = onOpenSettings,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("home_settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Settings",
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                } else {
                    IconButton(
                        onClick = onNavigateLibrary,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = "Browse Preset Library",
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "LUNA",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp),
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        LunaCrescentMark(modifier = Modifier.size(26.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onImportCcClick,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FileUpload,
                                contentDescription = "Add XML CC",
                                tint = LunaMint,
                            )
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("home_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "Settings",
                                tint = Color(0xFFD0D5E8),
                            )
                        }
                    }
                }
            }
        }

        // Explore Templates Horizontal Avatar Carousel
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Explore Templates",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (christmasThemeEnabled) Color.White else MaterialTheme.colorScheme.onBackground,
                )
                if (christmasThemeEnabled) {
                    LiquidGlassContainer(
                        shape = RoundedCornerShape(50),
                        reduceMotion = reduceMotionEnabled,
                    ) {
                        Text(
                            text = "View all",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFFFE58F),
                            modifier = Modifier
                                .clickable(onClick = onNavigateLibrary)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                } else {
                    TextButton(onClick = onNavigateLibrary) {
                        Text(
                            text = "View all",
                            style = MaterialTheme.typography.labelLarge,
                            color = LunaMint,
                        )
                    }
                }
            }
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(presets.take(8), key = { it.id.ifBlank { it.name } }) { preset ->
                    TemplateCircleItem(
                        preset = preset,
                        christmasThemeEnabled = christmasThemeEnabled,
                        onClick = { onSelectTemplate(preset) },
                    )
                }
            }
        }

        // LUNA AI Chat Editor Featured Entry Card
        item {
            if (christmasThemeEnabled) {
                LiquidGlassContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(24.dp),
                    reduceMotion = reduceMotionEnabled,
                    tintOverlay = Color(0xFF0E3436).copy(alpha = 0.20f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenChatEditor)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("home_chat_editor_card"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(LunaMint, CyberCyan))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ChatBubble,
                                contentDescription = null,
                                tint = ObsidianBackground,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LUNA AI Chat Editor",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Describe any football or highlight edit in chat • Auto cuts, FX, CC & 4K",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0E3436), ObsidianSurfaceHigh)
                            )
                        )
                        .border(1.dp, LunaMint.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenChatEditor)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("home_chat_editor_card"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(LunaMint, CyberCyan))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ChatBubble,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "LUNA AI Chat Editor",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Describe any football or highlight edit in chat • Auto cuts, FX, CC & 4K",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD5F2EA),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // LUNA Enhancer Featured Entry Card (Cloud AI - Hugging Face & On-Device)
        item {
            if (christmasThemeEnabled) {
                LiquidGlassContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(24.dp),
                    reduceMotion = reduceMotionEnabled,
                    tintOverlay = Color(0xFF0A2E36).copy(alpha = 0.22f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenEnhancer)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("home_enhancer_card"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(CyberCyan, LunaMint))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = ObsidianBackground,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LUNA Enhancer",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Cloud AI (Hugging Face) & On-Device 4K Upscale, Face & Deblur",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(ObsidianSurfaceHigh, LunaMintContainer)
                            )
                        )
                        .border(1.dp, CyberCyan.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenEnhancer)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("home_enhancer_card"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(CyberCyan, LunaMint))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "LUNA Enhancer",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Cloud AI (Hugging Face) & On-Device 4K Upscale, Face & Deblur",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD5E4F0),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Latest Projects Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Latest projects",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (christmasThemeEnabled) Color.White else MaterialTheme.colorScheme.onBackground,
                )
                if (christmasThemeEnabled) {
                    LiquidGlassContainer(
                        shape = RoundedCornerShape(50),
                        reduceMotion = reduceMotionEnabled,
                    ) {
                        Row(
                            modifier = Modifier
                                .clickable(onClick = onImportCcClick)
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                                .testTag("home_add_xml_cc_button"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CollectionsBookmark,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "+ Add XML CC",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                            )
                        }
                    }
                } else {
                    TextButton(
                        onClick = onImportCcClick,
                        modifier = Modifier.testTag("home_add_xml_cc_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CollectionsBookmark,
                            contentDescription = null,
                            tint = CyberCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "+ Add XML CC",
                            style = MaterialTheme.typography.labelLarge,
                            color = CyberCyan,
                        )
                    }
                }
            }
        }

        // Dashed "+ Create New Project" Card
        item {
            if (christmasThemeEnabled) {
                DashedLiquidGlassContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    cornerRadius = 24.dp,
                    reduceMotion = reduceMotionEnabled,
                    dashColor = Color(0xFFFFE58F).copy(alpha = 0.55f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onRequestCreateDialog)
                            .padding(horizontal = 24.dp, vertical = 20.dp)
                            .testTag("create_new_project_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(LunaMint, CyberCyan))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = ObsidianBackground,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(
                                text = "Create New Project",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Multi-track timeline with XML CC & 3D .cube",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            } else {
                val dashColor = OutlineStrong
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianSurface)
                        .drawBehind {
                            drawRoundRect(
                                color = dashColor,
                                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                                style = Stroke(
                                    width = 1.8.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f),
                                ),
                            )
                        }
                        .clickable(onClick = onRequestCreateDialog)
                        .padding(horizontal = 24.dp, vertical = 20.dp)
                        .testTag("create_new_project_card"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(LunaMint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "Create New Project",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Multi-track timeline with XML CC & 3D .cube",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Saved Projects List (unlimited local autosaved projects; 0 dummy projects)
        if (recentProjects.isEmpty()) {
            item {
                if (christmasThemeEnabled) {
                    LiquidGlassContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(24.dp),
                        reduceMotion = reduceMotionEnabled,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No saved projects yet — create a project above and edits autosave automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.90f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianSurfaceContainer)
                            .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
                            .padding(horizontal = 18.dp, vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No saved projects yet — create a project above and edits autosave automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(recentProjects, key = { it.id }) { project ->
                ProjectSummaryCard(
                    project = project,
                    christmasThemeEnabled = christmasThemeEnabled,
                    reduceMotionEnabled = reduceMotionEnabled,
                    onClick = { onOpenProject(project) },
                    onDeleteClick = { pendingDeleteProject = project },
                )
            }
        }
    }

    val toDelete = pendingDeleteProject
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteProject = null },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Delete Project?", style = MaterialTheme.typography.titleMedium, color = Color.White) },
            text = {
                Text(
                    text = "Remove \"${toDelete.title}\" and its saved timeline edits from device storage?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(toDelete)
                        pendingDeleteProject = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteProject = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun LunaCrescentMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            brush = Brush.sweepGradient(listOf(LunaMint, CyberCyan, ElectricViolet, LunaMint)),
            startAngle = -65f,
            sweepAngle = 225f,
            useCenter = false,
            style = stroke,
        )
        drawArc(
            color = LunaMint.copy(alpha = 0.7f),
            startAngle = -35f,
            sweepAngle = 155f,
            useCenter = false,
            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
            size = size * 0.64f,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun TemplateCircleItem(
    preset: CcPreset,
    christmasThemeEnabled: Boolean,
    onClick: () -> Unit,
) {
    val badgeColors = if (christmasThemeEnabled) {
        listOf(
            Color(0xFFFFF1A8),
            Color(0xFFF5C451),
            Color(0xFFD4941E),
            Color(0xFFFFE082),
        )
    } else {
        when {
            preset.presetFormat == "CUBE_LUT" -> listOf(LunaMint, CyberCyan)
            preset.shakeIntensity > 0.2 -> listOf(ElectricViolet, CyberCyan)
            preset.glowIntensity > 0.25 -> listOf(StudioAmber, ElectricViolet)
            else -> listOf(LunaMint, ElectricViolet)
        }
    }

    Column(
        modifier = Modifier
            .width(80.dp)
            .clickable(onClick = onClick)
            .testTag("template_circle_${preset.id.ifBlank { preset.name }}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .border(2.5.dp, Brush.linearGradient(badgeColors), CircleShape)
                .padding(4.dp)
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CcPreviewThumbnail(
                cc = preset,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = preset.name,
            style = MaterialTheme.typography.labelSmall,
            color = if (christmasThemeEnabled) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ProjectSummaryCard(
    project: LunaProjectSummary,
    christmasThemeEnabled: Boolean,
    reduceMotionEnabled: Boolean,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val totalSec = (project.durationMs / 1000L).coerceAtLeast(0L)
    val durationLabel = String.format(
        Locale.US,
        "%02d:%02d",
        totalSec / 60L,
        totalSec % 60L,
    )
    val thumbBitmap by produceState<ImageBitmap?>(initialValue = null, project.thumbnailPath) {
        value = withContext(Dispatchers.IO) {
            val path = project.thumbnailPath ?: return@withContext null
            val f = File(path)
            if (!f.exists()) return@withContext null
            runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(12.dp)
                .testTag("project_card_${project.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Thumbnail with duration pill
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 82.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(ObsidianSurfaceHigh, LunaMintContainer)
                        )
                    ),
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap!!,
                        contentDescription = project.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.MovieFilter,
                        contentDescription = null,
                        tint = LunaMint.copy(alpha = 0.8f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(30.dp),
                    )
                }
                Surface(
                    color = ObsidianBackground.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (christmasThemeEnabled) Color.White else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (project.activePresetName.isBlank()) "No CC" else "CC: ${project.activePresetName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (christmasThemeEnabled) Color(0xFFFFE58F) else CyberCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ProjectMetaItem(Icons.Filled.AspectRatio, project.aspectPreset.label, christmasThemeEnabled)
                    ProjectMetaItem(Icons.Filled.CropFree, project.resolutionLabel, christmasThemeEnabled)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ProjectMetaItem(Icons.Filled.Layers, "${project.layerCount} layers", christmasThemeEnabled)
                    ProjectMetaItem(Icons.Filled.Speed, "${project.fps}fps", christmasThemeEnabled)
                }
            }

            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("delete_project_${project.id}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete project ${project.title}",
                    tint = if (christmasThemeEnabled) Color.White.copy(alpha = 0.80f) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (christmasThemeEnabled) {
        LiquidGlassContainer(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(24.dp),
            reduceMotion = reduceMotionEnabled,
        ) {
            rowContent()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(ObsidianSurfaceContainer)
                .border(1.dp, OutlineSubtle, RoundedCornerShape(18.dp)),
        ) {
            rowContent()
        }
    }
}

@Composable
private fun ProjectMetaItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    christmasThemeEnabled: Boolean = false,
) {
    val tint = if (christmasThemeEnabled) Color.White.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
    }
}

@Composable
fun CreateProjectDialog(
    defaultTitle: String,
    onDismiss: () -> Unit,
    onCreate: (title: String, aspect: AspectPreset, resolution: String, fps: Int) -> Unit,
) {
    var title by remember { mutableStateOf(defaultTitle) }
    var aspect by remember { mutableStateOf(AspectPreset.RATIO_16_9) }
    var resolution by remember { mutableStateOf("1080p") }
    var fps by remember { mutableIntStateOf(60) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurfaceHigh,
        title = {
            Text("Create New Project", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Project Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Aspect Ratio", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AspectPreset.entries.forEach { ratio ->
                        FilterChip(
                            selected = aspect == ratio,
                            onClick = { aspect = ratio },
                            label = { Text(ratio.label, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                }
                Text("Resolution & Frame Rate", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("720p", "1080p", "1440p", "4K").forEach { res ->
                        FilterChip(
                            selected = resolution == res,
                            onClick = { resolution = res },
                            label = { Text(res, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60).forEach { f ->
                        FilterChip(
                            selected = fps == f,
                            onClick = { fps = f },
                            label = { Text("${f}fps", style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, aspect, resolution, fps) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = LunaMint,
                    contentColor = ObsidianBackground,
                ),
            ) {
                Text("Create Project")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
