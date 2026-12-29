package com.example.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.CcPreset
import com.example.data.model.CcSortMode
import com.example.data.model.PresetCategory
import com.example.domain.video.UiState
import com.example.ui.components.AddMoreCcCard
import com.example.ui.components.CcLibraryCard
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.ui.home.LunaGlowIconBadge
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceLow
import com.example.ui.theme.OutlineSubtle
import java.util.Locale

@Composable
fun LibraryScreen(
    presetsState: UiState<List<CcPreset>>,
    activePresetId: String,
    onImportCcClick: () -> Unit,
    onApplyPreset: (CcPreset) -> Unit,
    onToggleFavorite: (CcPreset) -> Unit,
    onRenamePreset: (CcPreset, String) -> Unit,
    onDuplicatePreset: (CcPreset) -> Unit,
    onExportXmlFile: (CcPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onSeedStarterPack: () -> Unit,
    ffxPresets: List<com.example.domain.ffx.FfxPreset> = com.example.domain.ffx.LunaFfxMyPack.presets,
    activeFfxId: String? = null,
    onOpenFfxImport: () -> Unit = {},
    onToggleFfxEnabled: (com.example.domain.ffx.FfxPreset) -> Unit = {},
    onEditFfxChain: (com.example.domain.ffx.FfxPreset) -> Unit = {},
    onApplyFfxSelected: (com.example.domain.ffx.FfxPreset) -> Unit = {},
    onApplyFfxAllClips: (com.example.domain.ffx.FfxPreset) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var sortMode by remember { mutableStateOf(CcSortMode.RECENT) }
    var showMyPackTab by remember { mutableStateOf(true) }

    val allCcs = (presetsState as? UiState.Success)?.data.orEmpty()
    val myCcsCount = remember(allCcs) { allCcs.count { it.isUserCc() } }

    val filterOptions = remember(myCcsCount) {
        listOf("All", "My CCs ($myCcsCount)", "XML CC", "3D LUT", "Favourites") +
            PresetCategory.entries.map { it.label }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                LunaGlowIconBadge(
                    colors = listOf(LunaMint, CyberCyan),
                    size = 40.dp,
                    glowAlpha = 0.35f,
                ) {
                    Icon(
                        imageVector = Icons.Filled.CollectionsBookmark,
                        contentDescription = null,
                        tint = ObsidianBackground,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "LUNA Presets",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${ffxPresets.size} FFX presets • $myCcsCount XML/LUT CCs",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedButton(
                onClick = onImportCcClick,
                shape = RoundedCornerShape(50),
                border = androidx.compose.foundation.BorderStroke(1.dp, LunaMint.copy(alpha = 0.7f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.testTag("import_cc_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.FileUpload,
                    contentDescription = null,
                    tint = LunaMint,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "XML CC",
                    color = LunaMint,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // TWO BIG TOP BUTTONS: My Pack (28 Presets) & Import New FFX - Let AI Read It
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { showMyPackTab = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (showMyPackTab) LunaMint else ObsidianSurfaceContainer,
                    contentColor = if (showMyPackTab) ObsidianBackground else Color.White,
                ),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ffx_my_pack_button"),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "My Pack",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    Text(
                        text = "${ffxPresets.size} Presets Inside",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            Button(
                onClick = onOpenFfxImport,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberCyan.copy(alpha = 0.22f),
                    contentColor = CyberCyan,
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, CyberCyan.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ffx_import_ai_button"),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Import New FFX",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    Text(
                        text = "Let AI Read It",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = showMyPackTab,
                onClick = { showMyPackTab = true },
                label = { Text("My Pack (${ffxPresets.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = LunaMintContainer,
                    selectedLabelColor = LunaMint,
                ),
            )
            FilterChip(
                selected = !showMyPackTab,
                onClick = { showMyPackTab = false },
                label = { Text("XML & LUT Vault ($myCcsCount)") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CyberCyan.copy(alpha = 0.2f),
                    selectedLabelColor = CyberCyan,
                ),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    text = if (showMyPackTab) "Search FFX preset, Reverse, CC, Shake..." else "Search XML CC, .cube LUT, or tag...",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "Search presets",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LunaMint,
                unfocusedBorderColor = OutlineSubtle,
                focusedContainerColor = ObsidianSurfaceContainer,
                unfocusedContainerColor = ObsidianSurfaceContainer,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("library_search_input"),
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (showMyPackTab) {
            com.example.ui.ffx.FfxMyPackList(
                presets = ffxPresets,
                activeFfxId = activeFfxId,
                searchQuery = searchQuery,
                onTogglePresetEnabled = onToggleFfxEnabled,
                onOpenChainEditor = onEditFfxChain,
                onApplySelected = onApplyFfxSelected,
                onApplyAllClips = onApplyFfxAllClips,
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        // Sort Row: Recent / A-Z / Favourites
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Sort:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CcSortMode.entries.forEach { mode ->
                val sel = sortMode == mode
                FilterChip(
                    selected = sel,
                    onClick = { sortMode = mode },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberCyan.copy(alpha = 0.2f),
                        selectedLabelColor = CyberCyan,
                        containerColor = ObsidianSurfaceContainer,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Category / Folder Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filterOptions.forEach { category ->
                val isMyCcTab = category.startsWith("My CCs")
                val selected = selectedFilter == category || (isMyCcTab && selectedFilter.startsWith("My CCs"))
                FilterChip(
                    selected = selected,
                    onClick = { selectedFilter = if (isMyCcTab) "My CCs" else category },
                    label = { Text(category, style = MaterialTheme.typography.labelLarge) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LunaMintContainer,
                        selectedLabelColor = LunaMint,
                        containerColor = ObsidianSurfaceContainer,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = OutlineSubtle,
                        selectedBorderColor = LunaMint,
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (presetsState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LunaMint)
                }
            }
            is UiState.Error -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                ) {
                    Text(
                        text = presetsState.message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            is UiState.Success -> {
                val filtered = remember(presetsState.data, searchQuery, selectedFilter, sortMode) {
                    val base = presetsState.data.filter { preset ->
                        val matchesCategory = when {
                            selectedFilter == "All" -> true
                            selectedFilter.startsWith("My CCs") -> preset.isUserCc()
                            selectedFilter == "Favourites" -> preset.isFavorite
                            selectedFilter == "3D LUT" -> preset.presetFormat == "CUBE_LUT" || preset.lutSize >= 2
                            selectedFilter == "XML CC" -> preset.presetFormat != "CUBE_LUT"
                            else -> preset.category == selectedFilter || preset.folderName.equals(selectedFilter, ignoreCase = true)
                        }
                        val q = searchQuery.trim().lowercase(Locale.US)
                        val matchesQuery = q.isEmpty() ||
                            preset.name.lowercase(Locale.US).contains(q) ||
                            preset.fileName.lowercase(Locale.US).contains(q) ||
                            preset.folderName.lowercase(Locale.US).contains(q) ||
                            preset.effectModules.any { it.lowercase(Locale.US).contains(q) } ||
                            preset.tags.any { it.lowercase(Locale.US).contains(q) }
                        matchesCategory && matchesQuery
                    }
                    when (sortMode) {
                        CcSortMode.RECENT -> base.sortedByDescending { maxOf(it.updatedAtMillis, it.createdAtMillis) }
                        CcSortMode.NAME_AZ -> base.sortedBy { it.name.lowercase(Locale.US) }
                        CcSortMode.FAVOURITES -> base.sortedWith(
                            compareByDescending<CcPreset> { it.isFavorite }
                                .thenByDescending { maxOf(it.updatedAtMillis, it.createdAtMillis) }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "add_more_cc_top") {
                        AddMoreCcCard(onClick = onImportCcClick)
                    }

                    if (filtered.isEmpty()) {
                        item(key = "empty_vault_state") {
                            EmptyVaultCard(
                                hasAny = presetsState.data.isNotEmpty(),
                                isMyCcsFilter = selectedFilter.startsWith("My CCs"),
                                onImportClick = onImportCcClick,
                                onSeedStarterPack = onSeedStarterPack,
                            )
                        }
                    } else {
                        items(filtered, key = { it.id.ifBlank { it.fileName + it.name } }) { preset ->
                            CcLibraryCard(
                                cc = preset,
                                isActive = preset.id.isNotBlank() && preset.id == activePresetId,
                                folderLabel = preset.folderName.ifBlank { "My CCs" },
                                onTapApply = { onApplyPreset(preset) },
                                onToggleFavorite = { onToggleFavorite(preset) },
                                onRename = { newName -> onRenamePreset(preset, newName) },
                                onDuplicate = { onDuplicatePreset(preset) },
                                onShareXml = { onExportXmlFile(preset) },
                                onDelete = { onDeletePreset(preset.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyVaultCard(
    hasAny: Boolean,
    isMyCcsFilter: Boolean,
    onImportClick: () -> Unit,
    onSeedStarterPack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow)))
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f))),
                RoundedCornerShape(22.dp),
            )
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LunaGlowIconBadge(
            colors = listOf(LunaMint, CyberCyan),
            size = 56.dp,
            glowAlpha = 0.36f,
        ) {
            Icon(Icons.Filled.MovieFilter, contentDescription = null, tint = ObsidianBackground, modifier = Modifier.size(28.dp))
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = when {
                isMyCcsFilter -> "No Saved CCs Yet"
                hasAny -> "No matching CCs"
                else -> "Your LUNA CC Vault is Empty"
            },
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when {
                isMyCcsFilter -> "Tap + Add More above to import .xml, .cc, .xml.cc, or .zip packs, or save a CC from the Editor."
                hasAny -> "Clear your search filter or switch CC tabs."
                else -> "Import .xml, .cc, .xml.cc, .zip bundles or 3D .cube LUTs."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!hasAny) {
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onImportClick) { Text("+ Add XML CC") }
                Button(
                    onClick = onSeedStarterPack,
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                ) { Text("Load Starter Pack") }
            }
        }
    }
}
