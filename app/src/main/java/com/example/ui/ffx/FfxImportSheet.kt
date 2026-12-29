package com.example.ui.ffx

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.ffx.FfxPreset
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextSecondary

sealed interface FfxImportUiState {
    data object Idle : FfxImportUiState
    data object Reading : FfxImportUiState
    data class Parsed(
        val preset: FfxPreset,
        val warnings: List<String> = emptyList(),
        val batchCount: Int = 1,
        val failedNames: List<String> = emptyList(),
    ) : FfxImportUiState
    data class Failed(val message: String) : FfxImportUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FfxImportSheet(
    state: FfxImportUiState,
    onPickFileClick: () -> Unit,
    onPresetEdited: (FfxPreset) -> Unit,
    onSaveToMyPack: (FfxPreset) -> Unit,
    onApplySelected: (FfxPreset) -> Unit,
    onApplyAllClips: (FfxPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = Color.White,
        modifier = Modifier.testTag("ffx_import_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = LunaMint)
                    Text(
                        text = "Import New FFX • AI Reader",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Filled.Close, contentDescription = "Close FFX import sheet")
                }
            }

            when (state) {
                is FfxImportUiState.Idle -> {
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Filled.FileUpload,
                                contentDescription = null,
                                tint = CyberCyan,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = "Select a single .ffx or a .zip pack",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "LUNA scans the binary preset directly for effects, order, parameter values, and keyframes — then builds live controls and maps them to GPU preview + export.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Button(
                                onClick = onPickFileClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LunaMint,
                                    contentColor = ObsidianBackground,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("ffx_pick_file_button"),
                            ) {
                                Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Choose .ffx or .zip", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                is FfxImportUiState.Reading -> {
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = LunaMint)
                            Text(
                                text = "AI is reading your FFX...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = CyberCyan,
                            )
                            Text(
                                text = "Scanning binary effect order, parameters, and keyframes",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }

                is FfxImportUiState.Failed -> {
                    Surface(
                        color = Color(0xFF3A1D24),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth().testTag("ffx_import_error"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Color(0xFFFF6B6B))
                                Text(
                                    text = "Could Not Read FFX",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFF9B9B),
                                )
                            }
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                            )
                            OutlinedButton(
                                onClick = onPickFileClick,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("Try Another File", color = Color.White)
                            }
                        }
                    }
                }

                is FfxImportUiState.Parsed -> {
                    val preset = state.preset
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, LunaMint.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FfxTypeBadge(preset.type)
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = preset.reasoning,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.92f),
                            )
                            if (state.batchCount > 1) {
                                Text(
                                    text = "Batch ZIP: ${state.batchCount} readable FFX presets found (showing first below; all saved to My Pack).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberCyan,
                                )
                            }
                            state.warnings.forEach { w ->
                                Text(
                                    text = "• $w",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioAmber,
                                )
                            }
                            if (state.failedNames.isNotEmpty()) {
                                Text(
                                    text = "Unreadable in ZIP: ${state.failedNames.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFF9B9B),
                                )
                            }
                        }
                    }

                    // Dynamic parameter previews for every parsed effect (including unknown generic ones)
                    preset.effects.forEachIndexed { idx, node ->
                        Surface(
                            color = ObsidianSurfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, OutlineSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${node.displayName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = node.mappedLunaEngine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (node.isApproximated) StudioAmber else LunaMint,
                                    )
                                }
                                FfxEffectParameterPanel(
                                    node = node,
                                    onNodeUpdated = { updated ->
                                        onPresetEdited(preset.withEffectUpdated(node.id) { updated })
                                    },
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { onSaveToMyPack(preset) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyberCyan,
                            contentColor = ObsidianBackground,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("ffx_save_to_pack_btn"),
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save as LUNA Preset (My Pack)", fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onApplySelected(preset) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LunaMint,
                                contentColor = ObsidianBackground,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("Apply Selected", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onApplyAllClips(preset) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("All Clips", color = CyberCyan, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
