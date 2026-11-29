package com.example.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.AspectPreset
import com.example.data.model.CanvasFitMode
import com.example.data.model.PreviewQuality
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val COMP_BG_SWATCHES = listOf(
    0xFF05060AL, // Black (default)
    0xFF13141FL, // Midnight Obsidian
    0xFF1C1E2DL, // Slate Charcoal
    0xFF0F2B34L, // Deep Teal
    0xFF281642L, // Velvet Violet
    0xFFF4F5FAL, // Pure Paper White
)

private val COMP_RESOLUTION_CHOICES = listOf(
    "720p" to "720p",
    "1080p" to "1080p (FHD)",
    "4K" to "4K",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioThreeDotMenuSheet(
    magneticSnapping: Boolean,
    hasClippingMask: Boolean,
    previewQuality: PreviewQuality = PreviewQuality.AUTO,
    onChangePreviewQuality: (PreviewQuality) -> Unit = {},
    onOpenCompositionSettings: () -> Unit,
    onShareProjectZip: () -> Unit,
    onOpenExport: () -> Unit,
    onCollaboratePro: () -> Unit,
    onPreRender: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onFlipVertical: () -> Unit,
    onFitToComp: () -> Unit,
    onFillToComp: () -> Unit,
    onStretchToComp: () -> Unit,
    onToggleClippingMask: () -> Unit,
    onToggleMagneticSnapping: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Studio Menu",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.padding(bottom = 6.dp),
            )

            MenuActionRow(Icons.Filled.Tune, "Composition settings", "menu_item_comp_settings", CyberCyan) {
                onDismiss()
                onOpenCompositionSettings()
            }
            MenuActionRow(Icons.Filled.Share, "Share project", "menu_item_share_project") {
                onDismiss()
                onShareProjectZip()
            }
            MenuActionRow(Icons.Filled.MovieCreation, "Export video", "menu_item_export_video", LunaMint) {
                onDismiss()
                onOpenExport()
            }
            MenuActionRow(Icons.Filled.Group, "Collaborate (PRO)", "menu_item_collaborate", ElectricViolet) {
                onDismiss()
                onCollaboratePro()
            }
            MenuActionRow(Icons.Filled.Cached, "Pre-render proxy cache", "menu_item_prerender") {
                onDismiss()
                onPreRender()
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Preview Quality",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PreviewQuality.entries.forEach { q ->
                        val selected = q == previewQuality
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) CyberCyan.copy(alpha = 0.22f) else ObsidianBackground)
                                .border(1.dp, if (selected) CyberCyan else OutlineSubtle, RoundedCornerShape(8.dp))
                                .clickable {
                                    onChangePreviewQuality(q)
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp)
                                .testTag("menu_preview_quality_${q.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when (q) {
                                    PreviewQuality.AUTO -> "Auto (540p)"
                                    PreviewQuality.LOW -> "Low (360p)"
                                    PreviewQuality.HIGH -> "High (720p)"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) CyberCyan else TextSecondary,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 4.dp))

            MenuActionRow(Icons.Filled.Flip, "Flip Horizontally", "menu_item_flip_h") {
                onFlipHorizontal()
                onDismiss()
            }
            MenuActionRow(Icons.Filled.Flip, "Flip Vertically", "menu_item_flip_v") {
                onFlipVertical()
                onDismiss()
            }
            MenuActionRow(Icons.Filled.FitScreen, "Fit to Composition Area", "menu_item_fit_comp") {
                onFitToComp()
                onDismiss()
            }
            MenuActionRow(Icons.Filled.AspectRatio, "Fill to Composition Area", "menu_item_fill_comp") {
                onFillToComp()
                onDismiss()
            }
            MenuActionRow(Icons.Filled.AspectRatio, "Stretch to Composition Area", "menu_item_stretch_comp") {
                onStretchToComp()
                onDismiss()
            }
            MenuActionRow(
                icon = Icons.Filled.Layers,
                label = if (hasClippingMask) "Remove Clipping Mask" else "Create Clipping Mask",
                tag = "menu_item_clipping_mask",
                accent = if (hasClippingMask) LunaMint else TextPrimary,
            ) {
                onToggleClippingMask()
                onDismiss()
            }

            HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 4.dp))

            MenuActionRow(
                icon = Icons.Filled.ContentCut,
                label = if (magneticSnapping) "Magnetic snapping: ON" else "Magnetic snapping: OFF",
                tag = "menu_item_magnetic_snapping",
                accent = if (magneticSnapping) LunaMint else TextSecondary,
            ) {
                onToggleMagneticSnapping()
                onDismiss()
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    label: String,
    tag: String,
    accent: Color = TextPrimary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    }
}

