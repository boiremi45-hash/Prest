package com.example.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.EffectParamSpec
import com.example.data.model.KeyframeNode
import com.example.data.model.LunaEffectsCatalog
import com.example.data.model.RigBone
import com.example.data.model.TransformSettings
import com.example.data.model.VideoClipSegment
import com.example.data.model.VideoEffectLayer
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioError
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LunaProBottomBar(
    clip: VideoClipSegment,
    onOpacityBlending: () -> Unit,
    onAnimate: () -> Unit,
    onToggleRemoveBg: () -> Unit,
    onOpenDepth: () -> Unit,
    onMoveTransform: () -> Unit,
    onToggleMotionTrack: () -> Unit,
    onOpenBones: () -> Unit,
    onOpenEffects: () -> Unit,
    onReplace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ObsidianBackground)
            .height(64.dp)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProBarItem(Icons.Filled.Opacity, "Opacity &\nBlending", "pro_opacity", Color.White, onOpacityBlending)
        ProBarItem(Icons.Filled.Animation, "Animate", "pro_animate", Color.White, onAnimate)
        ProBarItem(
            icon = Icons.Filled.LayersClear,
            label = "Remove\nBackground",
            tag = "pro_remove_bg",
            tint = if (clip.removeBackground) LunaMint else Color.White,
            onClick = onToggleRemoveBg,
        )
        ProBarItem(
            icon = Icons.Filled.AutoFixHigh,
            label = "Depth",
            tag = "pro_depth",
            tint = if (clip.depthAmount > 0.02f) CyberCyan else Color.White,
            onClick = onOpenDepth,
        )
        ProBarItem(Icons.Filled.OpenWith, "Move &\nTransform", "pro_move_transform", CyberCyan, onMoveTransform)
        ProBarItem(
            icon = Icons.Filled.TrackChanges,
            label = "Motion\nTracking",
            tag = "pro_motion_tracking",
            tint = if (clip.motionTrackEnabled) LunaMint else Color.White,
            onClick = onToggleMotionTrack,
        )
        ProBarItem(Icons.Filled.AccountTree, "Bones", "pro_bones", ElectricViolet, onOpenBones)
        ProBarItem(Icons.Filled.AutoAwesome, "Effects", "pro_effects", LunaMint, onOpenEffects)
        ProBarItem(Icons.Filled.SwapHoriz, "Replace", "pro_replace", Color.White, onReplace)
    }
}

