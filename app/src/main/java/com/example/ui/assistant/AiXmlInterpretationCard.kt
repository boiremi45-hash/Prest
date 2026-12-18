package com.example.ui.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ai.AiXmlInterpretResult
import com.example.domain.video.DynamicEffectExtension
import com.example.domain.video.DynamicEffectMode
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiXmlInterpretationCard(
    result: AiXmlInterpretResult,
    isApplied: Boolean,
    onApplyAndInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurfaceHigh)
            .border(1.dp, ElectricViolet.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("ai_xml_interpretation_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Model badge + preset title
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = CyberCyan,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = result.presetName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                color = CyberCyan.copy(alpha = 0.14f),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, CyberCyan.copy(alpha = 0.45f)),
            ) {
                val modelBadge = if (result.fellBackToAutoFree) {
                    "openrouter/free (fallback)"
                } else {
                    result.modelUsed.substringAfterLast('/')
                }
                Text(
                    text = modelBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        Text(
            text = result.summary,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.88f),
        )

        // Summary chips
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val baseEffects = result.baseAmResult?.takeIf { it.hasAnyValidEdits }?.effectCount ?: 0
            if (baseEffects > 0) {
                XmlSummaryChip("$baseEffects AM effects", LunaMint)
            }
            if (result.ccAdjustments.isNotEmpty()) {
                XmlSummaryChip("${result.ccAdjustments.size} CC params", LunaMint)
            }
            if (result.effectLayers.isNotEmpty()) {
                XmlSummaryChip("${result.effectLayers.size} FX layers", CyberCyan)
            }
            if (result.newExtensions.isNotEmpty()) {
                XmlSummaryChip("+${result.newExtensions.size} new extension(s)", ElectricViolet)
            }
            result.speedMultiplier?.let { spd ->
                XmlSummaryChip(String.format(Locale.US, "Speed %.2fx", spd), StudioAmber)
            }
            if (result.transform != null) {
                XmlSummaryChip("Transform", StudioAmber)
            }
        }

        // Proposed runtime effect extensions
        if (result.newExtensions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBackground.copy(alpha = 0.72f))
                    .border(1.dp, OutlineSubtle, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "New LUNA Runtime Effect Extensions",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = ElectricViolet,
                )
                result.newExtensions.forEach { ext ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (ext.mode == DynamicEffectMode.CUSTOM_GLSL) {
                                    Icons.Filled.Code
                                } else {
                                    Icons.Filled.Layers
                                },
                                contentDescription = null,
                                tint = CyberCyan,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = ext.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = ext.mode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberCyan,
                            )
                        }
                        if (ext.matchedXmlIds.isNotEmpty()) {
                            Text(
                                text = "Matches: ${ext.matchedXmlIds.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.62f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        ext.validationNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioAmber,
                            )
                        }
                    }
                }
            }
        }

        // Limitations
        if (result.limitations.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                result.limitations.forEach { lim ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = StudioAmber,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(12.dp),
                        )
                        Text(
                            text = lim,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber.copy(alpha = 0.92f),
                        )
                    }
                }
            }
        }

        if (result.wasTruncated) {
            Text(
                text = "Note: Large XML file was trimmed to fit the free model context window.",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.58f),
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Button(
            onClick = onApplyAndInstall,
            enabled = !isApplied && result.hasAnyApplicableChanges(),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isApplied) LunaMint.copy(alpha = 0.25f) else LunaMint,
                contentColor = if (isApplied) LunaMint else ObsidianBackground,
                disabledContainerColor = LunaMint.copy(alpha = 0.20f),
                disabledContentColor = LunaMint,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("assistant_apply_ai_xml_button"),
        ) {
            Icon(
                imageVector = if (isApplied) Icons.Filled.CheckCircle else Icons.Filled.Extension,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = when {
                    isApplied -> "Applied & Installed"
                    result.newExtensions.isNotEmpty() -> "Apply & Install to Video"
                    else -> "Apply to Video"
                },
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun XmlSummaryChip(label: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun InstalledExtensionsDialog(
    extensions: List<DynamicEffectExtension>,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                text = "Runtime Effect Extensions (${extensions.size})",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            if (extensions.isEmpty()) {
                Text(
                    text = "No AI effect extensions installed yet. Tap \"AI Read XML\" to interpret an Alight Motion or CapCut XML preset and automatically install missing effects as validated GPU shaders or composite recipes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(extensions, key = { it.id }) { ext ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianSurfaceHigh)
                                .border(1.dp, OutlineSubtle, RoundedCornerShape(10.dp))
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ext.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${ext.mode.label} • ${ext.matchedXmlIds.take(3).joinToString(", ").ifBlank { ext.shaderKey() }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onRemove(ext.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("assistant_delete_ext_${ext.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Remove ${ext.name}",
                                    tint = StudioAmber,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Text("Done", color = LunaMint, fontWeight = FontWeight.Bold)
            }
        },
    )
}
