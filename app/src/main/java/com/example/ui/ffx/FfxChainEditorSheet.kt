package com.example.ui.ffx

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ffx.FfxEffectNode
import com.example.domain.ffx.FfxParamType
import com.example.domain.ffx.FfxParameter
import com.example.domain.ffx.FfxPreset
import com.example.domain.ffx.FfxPresetType
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextSecondary
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FfxChainEditorSheet(
    preset: FfxPreset,
    playheadNorm: Float = 0.5f,
    preRenderProgress: Float = 0f,
    isPreRendering: Boolean = false,
    preRenderDone: Boolean = false,
    onPresetUpdated: (FfxPreset) -> Unit,
    onApplySelected: (FfxPreset) -> Unit,
    onApplyAllClips: (FfxPreset) -> Unit,
    onBeforeAfterHoldChanged: (Boolean) -> Unit,
    onPreRenderClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedEffectId by remember(preset.id) {
        mutableStateOf(preset.effects.firstOrNull()?.id)
    }
    var showCcPanel by remember(preset.id) {
        mutableStateOf(preset.type == FfxPresetType.CC)
    }
    var holdingBefore by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = Color.White,
        modifier = Modifier.testTag("ffx_chain_editor_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FfxTypeBadge(preset.type)
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (preset.reasoning.isNotBlank()) {
                        Text(
                            text = preset.reasoning,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close FFX editor")
                }
            }

            // Before / After hold + Pre-render bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = if (holdingBefore) StudioAmber.copy(alpha = 0.25f) else ObsidianSurfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (holdingBefore) StudioAmber else OutlineSubtle),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .weight(1f)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    holdingBefore = true
                                    onBeforeAfterHoldChanged(true)
                                    tryAwaitRelease()
                                    holdingBefore = false
                                    onBeforeAfterHoldChanged(false)
                                }
                            )
                        }
                        .testTag("ffx_before_after_hold"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Compare,
                            contentDescription = "Hold for Before preview",
                            tint = if (holdingBefore) StudioAmber else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (holdingBefore) "Viewing BEFORE" else "Hold: Before / After",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (holdingBefore) StudioAmber else Color.White,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onPreRenderClick,
                    enabled = !isPreRendering,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ffx_prerender_btn"),
                ) {
                    Icon(
                        if (preRenderDone && !isPreRendering) Icons.Filled.CheckCircle else Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = if (preRenderDone) LunaMint else CyberCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when {
                            isPreRendering -> "${(preRenderProgress * 100).toInt()}%"
                            preRenderDone -> "Pre-render done"
                            else -> "Pre-render"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (preRenderDone) LunaMint else CyberCyan,
                    )
                }
            }

            if (isPreRendering || preRenderDone) {
                LinearProgressIndicator(
                    progress = { if (preRenderDone) 1f else preRenderProgress.coerceIn(0f, 1f) },
                    color = if (preRenderDone) LunaMint else CyberCyan,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50)),
                )
            }

            // Reverse-only playback options (Fit to Clip ON by default)
            if (preset.type == FfxPresetType.REVERSE) {
                Surface(
                    color = ObsidianSurfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FfxToggleRow("Reverse Playback", preset.enableReverse) {
                            onPresetUpdated(preset.copy(enableReverse = it))
                        }
                        FfxToggleRow("Fit to Clip", preset.fitToClip) {
                            onPresetUpdated(preset.copy(fitToClip = it))
                        }
                        FfxToggleRow("Frame Blend (Smooth)", preset.enableFrameBlend) {
                            onPresetUpdated(preset.copy(enableFrameBlend = it))
                        }
                    }
                }
            }

            // Section label
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "EFFECT CHAIN (TOP → BOTTOM)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = CyberCyan,
                )
                if (preset.type == FfxPresetType.CC) {
                    FilterChip(
                        selected = showCcPanel,
                        onClick = { showCcPanel = !showCcPanel },
                        label = { Text("Curves / Levels / Colour", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LunaMint.copy(alpha = 0.2f),
                            selectedLabelColor = LunaMint,
                        ),
                    )
                }
            }

            // Ordered effect list with Eye, Reorder, Delete
            preset.effects.forEachIndexed { idx, node ->
                val isSelected = node.id == selectedEffectId
                Surface(
                    color = if (isSelected) ObsidianSurfaceContainer.copy(alpha = 1f) else ObsidianSurfaceContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            isSelected -> LunaMint.copy(alpha = 0.8f)
                            node.enabled -> OutlineSubtle
                            else -> Color.White.copy(alpha = 0.06f)
                        },
                    ),
                    onClick = { selectedEffectId = node.id },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ffx_effect_row_${idx}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                onPresetUpdated(preset.withEffectToggled(node.id))
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ffx_effect_eye_${idx}"),
                        ) {
                            Icon(
                                imageVector = if (node.enabled) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = if (node.enabled) "Disable ${node.displayName}" else "Enable ${node.displayName}",
                                tint = if (node.enabled) LunaMint else TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${idx + 1}. ${node.displayName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (node.enabled) Color.White else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (node.isApproximated && node.approximationNote.isNotBlank()) {
                                    "Approximated: ${node.approximationNote}"
                                } else {
                                    "Engine: ${node.mappedLunaEngine} • ${node.parameters.size} params"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (node.isApproximated) StudioAmber else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        IconButton(
                            onClick = { onPresetUpdated(preset.withEffectMoved(node.id, -1)) },
                            enabled = idx > 0,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { onPresetUpdated(preset.withEffectMoved(node.id, +1)) },
                            enabled = idx < preset.effects.lastIndex,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                val next = preset.withEffectDeleted(node.id)
                                if (selectedEffectId == node.id) {
                                    selectedEffectId = next.effects.firstOrNull()?.id
                                }
                                onPresetUpdated(next)
                            },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "Delete ${node.displayName}",
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Full Parameter Panel for selected effect
            val selectedNode = preset.effects.firstOrNull { it.id == selectedEffectId }
            if (selectedNode != null) {
                FfxEffectParameterPanel(
                    node = selectedNode,
                    playheadNorm = playheadNorm,
                    onNodeUpdated = { updatedNode ->
                        onPresetUpdated(preset.withEffectUpdated(selectedNode.id) { updatedNode })
                    },
                )
            }

            // Curves / Levels / Colour Editor for CC presets
            if (showCcPanel && preset.type == FfxPresetType.CC) {
                Surface(
                    color = ObsidianSurfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, OutlineSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.padding(12.dp)) {
                        FfxCcGradingPanel(
                            curves = preset.curves,
                            levels = preset.levels,
                            color = preset.color,
                            onCurvesChanged = { onPresetUpdated(preset.copy(curves = it)) },
                            onLevelsChanged = { onPresetUpdated(preset.copy(levels = it)) },
                            onColorChanged = { onPresetUpdated(preset.copy(color = it)) },
                        )
                    }
                }
            }

            // Apply buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { onApplySelected(preset) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LunaMint,
                        contentColor = ObsidianBackground,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ffx_apply_selected_btn"),
                ) {
                    Text("Apply to Selected Clip", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onApplyAllClips(preset) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ffx_apply_all_btn"),
                ) {
                    Text("All Clips", color = CyberCyan, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
fun FfxEffectParameterPanel(
    node: FfxEffectNode,
    playheadNorm: Float = 0.5f,
    onNodeUpdated: (FfxEffectNode) -> Unit,
) {
    Surface(
        color = ObsidianSurfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, LunaMint.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ffx_param_panel"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${node.displayName} • Parameters",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = LunaMint,
            )
            node.parameters.forEach { param ->
                FfxParameterControlRow(
                    param = param,
                    playheadNorm = playheadNorm,
                    onValueChange = { v, vy ->
                        onNodeUpdated(node.withParamUpdated(param.key, v, vy))
                    },
                    onToggleKeyframe = {
                        onNodeUpdated(node.withKeyframeToggled(param.key, playheadNorm))
                    },
                )
            }
        }
    }
}

@Composable
private fun FfxParameterControlRow(
    param: FfxParameter,
    playheadNorm: Float,
    onValueChange: (Float, Float?) -> Unit,
    onToggleKeyframe: () -> Unit,
) {
    when (param.type) {
        FfxParamType.BOOL -> {
            FfxToggleRow(param.label, param.value >= 0.5f) { checked ->
                onValueChange(if (checked) 1f else 0f, null)
            }
        }

        FfxParamType.ENUM -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(param.label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.9f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    param.enumLabels.forEachIndexed { i, label ->
                        val v = (param.min + i).coerceAtMost(param.max)
                        val selected = kotlin.math.abs(param.value - v) < 0.4f
                        FilterChip(
                            selected = selected,
                            onClick = { onValueChange(v, null) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LunaMint.copy(alpha = 0.22f),
                                selectedLabelColor = LunaMint,
                            ),
                        )
                    }
                }
            }
        }

        FfxParamType.POINT_XY -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FfxLabeledSlider("${param.label} X", param.value, param.min, param.max) { nx ->
                    onValueChange(nx, param.valueY)
                }
                FfxLabeledSlider("${param.label} Y", param.valueY, param.min, param.max) { ny ->
                    onValueChange(param.value, ny)
                }
            }
        }

        else -> {
            val hasKfAtPlayhead = param.keyframes.any { kotlin.math.abs(it.timeNorm - playheadNorm) < 0.05f }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    FfxLabeledSlider(
                        label = param.label + if (param.keyframes.isNotEmpty()) " (${param.keyframes.size} KF)" else "",
                        value = param.value,
                        min = param.min,
                        max = param.max,
                        unit = param.unit,
                        onValueChange = { onValueChange(it, null) },
                    )
                }
                IconButton(
                    onClick = onToggleKeyframe,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Diamond,
                        contentDescription = "Toggle keyframe for ${param.label}",
                        tint = if (hasKfAtPlayhead || param.keyframes.isNotEmpty()) CyberCyan else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FfxToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBackground,
                checkedTrackColor = LunaMint,
            ),
        )
    }
}

@Composable
fun FfxTypeBadge(type: FfxPresetType, modifier: Modifier = Modifier) {
    val bg = when (type) {
        FfxPresetType.REVERSE -> ElectricViolet.copy(alpha = 0.25f)
        FfxPresetType.CC -> LunaMint.copy(alpha = 0.22f)
        FfxPresetType.SHAKE -> Color(0xFFFF6B6B).copy(alpha = 0.24f)
        FfxPresetType.TRANSITION -> CyberCyan.copy(alpha = 0.24f)
    }
    val fg = when (type) {
        FfxPresetType.REVERSE -> Color(0xFFC4B5FD)
        FfxPresetType.CC -> LunaMint
        FfxPresetType.SHAKE -> Color(0xFFFF9B9B)
        FfxPresetType.TRANSITION -> CyberCyan
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Text(
            text = "[${type.badge}]",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
