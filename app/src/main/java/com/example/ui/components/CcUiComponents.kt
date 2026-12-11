package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CcPreset
import com.example.ui.home.LunaGlowIconBadge
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.DeepVioletContainer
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
import com.example.ui.theme.TextSecondary
import kotlin.math.abs
import kotlin.math.roundToInt

val DEFAULT_CC_FOLDERS = listOf("My CCs", "Favourites", "Viral", "Cinematic", "Custom")

/**
 * Procedural live color-graded preview thumbnail so imported or saved CCs
 * always show an informative visual color preview instead of a blank/black box.
 */
@Composable
fun CcPreviewThumbnail(
    cc: CcPreset,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        fun gradeColor(baseR: Float, baseG: Float, baseB: Float): Color {
            val exp = (cc.exposure * 0.55 + cc.brightness * 0.45).toFloat()
            val con = (1.0 + cc.contrast * 0.75).toFloat().coerceIn(0.35f, 2.2f)
            val sat = (1.0 + cc.saturation / 100.0).toFloat().coerceIn(0f, 2.2f)
            val temp = cc.temperature.toFloat() * 0.28f
            val tintShift = cc.tint.toFloat() * 0.20f

            var r = (baseR - 0.5f) * con + 0.5f + exp + temp - tintShift * 0.4f
            var g = (baseG - 0.5f) * con + 0.5f + exp + tintShift
            var b = (baseB - 0.5f) * con + 0.5f + exp - temp - tintShift * 0.4f

            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            r = luma + (r - luma) * sat
            g = luma + (g - luma) * sat
            b = luma + (b - luma) * sat

            if (cc.highlights != 0.0 && luma > 0.5f) {
                val boost = cc.highlights.toFloat() * 0.25f * ((luma - 0.5f) * 2f)
                r += boost
                g += boost
                b += boost
            }
            if (cc.shadows != 0.0 && luma < 0.5f) {
                val lift = cc.shadows.toFloat() * 0.25f * ((0.5f - luma) * 2f)
                r += lift
                g += lift
                b += lift
            }
            if (abs(cc.hueShift) > 1.0) {
                val shiftFrac = (cc.hueShift.toFloat() / 180f) * 0.22f
                val nr = r + shiftFrac * (g - b)
                val nb = b - shiftFrac * (r - g)
                r = nr
                b = nb
            }
            return Color(
                red = r.coerceIn(0.02f, 1f),
                green = g.coerceIn(0.02f, 1f),
                blue = b.coerceIn(0.02f, 1f),
                alpha = 1f,
            )
        }

        val skyTop = gradeColor(0.16f, 0.27f, 0.54f)
        val skyMid = gradeColor(0.55f, 0.42f, 0.62f)
        val skyHorizon = gradeColor(0.95f, 0.58f, 0.36f)
        val mountainFar = gradeColor(0.24f, 0.32f, 0.48f)
        val mountainNear = gradeColor(0.11f, 0.17f, 0.26f)
        val waterColor = gradeColor(0.14f, 0.38f, 0.56f)
        val sunCore = gradeColor(1.0f, 0.86f, 0.54f)

        drawRect(
            brush = Brush.verticalGradient(
                0.0f to skyTop,
                0.48f to skyMid,
                0.76f to skyHorizon,
            ),
            size = Size(w, h * 0.78f),
        )

        val sunCenter = Offset(w * 0.68f, h * 0.34f)
        if (cc.glowIntensity > 0.04) {
            val glowRadius = w * (0.28f + cc.glowIntensity.toFloat() * 0.32f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        sunCore.copy(alpha = (0.35f + cc.glowIntensity.toFloat() * 0.45f).coerceAtMost(0.85f)),
                        Color.Transparent,
                    ),
                    center = sunCenter,
                    radius = glowRadius,
                ),
                radius = glowRadius,
                center = sunCenter,
            )
        }
        drawCircle(
            color = sunCore,
            radius = w * 0.13f,
            center = sunCenter,
        )

        val farPeak = Path().apply {
            moveTo(0f, h * 0.72f)
            lineTo(w * 0.25f, h * 0.45f)
            lineTo(w * 0.55f, h * 0.62f)
            lineTo(w * 0.84f, h * 0.42f)
            lineTo(w, h * 0.60f)
            lineTo(w, h * 0.78f)
            lineTo(0f, h * 0.78f)
            close()
        }
        drawPath(farPeak, color = mountainFar)

        val nearPeak = Path().apply {
            moveTo(0f, h * 0.78f)
            lineTo(0f, h * 0.62f)
            lineTo(w * 0.34f, h * 0.52f)
            lineTo(w * 0.68f, h * 0.70f)
            lineTo(w, h * 0.56f)
            lineTo(w, h * 0.78f)
            close()
        }
        drawPath(nearPeak, color = mountainNear)

        drawRect(
            brush = Brush.verticalGradient(listOf(waterColor, mountainNear)),
            topLeft = Offset(0f, h * 0.76f),
            size = Size(w, h * 0.24f),
        )

        if (cc.lutData.isNotBlank()) {
            drawRect(
                color = CyberCyan.copy(alpha = 0.14f),
                size = size,
            )
        }

        if (cc.blurRadius > 0.5) {
            drawRect(
                color = Color.White.copy(alpha = (cc.blurRadius.toFloat() / 25f).coerceIn(0.05f, 0.22f)),
                size = size,
            )
        }

        if (cc.shakeIntensity > 0.08) {
            val lineAlpha = (cc.shakeIntensity.toFloat() * 0.7f).coerceIn(0.2f, 0.75f)
            drawLine(
                color = CyberCyan.copy(alpha = lineAlpha),
                start = Offset(w * 0.12f, h * 0.22f),
                end = Offset(w * 0.36f, h * 0.22f),
                strokeWidth = 1.6.dp.toPx(),
            )
            drawLine(
                color = LunaMint.copy(alpha = lineAlpha),
                start = Offset(w * 0.16f, h * 0.29f),
                end = Offset(w * 0.30f, h * 0.29f),
                strokeWidth = 1.4.dp.toPx(),
            )
        }

        if (cc.vignetteIntensity > 0.05) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = (cc.vignetteIntensity.toFloat() * 0.72f).coerceIn(0.1f, 0.78f)),
                    ),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = w * 0.75f,
                ),
                size = size,
            )
        }

        if (cc.grainAmount > 0.1) {
            drawRect(
                color = Color.White.copy(alpha = 0.06f),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }
}