@Composable
private fun ProBarItem(
    icon: ImageVector,
    label: String,
    tag: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 3.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            color = tint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ProEffectChainPanel(
    effectLayers: List<VideoEffectLayer>,
    onOpenPresets: () -> Unit,
    onOpenEffectsBrowser: () -> Unit,
    onToggleEnabled: (String) -> Unit,
    onMoveOrder: (String, Int) -> Unit,
    onUpdateParams: (effectId: String, intensity: Float, p1: Float, p2: Float, p3: Float, p4: Float, commit: Boolean) -> Unit,
    onResetEffect: (String) -> Unit,
    onDeleteEffect: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 260.dp, max = 420.dp),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Effect Chain", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = "Effects run as a chain, top to bottom",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyberCyan,
                    )
                }
                Button(
                    onClick = onOpenPresets,
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianSurfaceHigh, contentColor = TextPrimary),
                    modifier = Modifier.height(32.dp).testTag("pro_chain_presets_button"),
                ) {
                    Text("Presets", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = onOpenEffectsBrowser,
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = Color.Black),
                    modifier = Modifier.height(32.dp).testTag("pro_chain_add_effect_button"),
                ) {
                    Text("+ Effect", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Effect Chain", tint = TextSecondary)
                }
            }

            if (effectLayers.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Chain is empty. Tap + Effect or Presets to stack LUNA effects.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(effectLayers, key = { _, fx -> fx.id }) { idx, fx ->
                        val spec = LunaEffectsCatalog.resolveSpec(fx)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianSurfaceContainer)
                                .border(1.dp, if (fx.isEnabled) OutlineSubtle else StudioError.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${idx + 1}. ${fx.effectiveDisplayName()}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (fx.isEnabled) TextPrimary else TextSecondary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = { onToggleEnabled(fx.id) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = if (fx.isEnabled) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                        contentDescription = "Toggle effect visibility",
                                        tint = if (fx.isEnabled) LunaMint else TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onMoveOrder(fx.id, -1) },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Move Up", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { onMoveOrder(fx.id, +1) },
                                    enabled = idx < effectLayers.lastIndex,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Filled.ArrowDownward, contentDescription = "Move Down", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { onResetEffect(fx.id) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Filled.Restore, contentDescription = "Reset Effect", tint = CyberCyan, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { onDeleteEffect(fx.id) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Effect", tint = StudioError, modifier = Modifier.size(16.dp))
                                }
                            }

                            EffectParamSliderRow(
                                label = "Mix",
                                norm = fx.intensity,
                                spec = EffectParamSpec("Mix", 0f, 100f, 75f, "%"),
                                onChange = { onUpdateParams(fx.id, it, fx.param1, fx.param2, fx.param3, fx.param4, false) },
                                onFinish = { onUpdateParams(fx.id, fx.intensity, fx.param1, fx.param2, fx.param3, fx.param4, true) },
                            )
                            if (spec != null) {
                                EffectParamSliderRow(
                                    label = spec.param1Spec.label,
                                    norm = fx.param1,
                                    spec = spec.param1Spec,
                                    onChange = { onUpdateParams(fx.id, fx.intensity, it, fx.param2, fx.param3, fx.param4, false) },
                                    onFinish = { onUpdateParams(fx.id, fx.intensity, fx.param1, fx.param2, fx.param3, fx.param4, true) },
                                )
                                spec.param2Spec?.let { p2Spec ->
                                    EffectParamSliderRow(
                                        label = p2Spec.label,
                                        norm = fx.param2,
                                        spec = p2Spec,
                                        onChange = { onUpdateParams(fx.id, fx.intensity, fx.param1, it, fx.param3, fx.param4, false) },
                                        onFinish = { onUpdateParams(fx.id, fx.intensity, fx.param1, fx.param2, fx.param3, fx.param4, true) },
                                    )
                                }
                                spec.param3Spec?.let { p3Spec ->
                                    EffectParamSliderRow(
                                        label = p3Spec.label,
                                        norm = fx.param3,
                                        spec = p3Spec,
                                        onChange = { onUpdateParams(fx.id, fx.intensity, fx.param1, fx.param2, it, fx.param4, false) },
                                        onFinish = { onUpdateParams(fx.id, fx.intensity, fx.param1, fx.param2, fx.param3, fx.param4, true) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EffectParamSliderRow(
    label: String,
    norm: Float,
    spec: EffectParamSpec,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
) {
    val actual = spec.fromNormalized(norm)
    val valueText = if (spec.decimals > 0) {
        String.format(Locale.US, "%.${spec.decimals}f%s", actual, spec.unitSuffix)
    } else {
        "${actual.toInt()}${spec.unitSuffix}"
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.width(96.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Slider(
            value = norm.coerceIn(0f, 1f),
            onValueChange = onChange,
            onValueChangeFinished = onFinish,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = CyberCyan, activeTrackColor = CyberCyan),
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            modifier = Modifier.width(50.dp),
        )
    }
}

@Composable
fun BonesPreviewOverlay(
    bones: List<RigBone>,
    selectedBoneId: String?,
    isDrawingBoneMode: Boolean,
    onTapAddJoint: (Float, Float) -> Unit,
    onSelectBone: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bones.isEmpty() && !isDrawingBoneMode) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(isDrawingBoneMode, bones) {
                detectTapGestures { offset ->
                    val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0.05f, 0.95f)
                    val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0.05f, 0.95f)
                    if (isDrawingBoneMode) {
                        onTapAddJoint(nx, ny)
                    } else {
                        val hit = bones.minByOrNull { b ->
                            val dx = b.jointX - nx
                            val dy = b.jointY - ny
                            dx * dx + dy * dy
                        }
                        if (hit != null) onSelectBone(hit.id)
                    }
                }
            }
            .testTag("bones_preview_overlay"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            bones.forEach { bone ->
                val isSel = bone.id == selectedBoneId
                val start = Offset(bone.jointX * w, bone.jointY * h)
                val tipNorm = bone.tipPosition()
                val end = Offset(tipNorm.first * w, tipNorm.second * h)

                // Parent hierarchy dashed/thin link
                bone.parentId?.let { pid ->
                    bones.firstOrNull { it.id == pid }?.let { parent ->
                        val pStart = Offset(parent.jointX * w, parent.jointY * h)
                        drawLine(
                            color = ElectricViolet.copy(alpha = 0.6f),
                            start = pStart,
                            end = start,
                            strokeWidth = 2.5f,
                        )
                    }
                }

                // Bone diamond/wedge body
                val dx = end.x - start.x
                val dy = end.y - start.y
                val px = -dy * 0.14f
                val py = dx * 0.14f
                val mid = Offset(start.x + dx * 0.25f, start.y + dy * 0.25f)
                val bonePath = Path().apply {
                    moveTo(start.x, start.y)
                    lineTo(mid.x + px, mid.y + py)
                    lineTo(end.x, end.y)
                    lineTo(mid.x - px, mid.y - py)
                    close()
                }
                val color = if (isSel) LunaMint else CyberCyan
                drawPath(path = bonePath, color = color.copy(alpha = 0.28f))
                drawPath(path = bonePath, color = color, style = Stroke(width = if (isSel) 3.2f else 2.2f, cap = StrokeCap.Round))
                drawCircle(color = color, radius = if (isSel) 8.dp.toPx() else 6.dp.toPx(), center = start)
                drawCircle(color = Color.White, radius = 3.dp.toPx(), center = end)
            }
        }
    }
}

@Composable
fun BonesToolPanel(
    bones: List<RigBone>,
    selectedBoneId: String?,
    isDrawingBoneMode: Boolean,
    attachTargets: List<Pair<String, String>>,
    onToggleDrawBones: () -> Unit,
    onCreateBone: () -> Unit,
    onCreateChildBone: () -> Unit,
    onSelectBone: (String) -> Unit,
    onUpdateBone: (RigBone, Boolean) -> Unit,
    onDeleteBone: (String) -> Unit,
    onAttachBone: (String, String?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBone = bones.firstOrNull { it.id == selectedBoneId } ?: bones.firstOrNull()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 230.dp, max = 380.dp),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Bones Rigging", style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Bones", tint = TextSecondary)
                }
            }

            Text(
                text = if (isDrawingBoneMode) "Tap anywhere on video preview to place joint" else "Tap Draw bones and mark joints",
                style = MaterialTheme.typography.labelSmall,
                color = if (isDrawingBoneMode) LunaMint else CyberCyan,
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onToggleDrawBones,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDrawingBoneMode) LunaMint else ObsidianSurfaceHigh,
                        contentColor = if (isDrawingBoneMode) Color.Black else Color.White,
                    ),
                    modifier = Modifier.height(34.dp).testTag("bones_draw_button"),
                ) {
                    Icon(Icons.Filled.Gesture, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Draw bones", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = onCreateBone,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberCyan.copy(alpha = 0.22f), contentColor = Color.White),
                    modifier = Modifier.height(34.dp).testTag("bones_create_button"),
                ) {
                    Text("Create bone", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = onCreateChildBone,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet.copy(alpha = 0.24f), contentColor = Color.White),
                    modifier = Modifier.height(34.dp).testTag("bones_create_child_button"),
                ) {
                    Text("Create child bone", style = MaterialTheme.typography.labelSmall)
                }
            }

            if (bones.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    bones.forEach { b ->
                        val sel = b.id == activeBone?.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) LunaMint.copy(alpha = 0.22f) else ObsidianBackground)
                                .border(1.dp, if (sel) LunaMint else OutlineSubtle, RoundedCornerShape(8.dp))
                                .clickable { onSelectBone(b.id) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(b.name, style = MaterialTheme.typography.labelSmall, color = if (sel) Color.White else TextSecondary)
                        }
                    }
                }
            }

            if (activeBone != null) {
                BoneSlider("Spin", activeBone.spinDeg, -180f..180f, "°",
                    onChange = { onUpdateBone(activeBone.copy(spinDeg = it), false) },
                    onDone = { onUpdateBone(activeBone, true) },
                )
                BoneSlider("Position X", activeBone.jointX, 0.05f..0.95f, "",
                    onChange = { onUpdateBone(activeBone.copy(jointX = it), false) },
                    onDone = { onUpdateBone(activeBone, true) },
                )
                BoneSlider("Position Y", activeBone.jointY, 0.05f..0.95f, "",
                    onChange = { onUpdateBone(activeBone.copy(jointY = it), false) },
                    onDone = { onUpdateBone(activeBone, true) },
                )
                BoneSlider("Length", activeBone.lengthNorm, 0.05f..0.60f, "",
                    onChange = { onUpdateBone(activeBone.copy(lengthNorm = it), false) },
                    onDone = { onUpdateBone(activeBone, true) },
                )

                Text("Attach layer", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activeBone.attachedItemId == null) CyberCyan.copy(alpha = 0.2f) else ObsidianBackground)
                            .border(1.dp, OutlineSubtle, RoundedCornerShape(8.dp))
                            .clickable { onAttachBone(activeBone.id, null) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("None", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    attachTargets.forEach { (id, label) ->
                        val attached = activeBone.attachedItemId == id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (attached) LunaMint.copy(alpha = 0.22f) else ObsidianBackground)
                                .border(1.dp, if (attached) LunaMint else OutlineSubtle, RoundedCornerShape(8.dp))
                                .clickable { onAttachBone(activeBone.id, id) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(StudioError.copy(alpha = 0.2f))
                            .clickable { onDeleteBone(activeBone.id) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("Delete Bone", style = MaterialTheme.typography.labelSmall, color = StudioError)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoneSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    suffix: String,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.width(74.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
        )
        Text(
            text = if (suffix == "°") "${value.toInt()}°" else String.format(Locale.US, "%.2f", value),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            modifier = Modifier.width(44.dp),
        )
    }
}

@Composable
fun RemoveBgDepthSheet(
    clip: VideoClipSegment,
    onUpdateClip: ((VideoClipSegment) -> VideoClipSegment) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Pro Isolation & Depth", style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Remove Background", style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                Switch(
                    checked = clip.removeBackground,
                    onCheckedChange = { checked -> onUpdateClip { it.copy(removeBackground = checked) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = LunaMint),
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val depthPct = (clip.depthAmount.coerceIn(0f, 1f) * 100f)
                Text("Depth", style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.width(64.dp))
                Slider(
                    value = depthPct,
                    onValueChange = { v ->
                        val clampedNorm = (v.coerceIn(0f, 100f) / 100f).coerceIn(0f, 1f)
                        onUpdateClip { it.copy(depthAmount = clampedNorm) }
                    },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = CyberCyan, activeTrackColor = CyberCyan),
                )
                Text("${depthPct.roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.width(40.dp))
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Motion Tracking", style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                Switch(
                    checked = clip.motionTrackEnabled,
                    onCheckedChange = { checked -> onUpdateClip { it.copy(motionTrackEnabled = checked) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = CyberCyan),
                )
            }
        }
    }
}

@Composable
fun LunaNodeTopBar(
    bones: List<RigBone>,
    selectedNodeKey: String,
    onSelectNodeKey: (String) -> Unit,
    onAddNodeEffect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0D1426))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeGraphChip("Root", selectedNodeKey == "root") { onSelectNodeKey("root") }
        val boneLabel = bones.firstOrNull()?.name ?: "Bone 1"
        NodeGraphChip(boneLabel, selectedNodeKey == "bone") { onSelectNodeKey("bone") }
        NodeGraphChip("Video (audio)", selectedNodeKey == "audio") { onSelectNodeKey("audio") }
        NodeGraphChip("Video", selectedNodeKey == "video") { onSelectNodeKey("video") }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0xFF1D4ED8))
                .clickable(onClick = onAddNodeEffect)
                .testTag("node_top_add_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Add Node", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun NodeGraphChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color(0xFF2563EB) else Color(0xFF172554))
            .border(1.dp, if (selected) Color(0xFF60A5FA) else Color(0xFF1E3A8A), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
    }
}

