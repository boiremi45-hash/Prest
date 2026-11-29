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
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.unit.dp
import com.example.data.model.CcPreset
import com.example.data.model.CcSortMode
import com.example.ui.components.AddMoreCcCard
import com.example.ui.components.CcLibraryCard
import com.example.ui.components.DEFAULT_CC_FOLDERS
import com.example.ui.components.SaveCcPopupDialog
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

enum class PresetSheetTab(val label: String) {
    MY_CCS("My CCs"),
    ALL("All"),
    RECENT("Recent"),
    FAVORITES("Favourites"),
    FOLDERS("Folders"),
}

@Composable
fun PresetsProSheet(
    presets: List<CcPreset>,
    activePresetId: String,
    activeClipCc: CcPreset?,
    fitToClip: Boolean,
    recentIds: List<String>,
    folderMap: Map<String, String>,
    onToggleFitToClip: (Boolean) -> Unit,
    onApplyPresetWithFit: (CcPreset) -> Unit,
    onToggleFavorite: (CcPreset) -> Unit,
    onAssignFolder: (CcPreset, String) -> Unit,
    onSaveClipCc: (name: String, folder: String) -> Unit,
    onRenameCc: (CcPreset, String) -> Unit,
    onDuplicateCc: (CcPreset) -> Unit,
    onShareCcXml: (CcPreset) -> Unit,
    onDeleteCc: (String) -> Unit,
    onImportMultiplePresets: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf(PresetSheetTab.MY_CCS) }
    var selectedFolder by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(CcSortMode.RECENT) }
    var showSavePopup by remember { mutableStateOf(false) }

    val myCcsCount = remember(presets) { presets.count { it.isUserCc() } }

    val availableFolders = remember(presets, folderMap) {
        (listOf("All") + DEFAULT_CC_FOLDERS.filter { it != "Custom" } + presets.map {
            folderMap[it.id.ifBlank { it.name }] ?: it.folderName.ifBlank { "My CCs" }
        }).distinct()
    }

    val displayedPresets = remember(presets, selectedTab, recentIds, folderMap, selectedFolder, searchQuery, sortMode) {
        val tabFiltered = when (selectedTab) {
            PresetSheetTab.MY_CCS -> presets.filter { it.isUserCc() }
            PresetSheetTab.ALL -> presets
            PresetSheetTab.RECENT -> {
                val map = presets.associateBy { it.id }
                val rec = recentIds.mapNotNull { map[it] }
                rec.ifEmpty { presets.sortedByDescending { it.usageCount }.take(10) }
            }
            PresetSheetTab.FAVORITES -> presets.filter { it.isFavorite }
            PresetSheetTab.FOLDERS -> if (selectedFolder == "All") {
                presets
            } else {
                presets.filter {
                    val f = folderMap[it.id.ifBlank { it.name }] ?: it.folderName.ifBlank { "My CCs" }
                    f.equals(selectedFolder, ignoreCase = true)
                }
            }
        }

        val q = searchQuery.trim().lowercase(Locale.US)
        val searched = if (q.isEmpty()) tabFiltered else {
            tabFiltered.filter {
                it.name.lowercase(Locale.US).contains(q) ||
                    it.fileName.lowercase(Locale.US).contains(q) ||
                    it.folderName.lowercase(Locale.US).contains(q) ||
                    it.tags.any { t -> t.lowercase(Locale.US).contains(q) }
            }
        }

        when (sortMode) {
            CcSortMode.RECENT -> searched.sortedByDescending { maxOf(it.updatedAtMillis, it.createdAtMillis) }
            CcSortMode.NAME_AZ -> searched.sortedBy { it.name.lowercase(Locale.US) }
            CcSortMode.FAVOURITES -> searched.sortedWith(
                compareByDescending<CcPreset> { it.isFavorite }
                    .thenByDescending { maxOf(it.updatedAtMillis, it.createdAtMillis) }
            )
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 340.dp, max = 490.dp),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header: Title + [Save CC] + [+ Add XML CC] + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "My CCs ($myCcsCount)",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (activeClipCc != null && (activeClipCc.hasAnyVisualEffect() || activeClipCc.name.isNotBlank())) {
                    Button(
                        onClick = { showSavePopup = true },
                        colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp).testTag("presets_save_cc_button"),
                    ) {
                        Icon(Icons.Filled.BookmarkAdded, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save CC", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Button(
                    onClick = onImportMultiplePresets,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp).testTag("import_luna_preset_button"),
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("+ Add XML CC", style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close CC Presets", tint = TextSecondary)
                }
            }

            // Search + Sort row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search CCs...", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LunaMint,
                        unfocusedBorderColor = OutlineSubtle,
                        focusedContainerColor = ObsidianSurfaceContainer,
                        unfocusedContainerColor = ObsidianSurfaceContainer,
                    ),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("presets_sheet_search_input"),
                )
                CcSortMode.entries.forEach { mode ->
                    val sel = sortMode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) CyberCyan.copy(alpha = 0.22f) else ObsidianBackground)
                            .border(1.dp, if (sel) CyberCyan else OutlineSubtle, RoundedCornerShape(8.dp))
                            .clickable { sortMode = mode }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Text(mode.label, style = MaterialTheme.typography.labelSmall, color = if (sel) Color.White else TextSecondary)
                    }
                }
            }

            // Fit to clip toggle card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianSurfaceContainer)
                    .border(1.dp, OutlineSubtle, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Fit keyframes to clip", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text("Stretch CC keyframes across clip duration", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Switch(
                    checked = fitToClip,
                    onCheckedChange = onToggleFitToClip,
                    modifier = Modifier.testTag("preset_fit_to_clip_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = LunaMint),
                )
            }

            // Tabs: My CCs (N) / All / Recent / Favourites / Folders
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PresetSheetTab.entries.forEach { tab ->
                    val sel = selectedTab == tab
                    val label = if (tab == PresetSheetTab.MY_CCS) "My CCs ($myCcsCount)" else tab.label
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
                            text = label,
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

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Always show "+ Add More" card at the top of My CCs (and All)
                if (selectedTab == PresetSheetTab.MY_CCS || selectedTab == PresetSheetTab.ALL) {
                    item(key = "sheet_add_more_cc") {
                        AddMoreCcCard(onClick = onImportMultiplePresets)
                    }
                }

                if (displayedPresets.isEmpty()) {
                    item(key = "sheet_empty_ccs") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No CCs here yet. Tap + Add XML CC or Save CC to add yours permanently.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                } else {
                    items(displayedPresets, key = { it.id.ifBlank { it.fileName + it.name } }) { preset ->
                        val active = preset.id.isNotBlank() && preset.id == activePresetId
                        val currentFolder = folderMap[preset.id.ifBlank { preset.name }] ?: preset.folderName.ifBlank { "My CCs" }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CcLibraryCard(
                                cc = preset,
                                isActive = active,
                                folderLabel = currentFolder,
                                onTapApply = { onApplyPresetWithFit(preset) },
                                onToggleFavorite = { onToggleFavorite(preset) },
                                onRename = { newName -> onRenameCc(preset, newName) },
                                onDuplicate = { onDuplicateCc(preset) },
                                onShareXml = { onShareCcXml(preset) },
                                onDelete = { onDeleteCc(preset.id) },
                            )
                            if (selectedTab == PresetSheetTab.FOLDERS) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    DEFAULT_CC_FOLDERS.filter { it != "Custom" }.forEach { targetFolder ->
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

    if (showSavePopup && activeClipCc != null) {
        SaveCcPopupDialog(
            initialName = activeClipCc.name.ifBlank { "My Custom CC" },
            defaultFolder = activeClipCc.folderName.ifBlank { "My CCs" },
            existingFolders = availableFolders.filter { it != "All" },
            onDismiss = { showSavePopup = false },
            onSave = { name, folder ->
                showSavePopup = false
                onSaveClipCc(name, folder)
            },
        )
    }
}