@Composable
fun SaveCcPopupDialog(
    initialName: String,
    defaultFolder: String = "My CCs",
    existingFolders: List<String> = DEFAULT_CC_FOLDERS,
    titleText: String = "Save CC",
    onDismiss: () -> Unit,
    onSave: (name: String, folder: String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName.ifBlank { "My Custom CC" }) }
    val normalizedDefault = defaultFolder.ifBlank { "My CCs" }
    val folderChips = remember(existingFolders, normalizedDefault) {
        (DEFAULT_CC_FOLDERS + existingFolders + normalizedDefault)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    var selectedChip by remember(normalizedDefault) {
        mutableStateOf(if (normalizedDefault in folderChips) normalizedDefault else "My CCs")
    }
    var customFolderName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurfaceHigh,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.BookmarkAdded, contentDescription = null, tint = LunaMint)
                Text(titleText, style = MaterialTheme.typography.titleLarge, color = Color.White)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("CC Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LunaMint,
                        unfocusedBorderColor = OutlineSubtle,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_cc_name_input"),
                )

                Text("Folder", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    folderChips.forEach { folder ->
                        val selected = selectedChip == folder
                        FilterChip(
                            selected = selected,
                            onClick = { selectedChip = folder },
                            label = { Text(folder, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMintContainer,
                                selectedLabelColor = LunaMint,
                                containerColor = ObsidianSurfaceContainer,
                                labelColor = TextSecondary,
                            ),
                        )
                    }
                }

                if (selectedChip == "Custom") {
                    OutlinedTextField(
                        value = customFolderName,
                        onValueChange = { customFolderName = it },
                        label = { Text("Custom Folder Name") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyberCyan,
                            unfocusedBorderColor = OutlineSubtle,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_cc_custom_folder_input"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = name.trim().ifBlank { "Untitled CC" }
                    val finalFolder = if (selectedChip == "Custom") {
                        customFolderName.trim().ifBlank { "My CCs" }
                    } else {
                        selectedChip
                    }
                    onSave(finalName, finalFolder)
                },
                colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                modifier = Modifier.testTag("save_cc_confirm_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun AdjustCcPanel(
    cc: CcPreset,
    intensity: Float,
    onChange: (updatedCc: CcPreset, updatedIntensity: Float, commitHistory: Boolean) -> Unit,
    onSaveAsNew: (updatedCc: CcPreset, updatedIntensity: Float) -> Unit,
    onReset: () -> Unit,
    onRemoveCc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CcPreviewThumbnail(
                cc = cc,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, LunaMint.copy(alpha = 0.6f), RoundedCornerShape(8.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cc.name.ifBlank { "Custom CC" },
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Live preview • Changes won't overwrite saved CC",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                )
            }
            TextButton(onClick = onReset) {
                Text("Reset", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
            }
        }

        CcAdjustSliderRow(
            label = "Intensity",
            value = intensity * 100f,
            range = 0f..100f,
            readout = "${(intensity * 100f).roundToInt()}%",
            accentColor = LunaMint,
            onValueChange = { onChange(cc, (it / 100f).coerceIn(0f, 1f), false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )
        CcAdjustSliderRow(
            label = "Brightness",
            value = (cc.brightness * 100.0).toFloat(),
            range = -100f..100f,
            readout = "${(cc.brightness * 100.0).roundToInt()}",
            accentColor = CyberCyan,
            onValueChange = { onChange(cc.copy(brightness = (it / 100.0).coerceIn(-1.0, 1.0)), intensity, false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )
        CcAdjustSliderRow(
            label = "Contrast",
            value = (cc.contrast * 100.0).toFloat(),
            range = -100f..100f,
            readout = "${(cc.contrast * 100.0).roundToInt()}",
            accentColor = CyberCyan,
            onValueChange = { onChange(cc.copy(contrast = (it / 100.0).coerceIn(-1.0, 1.0)), intensity, false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )
        CcAdjustSliderRow(
            label = "Saturation",
            value = cc.saturation.toFloat(),
            range = -100f..100f,
            readout = "${cc.saturation.roundToInt()}",
            accentColor = CyberCyan,
            onValueChange = { onChange(cc.copy(saturation = it.toDouble().coerceIn(-100.0, 100.0)), intensity, false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )
        CcAdjustSliderRow(
            label = "Temperature",
            value = (cc.temperature * 100.0).toFloat(),
            range = -100f..100f,
            readout = "${(cc.temperature * 100.0).roundToInt()}",
            accentColor = StudioAmber,
            onValueChange = { onChange(cc.copy(temperature = (it / 100.0).coerceIn(-1.0, 1.0)), intensity, false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )
        CcAdjustSliderRow(
            label = "Tint",
            value = (cc.tint * 100.0).toFloat(),
            range = -100f..100f,
            readout = "${(cc.tint * 100.0).roundToInt()}",
            accentColor = ElectricViolet,
            onValueChange = { onChange(cc.copy(tint = (it / 100.0).coerceIn(-1.0, 1.0)), intensity, false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )
        CcAdjustSliderRow(
            label = "Shake Strength",
            value = (cc.shakeIntensity * 100.0).toFloat(),
            range = 0f..100f,
            readout = "${(cc.shakeIntensity * 100.0).roundToInt()}%",
            accentColor = ElectricViolet,
            onValueChange = { onChange(cc.copy(shakeIntensity = (it / 100.0).coerceIn(0.0, 1.0)), intensity, false) },
            onValueChangeFinished = { onChange(cc, intensity, true) },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onRemoveCc,
                modifier = Modifier
                    .weight(0.42f)
                    .height(40.dp)
                    .testTag("remove_cc_button"),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Remove CC", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Button(
                onClick = { onSaveAsNew(cc, intensity) },
                colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(0.58f)
                    .height(40.dp)
                    .testTag("save_as_new_cc_button"),
            ) {
                Icon(Icons.Filled.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save as New CC", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            }
        }
    }
}

@Composable
private fun CcAdjustSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
            Text(readout, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = accentColor)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accentColor,
                inactiveTrackColor = ObsidianSurfaceContainer,
            ),
            modifier = Modifier.height(28.dp),
        )
    }
}

@Composable
fun AddMoreCcCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(LunaMintContainer.copy(alpha = 0.55f), ObsidianSurfaceContainer)))
            .border(
                1.2.dp,
                Brush.verticalGradient(listOf(LunaMint.copy(alpha = 0.80f), CyberCyan.copy(alpha = 0.30f))),
                RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("add_more_cc_card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LunaGlowIconBadge(
            colors = listOf(LunaMint, CyberCyan),
            size = 38.dp,
            glowAlpha = 0.38f,
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "Add More XML CCs",
                tint = ObsidianBackground,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "+ Add More",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = LunaMint,
            )
            Text(
                text = "Import .xml, .cc, .xml.cc, .zip (multiple files supported)",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun CcLibraryCard(
    cc: CcPreset,
    isActive: Boolean,
    folderLabel: String,
    onTapApply: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: (String) -> Unit,
    onDuplicate: () -> Unit,
    onShareXml: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showContextMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                showDeleteConfirm = true
            }
            false // keep card in place until user confirms "Delete this CC?"
        },
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Text("Delete", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        },
        modifier = modifier,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (isActive) {
                            Brush.verticalGradient(listOf(LunaMintContainer.copy(alpha = 0.38f), ObsidianSurfaceLow))
                        } else {
                            Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow))
                        }
                    )
                    .border(
                        width = if (isActive) 1.5.dp else 1.dp,
                        brush = if (isActive) {
                            Brush.verticalGradient(listOf(LunaMint, CyberCyan.copy(alpha = 0.45f)))
                        } else {
                            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.06f)))
                        },
                        shape = RoundedCornerShape(20.dp),
                    )
                    .combinedClickable(
                        onClick = onTapApply,
                        onLongClick = { showContextMenu = true },
                    )
                    .padding(14.dp)
                    .testTag("cc_card_${cc.id.ifBlank { cc.name }}"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CcPreviewThumbnail(
                        cc = cc,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, if (isActive) LunaMint else OutlineSubtle, RoundedCornerShape(10.dp)),
                    )

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = cc.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Surface(
                                color = if (cc.presetFormat == "CUBE_LUT") LunaMintContainer else DeepVioletContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = if (cc.presetFormat == "CUBE_LUT") "3D LUT" else "XML CC",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = if (cc.presetFormat == "CUBE_LUT") LunaMint else CyberCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(12.dp))
                            Text(
                                text = "$folderLabel • ${cc.fileName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = if (cc.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (cc.isFavorite) "Remove from Favourites" else "Add to Favourites",
                            tint = if (cc.isFavorite) StudioAmber else TextSecondary,
                        )
                    }
                }

                if (cc.effectModules.isNotEmpty() || cc.lutSize >= 2) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        cc.effectModules.take(3).forEach { module ->
                            Surface(
                                color = ObsidianSurface,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.border(1.dp, OutlineSubtle, RoundedCornerShape(6.dp)),
                            ) {
                                Text(
                                    text = module,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = TextSecondary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (cc.lutSize >= 2) {
                            Surface(color = LunaMintContainer, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = "${cc.lutSize}³ Cube",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = LunaMint,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onTapApply,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isActive) CyberCyan else LunaMint,
                            contentColor = ObsidianBackground,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Text(
                            text = if (isActive) "Applied ✓" else "Apply CC",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showRenameDialog = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.Edit, contentDescription = "Rename CC", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onDuplicate, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate CC", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onShareXml, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.Share, contentDescription = "Share XML CC", tint = CyberCyan, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete CC", tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = showContextMenu,
                onDismissRequest = { showContextMenu = false },
                modifier = Modifier.background(ObsidianSurfaceHigh),
            ) {
                DropdownMenuItem(
                    text = { Text("Apply to Clip", color = Color.White) },
                    onClick = {
                        showContextMenu = false
                        onTapApply()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Rename", color = Color.White) },
                    onClick = {
                        showContextMenu = false
                        showRenameDialog = true
                    },
                )
                DropdownMenuItem(
                    text = { Text("Duplicate", color = Color.White) },
                    onClick = {
                        showContextMenu = false
                        onDuplicate()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Share (.xml)", color = CyberCyan) },
                    onClick = {
                        showContextMenu = false
                        onShareXml()
                    },
                )
                DropdownMenuItem(
                    text = { Text(if (cc.isFavorite) "Remove from Favourites" else "Add to Favourites", color = StudioAmber) },
                    onClick = {
                        showContextMenu = false
                        onToggleFavorite()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        showContextMenu = false
                        showDeleteConfirm = true
                    },
                )
            }
        }
    }

    if (showRenameDialog) {
        var newName by remember(cc.id, cc.name) { mutableStateOf(cc.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Rename CC", style = MaterialTheme.typography.titleLarge, color = Color.White) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("CC Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isNotEmpty()) {
                            onRename(trimmed)
                        }
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Delete this CC?", style = MaterialTheme.typography.titleLarge, color = Color.White) },
            text = {
                Text(
                    text = "Remove \"${cc.name}\" from My CCs?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}