@Composable
fun LunaNodeInspectorPanel(
    clip: VideoClipSegment,
    evaluatedTransform: TransformSettings,
    hasKeyframeAtPlayhead: Boolean,
    linkTargets: List<Pair<String, String>>,
    onUpdateTransform: (TransformSettings) -> Unit,
    onToggleKeyframe: () -> Unit,
    onUpdateClipProps: ((VideoClipSegment) -> VideoClipSegment) -> Unit,
    onOpenEffectsBrowser: () -> Unit,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showMore by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth().heightIn(max = 360.dp),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Node Inspector • Transform", style = MaterialTheme.typography.titleSmall, color = LunaMint, modifier = Modifier.weight(1f))
                Text(
                    text = "+ FX",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Black,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(LunaMint)
                        .clickable(onClick = onOpenEffectsBrowser)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                if (onClose != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Inspector", tint = TextSecondary)
                    }
                }
            }

            // Position (-100..+100 UI mapped to -1f..+1f normalized)
            NodeInspectorRow("Position", hasKeyframeAtPlayhead, onToggleKeyframe) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactValSlider("X", evaluatedTransform.posX.coerceIn(-1f, 1f) * 100f, -100f..100f, Modifier.weight(1f)) { v ->
                        onUpdateTransform(evaluatedTransform.copy(posX = (v.coerceIn(-100f, 100f) / 100f).coerceIn(-1f, 1f)))
                    }
                    CompactValSlider("Y", evaluatedTransform.posY.coerceIn(-1f, 1f) * 100f, -100f..100f, Modifier.weight(1f)) { v ->
                        onUpdateTransform(evaluatedTransform.copy(posY = (v.coerceIn(-100f, 100f) / 100f).coerceIn(-1f, 1f)))
                    }
                }
            }

            // Scale (10%..300%) + linked chain toggle
            NodeInspectorRow(
                label = "Scale",
                keyed = hasKeyframeAtPlayhead,
                onKeyframe = onToggleKeyframe,
                extraAction = {
                    IconButton(
                        onClick = {
                            onUpdateTransform(evaluatedTransform.copy(scaleXLinked = !evaluatedTransform.scaleXLinked))
                        },
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = if (evaluatedTransform.scaleXLinked) Icons.Filled.Link else Icons.Filled.LinkOff,
                            contentDescription = "Link Scale X and Y",
                            tint = if (evaluatedTransform.scaleXLinked) LunaMint else TextSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                },
            ) {
                if (evaluatedTransform.scaleXLinked) {
                    CompactValSlider("Uniform", evaluatedTransform.zoomPercent.coerceIn(10f, 300f), 10f..300f, Modifier.fillMaxWidth()) { v ->
                        val clamped = v.coerceIn(10f, 300f)
                        onUpdateTransform(evaluatedTransform.copy(zoomPercent = clamped, scaleXPercent = clamped, scaleYPercent = clamped))
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactValSlider("X%", evaluatedTransform.scaleXPercent.coerceIn(10f, 300f), 10f..300f, Modifier.weight(1f)) { v ->
                            onUpdateTransform(evaluatedTransform.copy(scaleXPercent = v.coerceIn(10f, 300f)))
                        }
                        CompactValSlider("Y%", evaluatedTransform.scaleYPercent.coerceIn(10f, 300f), 10f..300f, Modifier.weight(1f)) { v ->
                            onUpdateTransform(evaluatedTransform.copy(scaleYPercent = v.coerceIn(10f, 300f)))
                        }
                    }
                }
            }

            // Pivot
            NodeInspectorRow("Pivot", hasKeyframeAtPlayhead, onToggleKeyframe) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactValSlider("PX", evaluatedTransform.pivotX.coerceIn(-0.5f, 0.5f), -0.5f..0.5f, Modifier.weight(1f)) {
                        onUpdateTransform(evaluatedTransform.copy(pivotX = it.coerceIn(-0.5f, 0.5f)))
                    }
                    CompactValSlider("PY", evaluatedTransform.pivotY.coerceIn(-0.5f, 0.5f), -0.5f..0.5f, Modifier.weight(1f)) {
                        onUpdateTransform(evaluatedTransform.copy(pivotY = it.coerceIn(-0.5f, 0.5f)))
                    }
                }
            }

            // Rotation
            NodeInspectorRow("Rotation", hasKeyframeAtPlayhead, onToggleKeyframe) {
                CompactValSlider("Deg", evaluatedTransform.rotateDeg, -180f..180f, Modifier.fillMaxWidth()) {
                    onUpdateTransform(evaluatedTransform.copy(rotateDeg = it))
                }
            }

            // Opacity
            NodeInspectorRow("Opacity", hasKeyframeAtPlayhead, onToggleKeyframe) {
                CompactValSlider("%", clip.opacity * 100f, 0f..100f, Modifier.fillMaxWidth()) { pct ->
                    onUpdateClipProps { it.copy(opacity = (pct / 100f).coerceIn(0f, 1f)) }
                }
            }

            // More... expandable
            Text(
                text = if (showMore) "Hide More ▲" else "More... (Audio, Link to, Motion Blur) ▼",
                style = MaterialTheme.typography.labelMedium,
                color = CyberCyan,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showMore = !showMore }
                    .padding(vertical = 4.dp)
                    .testTag("node_inspector_more_button"),
            )

            if (showMore) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Audio (${clip.volumePercent}%)", style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.width(86.dp))
                    Slider(
                        value = clip.volumePercent.toFloat(),
                        onValueChange = { v -> onUpdateClipProps { it.copy(volumePercent = v.toInt(), isMuted = v < 1f) } },
                        valueRange = 0f..200f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = LunaMint, activeTrackColor = LunaMint),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Motion Blur", style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = clip.motionBlur.enabled,
                        onCheckedChange = { enabled -> onUpdateClipProps { it.copy(motionBlur = it.motionBlur.copy(enabled = enabled)) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = LunaMint),
                    )
                }
                Text("Link to", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (clip.linkedTargetId == null) LunaMint.copy(alpha = 0.2f) else ObsidianBackground)
                            .border(1.dp, OutlineSubtle, RoundedCornerShape(8.dp))
                            .clickable { onUpdateClipProps { it.copy(linkedTargetId = null) } }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("None", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    linkTargets.forEach { (id, label) ->
                        val linked = clip.linkedTargetId == id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (linked) LunaMint.copy(alpha = 0.2f) else ObsidianBackground)
                                .border(1.dp, if (linked) LunaMint else OutlineSubtle, RoundedCornerShape(8.dp))
                                .clickable { onUpdateClipProps { it.copy(linkedTargetId = id) } }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeInspectorRow(
    label: String,
    keyed: Boolean,
    onKeyframe: () -> Unit,
    extraAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianSurfaceContainer)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary, modifier = Modifier.weight(1f))
            extraAction?.invoke()
            Text(
                text = "◆",
                fontSize = 14.sp,
                color = if (keyed) LunaMint else TextSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onKeyframe)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        content()
    }
}

@Composable
private fun CompactValSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onChange: (Float) -> Unit,
) {
    Row(modifier = modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
        val clamped = value.coerceIn(range.start, range.endInclusive)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.width(34.dp))
        Slider(
            value = clamped,
            onValueChange = { onChange(it.coerceIn(range.start, range.endInclusive)) },
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = CyberCyan, activeTrackColor = CyberCyan),
        )
        val readoutText = if (range.endInclusive - range.start >= 50f) {
            "${clamped.roundToInt()}"
        } else {
            String.format(Locale.US, "%.1f", clamped)
        }
        Text(
            text = readoutText,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            modifier = Modifier.width(38.dp),
        )
    }
}
