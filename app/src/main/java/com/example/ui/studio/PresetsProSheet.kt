package com.example.ui.studio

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.FfxPreset
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class PresetSheetTab(val label: String) {
    SAVED("Saved"),
    RECENT("Recent"),
    FAVORITES("Favourites"),
    FOLDERS("Folders"),
}

private val PRESET_FOLDER_OPTIONS = listOf("General", "Velocity", "Cinema", "Glitch", "Pro FX")

@Composable
fun PresetsProSheet(
    presets: List<FfxPreset>,
    activePresetId: String,
    fitToClip: Boolean,
    recentIds: List<String>,
    folderMap: Map<String, String>,
    onToggleFitToClip: (Boolean) -> Unit,
    onApplyPresetWithFit: (FfxPreset) -> Unit,
    onToggleFavorite: (FfxPreset) -> Unit,
    onAssignFolder: (FfxPreset, String) -> Unit,
    onImportMultiplePresets: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf(PresetSheetTab.SAVED) }
    var selectedFolder by remember { mutableStateOf("All") }

    val availableFolders = remember(presets, folderMap) {
        (listOf("All") + PRESET_FOLDER_OPTIONS + presets.map {
            folderMap[it.id.ifBlank { it.name }] ?: it.folderName.ifBlank { "General" }
        }).distinct()
    }

    val displayedPresets = remember(presets, selectedTab, recentIds, folderMap, selectedFolder) {
        when (selectedTab) {
            PresetSheetTab.SAVED -> presets
            PresetSheetTab.RECENT -> {
                val map = presets.associateBy { it.id }
                val rec = recentIds.mapNotNull { map[it] }
                rec.ifEmpty { presets.sortedByDescending { it.usageCount }.take(8) }
            }
            PresetSheetTab.FAVORITES -> presets.filter { it.isFavorite }
            PresetSheetTab.FOLDERS -> if (selectedFolder == "All") {
                presets
            } else {
                presets.filter {
                    val f = folderMap[it.id.ifBlank { it.name }] ?: it.folderName.ifBlank { "General" }
                    f.equals(selectedFolder, ignoreCase = true)
                }
            }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 320.dp, max = 440.dp),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Title + Import button + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LUNA Presets",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    onClick = onImportMultiplePresets,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("import_luna_preset_button"),
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Import LUNA preset", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Presets", tint = TextSecondary)
                }
            }

            // Fit to clip toggle card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianSurfaceContainer)
                    .border(1.dp, OutlineSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Fit to clip",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = "The preset's keyframes stretch to end of clip",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
                Switch(
                    checked = fitToClip,
                    onCheckedChange = onToggleFitToClip,
                    modifier = Modifier.testTag("preset_fit_to_clip_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = LunaMint,
                    ),
                )
            }

            // Tabs: Saved / Recent / Favourites / Folders
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PresetSheetTab.entries.forEach { tab ->
                    val sel = selectedTab == tab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) CyberCyan.copy(alpha = 0.2f) else ObsidianBackground)
                            .border(1.dp, if (sel) CyberCyan else OutlineSubtle, RoundedCornerShape(10.dp))
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("presets_tab_${tab.name.lowercase()}"),
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sel) Color.White else TextSecondary,
                        )
                    }
                }
            }

            if (selectedTab == PresetSheetTab.FOLDERS) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    availableFolders.forEach { folder ->
                        val sel = selectedFolder == folder
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (sel) LunaMint.copy(alpha = 0.2f) else ObsidianBackground)
                                .border(1.dp, if (sel) LunaMint else OutlineSubtle, RoundedCornerShape(9.dp))
                                .clickable { selectedFolder = folder }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = if (sel) LunaMint else TextSecondary, modifier = Modifier.size(13.dp))
                            Text(folder, style = MaterialTheme.typography.labelSmall, color = if (sel) Color.White else TextSecondary)
                        }
                    }
                }
            }

            if (displayedPresets.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No presets in this section yet. Import .ffx, .nv, .cube, .json, .xml or .zip files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(displayedPresets, key = { it.id.ifBlank { it.fileName + it.name } }) { preset ->
                        val active = preset.id.isNotBlank() && preset.id == activePresetId
                        val currentFolder = folderMap[preset.id.ifBlank { preset.name }] ?: preset.folderName.ifBlank { "General" }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) ElectricViolet.copy(alpha = 0.16f) else ObsidianSurfaceContainer)
                                .border(
                                    width = if (active) 1.5.dp else 1.dp,
                                    color = if (active) ElectricViolet else OutlineSubtle,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { onApplyPresetWithFit(preset) }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("pro_preset_row_${preset.id.ifBlank { preset.name }}"),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${preset.presetFormat} • ${preset.category} • $currentFolder",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                                IconButton(
                                    onClick = { onToggleFavorite(preset) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (preset.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                                        contentDescription = "Toggle favorite",
                                        tint = if (preset.isFavorite) StudioAmber else TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            if (selectedTab == PresetSheetTab.FOLDERS) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    PRESET_FOLDER_OPTIONS.forEach { targetFolder ->
                                        val isHere = currentFolder.equals(targetFolder, ignoreCase = true)
                                        Text(
                                            text = targetFolder,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isHere) Color.Black else TextSecondary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isHere) LunaMint else ObsidianBackground)
                                                .clickable { onAssignFolder(preset, targetFolder) }
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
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
}