@Composable
fun CompositionSettingsDialog(
    initialAspect: AspectPreset,
    initialCustomWidth: Int,
    initialCustomHeight: Int,
    initialResolution: String,
    initialFps: Int,
    initialBackgroundArgb: Long,
    onApply: (
        aspect: AspectPreset,
        customW: Int,
        customH: Int,
        resolutionLabel: String,
        fps: Int,
        backgroundArgb: Long,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedAspect by remember { mutableStateOf(initialAspect) }
    var customWidthText by remember { mutableStateOf(initialCustomWidth.coerceIn(240, 4320).toString()) }
    var customHeightText by remember { mutableStateOf(initialCustomHeight.coerceIn(240, 4320).toString()) }
    var selectedResolution by remember {
        mutableStateOf(
            when {
                initialResolution.contains("4K", ignoreCase = true) -> "4K"
                initialResolution.contains("720") -> "720p"
                else -> "1080p"
            }
        )
    }
    var fpsSlider by remember { mutableFloatStateOf(initialFps.coerceIn(1, 120).toFloat()) }
    var selectedBg by remember { mutableStateOf(initialBackgroundArgb) }

    val compAspectPresets = remember {
        listOf(
            AspectPreset.RATIO_16_9,
            AspectPreset.RATIO_9_16,
            AspectPreset.RATIO_4_5,
            AspectPreset.RATIO_1_1,
            AspectPreset.RATIO_21_9,
            AspectPreset.CUSTOM,
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(20.dp)),
            color = ObsidianSurface,
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Composition Settings",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Composition Settings", tint = TextSecondary)
                    }
                }

                // Aspect ratio
                Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    compAspectPresets.forEach { preset ->
                        val sel = selectedAspect == preset
                        val label = if (preset == AspectPreset.CUSTOM) "Custom size" else preset.label
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) CyberCyan.copy(alpha = 0.22f) else ObsidianBackground)
                                .border(1.dp, if (sel) CyberCyan else OutlineSubtle, RoundedCornerShape(10.dp))
                                .clickable { selectedAspect = preset }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("comp_aspect_${preset.name.lowercase()}"),
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = if (sel) Color.White else TextSecondary)
                        }
                    }
                }

                if (selectedAspect == AspectPreset.CUSTOM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = customWidthText,
                            onValueChange = { customWidthText = it.filter(Char::isDigit).take(4) },
                            label = { Text("Width") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("comp_custom_width"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyberCyan,
                                unfocusedBorderColor = OutlineSubtle,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                        )
                        OutlinedTextField(
                            value = customHeightText,
                            onValueChange = { customHeightText = it.filter(Char::isDigit).take(4) },
                            label = { Text("Height") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("comp_custom_height"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyberCyan,
                                unfocusedBorderColor = OutlineSubtle,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                        )
                    }
                }

                // Resolution
                Text("Resolution", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    COMP_RESOLUTION_CHOICES.forEach { (key, label) ->
                        val sel = selectedResolution == key
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) ElectricViolet.copy(alpha = 0.22f) else ObsidianBackground)
                                .border(1.dp, if (sel) ElectricViolet else OutlineSubtle, RoundedCornerShape(10.dp))
                                .clickable { selectedResolution = key }
                                .padding(vertical = 8.dp)
                                .testTag("comp_res_${key.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = if (sel) Color.White else TextSecondary)
                        }
                    }
                }

                // Frame Rate 1-120fps (default 60fps)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Frame Rate", style = MaterialTheme.typography.labelLarge, color = TextSecondary, modifier = Modifier.weight(1f))
                    Text("${fpsSlider.toInt()} fps", style = MaterialTheme.typography.labelLarge, color = LunaMint)
                }
                Slider(
                    value = fpsSlider,
                    onValueChange = { fpsSlider = it.coerceIn(1f, 120f) },
                    valueRange = 1f..120f,
                    modifier = Modifier.testTag("comp_fps_slider"),
                    colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(24, 30, 60, 120).forEach { quickFps ->
                        val sel = fpsSlider.toInt() == quickFps
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) LunaMint.copy(alpha = 0.2f) else ObsidianBackground)
                                .border(1.dp, if (sel) LunaMint else OutlineSubtle, RoundedCornerShape(8.dp))
                                .clickable { fpsSlider = quickFps.toFloat() }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${quickFps}fps", style = MaterialTheme.typography.labelSmall, color = if (sel) Color.White else TextSecondary)
                        }
                    }
                }

                // Background swatches (default Black)
                Text("Background Color", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    COMP_BG_SWATCHES.forEach { argb ->
                        val sel = selectedBg == argb
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(if (sel) 2.5.dp else 1.dp, if (sel) LunaMint else OutlineSubtle, CircleShape)
                                .clickable { selectedBg = argb },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sel) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "Selected background",
                                    tint = if (argb == 0xFFF4F5FAL) Color.Black else Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        val parsedW = customWidthText.toIntOrNull()?.coerceIn(240, 4320) ?: initialCustomWidth
                        val parsedH = customHeightText.toIntOrNull()?.coerceIn(240, 4320) ?: initialCustomHeight
                        onApply(
                            selectedAspect,
                            parsedW,
                            parsedH,
                            selectedResolution,
                            fpsSlider.toInt().coerceIn(1, 120),
                            selectedBg,
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("comp_apply_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("APPLY", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
