package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CcLayerSpec
import com.example.data.model.CcTrackItem
import com.example.domain.cc.CcLayerEvaluator
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun CcTrackInspectorDialog(
    track: CcTrackItem,
    onDismiss: () -> Unit,
    onToggleTrackEnabled: () -> Unit,
    onIntensityChange: (Float) -> Unit,
    onToggleLayerEnabled: (String) -> Unit,
    onDeleteTrack: () -> Unit,
) {
    val layers = remember(track.id, track.layers, track.presetSnapshot) {
        track.layers.ifEmpty { track.presetSnapshot.resolvedLayers() }
    }
    val expandedState = remember(track.id) {
        mutableStateMapOf<String, Boolean>().apply {
            layers.forEachIndexed { idx, layer ->
                put(layer.id, idx < 4 || layers.size <= 4)
            }
        }
    }
    val hasAnimated = remember(layers) { CcLayerEvaluator.hasAnimatedKeyframes(layers) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CyberCyan.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Layers,
                        contentDescription = null,
                        tint = CyberCyan,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${layers.size} layer${if (layers.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyberCyan,
                        )
                        if (hasAnimated) {
                            Icon(
                                imageVector = Icons.Filled.Timeline,
                                contentDescription = "Animated keyframes",
                                tint = LunaMint,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Keyframed",
                                style = MaterialTheme.typography.labelSmall,
                                color = LunaMint,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onToggleTrackEnabled,
                    modifier = Modifier.testTag("cc_inspector_eye_toggle"),
                ) {
                    Icon(
                        imageVector = if (track.isEnabled) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = if (track.isEnabled) "Hide CC Track" else "Show CC Track",
                        tint = if (track.isEnabled) LunaMint else TextSecondary,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("cc_inspector_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close CC Inspector",
                        tint = TextSecondary,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "CC Intensity",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                    Text(
                        text = "${(track.intensity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = CyberCyan,
                    )
                }
                Slider(
                    value = track.intensity.coerceIn(0f, 1f),
                    onValueChange = onIntensityChange,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = CyberCyan,
                        activeTrackColor = CyberCyan,
                        inactiveTrackColor = ObsidianSurfaceContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cc_inspector_intensity_slider"),
                )

                if (track.unsupportedEffects.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(StudioAmber.copy(alpha = 0.14f))
                            .border(1.dp, StudioAmber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = "Unsupported effect notice",
                            tint = StudioAmber,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = track.unsupportedEffects.joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(layers, key = { idx, layer -> "${layer.id}_$idx" }) { idx, layer ->
                        val isExpanded = expandedState[layer.id] ?: false
                        CcLayerRowCard(
                            index = idx,
                            layer = layer,
                            expanded = isExpanded,
                            onToggleExpand = { expandedState[layer.id] = !isExpanded },
                            onToggleEnabled = { onToggleLayerEnabled(layer.id) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cc_inspector_done_button"),
            ) {
                Text("Done", color = CyberCyan, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDeleteTrack()
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFF87171)),
                modifier = Modifier.testTag("cc_inspector_delete_button"),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Delete CC")
            }
        },
    )
}

@Composable
private fun CcLayerRowCard(
    index: Int,
    layer: CcLayerSpec,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleEnabled: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ObsidianSurfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (layer.isEnabled) CyberCyan.copy(alpha = 0.28f) else OutlineSubtle.copy(alpha = 0.4f),
                shape = RoundedCornerShape(10.dp),
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse layer" else "Expand layer",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${index + 1}. ${layer.name}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (layer.isEnabled) Color.White else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${layer.effects.size} effect${if (layer.effects.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = TextSecondary,
                    )
                }
                Switch(
                    checked = layer.isEnabled,
                    onCheckedChange = { onToggleEnabled() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianBackground,
                        checkedTrackColor = CyberCyan,
                    ),
                    modifier = Modifier.testTag("cc_layer_toggle_$index"),
                )
            }
            if (expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (layer.effects.isEmpty() && layer.unsupportedEffects.isEmpty()) {
                        Text(
                            text = "Pass-through layer",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                    layer.effects.forEach { fx ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(ObsidianBackground.copy(alpha = 0.65f))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Palette,
                                    contentDescription = null,
                                    tint = ElectricViolet,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = fx.displayName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                            }
                            val parts = buildList {
                                fx.scalarValues.forEach { (k, v) ->
                                    if (!k.startsWith("grad_")) {
                                        add(CcLayerEvaluator.describeParamValue(k, v))
                                    }
                                }
                                fx.keyframes.forEach { (k, list) ->
                                    if (list.size >= 2) {
                                        add("$k (${list.size} keyframes)")
                                    }
                                }
                                if (fx.curves != null && !fx.curves.isIdentity()) {
                                    add("Tone Curves")
                                }
                                if (fx.hsl.isNotEmpty()) {
                                    add("HSL (${fx.hsl.size} bands)")
                                }
                            }
                            if (parts.isNotEmpty()) {
                                Text(
                                    text = parts.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = CyberCyan.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }
                    layer.unsupportedEffects.forEach { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = StudioAmber,
                        )
                    }
                }
            }
        }
    }
}
