package com.example.ui.ffx

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ffx.FfxPreset
import com.example.domain.ffx.FfxPresetSource
import com.example.domain.ffx.FfxPresetType
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextSecondary

@Composable
fun FfxMyPackList(
    presets: List<FfxPreset>,
    activeFfxId: String?,
    searchQuery: String,
    onTogglePresetEnabled: (FfxPreset) -> Unit,
    onOpenChainEditor: (FfxPreset) -> Unit,
    onApplySelected: (FfxPreset) -> Unit,
    onApplyAllClips: (FfxPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = searchQuery.trim().lowercase()
    val filtered = presets.filter { p ->
        q.isEmpty() ||
            p.name.lowercase().contains(q) ||
            p.type.badge.lowercase().contains(q) ||
            p.summary.lowercase().contains(q) ||
            p.effects.any { it.displayName.lowercase().contains(q) }
    }

    val reverseGroup = filtered.filter { it.type == FfxPresetType.REVERSE }
    val ccGroup = filtered.filter { it.type == FfxPresetType.CC }
    val shakeTransGroup = filtered.filter {
        it.type == FfxPresetType.SHAKE || it.type == FfxPresetType.TRANSITION
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("ffx_my_pack_list"),
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (reverseGroup.isNotEmpty()) {
            item(key = "hdr_reverse") {
                FfxGroupHeader(title = "REVERSE (${reverseGroup.size})", accent = ElectricViolet)
            }
            items(reverseGroup, key = { it.id }) { p ->
                FfxPresetCard(
                    preset = p,
                    isActive = p.id == activeFfxId,
                    onToggleEnabled = { onTogglePresetEnabled(p) },
                    onEditChain = { onOpenChainEditor(p) },
                    onApplySelected = { onApplySelected(p) },
                    onApplyAllClips = { onApplyAllClips(p) },
                )
            }
        }

        if (ccGroup.isNotEmpty()) {
            item(key = "hdr_cc") {
                FfxGroupHeader(title = "CC (${ccGroup.size})", accent = LunaMint)
            }
            items(ccGroup, key = { it.id }) { p ->
                FfxPresetCard(
                    preset = p,
                    isActive = p.id == activeFfxId,
                    onToggleEnabled = { onTogglePresetEnabled(p) },
                    onEditChain = { onOpenChainEditor(p) },
                    onApplySelected = { onApplySelected(p) },
                    onApplyAllClips = { onApplyAllClips(p) },
                )
            }
        }

        if (shakeTransGroup.isNotEmpty()) {
            item(key = "hdr_shake_trans") {
                FfxGroupHeader(title = "SHAKE & TRANSITION (${shakeTransGroup.size})", accent = CyberCyan)
            }
            items(shakeTransGroup, key = { it.id }) { p ->
                FfxPresetCard(
                    preset = p,
                    isActive = p.id == activeFfxId,
                    onToggleEnabled = { onTogglePresetEnabled(p) },
                    onEditChain = { onOpenChainEditor(p) },
                    onApplySelected = { onApplySelected(p) },
                    onApplyAllClips = { onApplyAllClips(p) },
                )
            }
        }
    }
}

@Composable
private fun FfxGroupHeader(title: String, accent: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 16.dp)
                .clip(RoundedCornerShape(50))
                .background(accent),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = accent,
        )
    }
}

@Composable
private fun FfxPresetCard(
    preset: FfxPreset,
    isActive: Boolean,
    onToggleEnabled: () -> Unit,
    onEditChain: () -> Unit,
    onApplySelected: () -> Unit,
    onApplyAllClips: () -> Unit,
) {
    Surface(
        color = ObsidianSurfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (isActive) LunaMint else OutlineSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onApplySelected() }
            .testTag("ffx_card_${preset.id}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Before / After split preview thumbnail
                FfxBeforeAfterThumb(preset = preset)

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FfxTypeBadge(preset.type)
                        if (preset.source == FfxPresetSource.IMPORTED) {
                            Surface(
                                color = CyberCyan.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "IMPORTED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberCyan,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = preset.summary.ifBlank { "${preset.effects.size} effects in chain" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Switch(
                    checked = preset.isEnabled,
                    onCheckedChange = { onToggleEnabled() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianBackground,
                        checkedTrackColor = LunaMint,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onEditChain,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Chain", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }

                Button(
                    onClick = onApplySelected,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LunaMint,
                        contentColor = ObsidianBackground,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text("Apply Selected Clip", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onApplyAllClips,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("All Clips", color = CyberCyan, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FfxBeforeAfterThumb(preset: FfxPreset) {
    val before = Color(preset.beforeTintArgb)
    val afterA = Color(preset.afterTintArgb)
    val afterB = Color(preset.afterAccentArgb)
    Box(
        modifier = Modifier
            .size(width = 66.dp, height = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Brush.verticalGradient(listOf(before, before.copy(alpha = 0.55f)))),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text("B", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(bottom = 2.dp))
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.75f)),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Brush.linearGradient(listOf(afterA, afterB))),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text("A", style = MaterialTheme.typography.labelSmall, color = ObsidianBackground, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}
