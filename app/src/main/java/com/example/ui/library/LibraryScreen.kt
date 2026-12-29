package com.example.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.CcPreset
import com.example.domain.ffx.FfxPreset
import com.example.domain.ffx.LunaFfxMyPack
import com.example.domain.video.UiState
import com.example.ui.ffx.FfxMyPackList
import com.example.ui.home.LunaGlowIconBadge
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle

/**
 * FFX-only Presets screen.
 * All old XML & LUT Vault, old Filter tabs, and old XML CC import buttons are removed.
 * Shows ONLY: [My Pack - 28 Presets Inside] + [Import New FFX - Let AI Read It] + [Chain Panel].
 */
@Composable
fun LibraryScreen(
    presetsState: UiState<List<CcPreset>> = UiState.Success(emptyList()),
    activePresetId: String = "",
    onImportCcClick: () -> Unit = {},
    onApplyPreset: (CcPreset) -> Unit = {},
    onToggleFavorite: (CcPreset) -> Unit = {},
    onRenamePreset: (CcPreset, String) -> Unit = { _, _ -> },
    onDuplicatePreset: (CcPreset) -> Unit = {},
    onExportXmlFile: (CcPreset) -> Unit = {},
    onDeletePreset: (String) -> Unit = {},
    onSeedStarterPack: () -> Unit = {},
    ffxPresets: List<FfxPreset> = LunaFfxMyPack.presets,
    activeFfxId: String? = null,
    onOpenFfxImport: () -> Unit = {},
    onToggleFfxEnabled: (FfxPreset) -> Unit = {},
    onEditFfxChain: (FfxPreset) -> Unit = {},
    onApplyFfxSelected: (FfxPreset) -> Unit = {},
    onApplyFfxAllClips: (FfxPreset) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    val activeFfx = remember(ffxPresets, activeFfxId) {
        ffxPresets.firstOrNull { it.id == activeFfxId } ?: ffxPresets.firstOrNull()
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
            horizontalArrangement = Arrangement.spacedBy(12.dp),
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "LUNA FFX Pack",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "${ffxPresets.size} real FFX presets • single FFX engine",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // ONLY: [My Pack - N Presets Inside] + [Import New FFX - Let AI Read It]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { searchQuery = "" },
                colors = ButtonDefaults.buttonColors(
                    containerColor = LunaMint,
                    contentColor = ObsidianBackground,
                ),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag("ffx_my_pack_button"),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "My Pack",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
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
                border = BorderStroke(1.dp, CyberCyan.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag("ffx_import_ai_button"),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Import New FFX",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Let AI Read It",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // [Chain Panel] direct trigger
        if (activeFfx != null) {
            OutlinedButton(
                onClick = { onEditFfxChain(activeFfx) },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, LunaMint.copy(alpha = 0.65f)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ffx_chain_panel_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = null,
                    tint = LunaMint,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Chain Panel — ${activeFfx.name}",
                    color = LunaMint,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    text = "Search FFX preset, Reverse, CC, Shake...",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "Search FFX presets",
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

        Spacer(modifier = Modifier.height(10.dp))

        FfxMyPackList(
            presets = ffxPresets,
            activeFfxId = activeFfxId,
            searchQuery = searchQuery,
            onTogglePresetEnabled = onToggleFfxEnabled,
            onOpenChainEditor = onEditFfxChain,
            onApplySelected = onApplyFfxSelected,
            onApplyAllClips = onApplyFfxAllClips,
            modifier = Modifier.weight(1f),
        )
    }
}
