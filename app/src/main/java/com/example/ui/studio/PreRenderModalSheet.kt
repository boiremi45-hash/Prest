package com.example.ui.studio

import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.example.data.model.PreviewQuality
import com.example.domain.video.PreRenderProgressState
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextSecondary

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreRenderModalSheet(
    progress: PreRenderProgressState,
    totalClips: Int,
    cachedClipsCount: Int,
    hasSelectedClip: Boolean,
    previewQuality: PreviewQuality,
    autoPreRenderEnabled: Boolean,
    preRenderAllClipsEnabled: Boolean,
    onChangePreviewQuality: (PreviewQuality) -> Unit,
    onToggleAutoPreRender: (Boolean) -> Unit,
    onTogglePreRenderAllClips: (Boolean) -> Unit,
    onStartPreRenderAll: () -> Unit,
    onStartPreRenderSelected: () -> Unit,
    onCancelPreRender: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = Color.White,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.28f)),
            )
        },
        modifier = Modifier.testTag("prerender_modal_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(LunaMint, CyberCyan))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Pre-render Preview Cache",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "Bake smooth H.264 edit proxies • Export stays full 1080p",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("prerender_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close pre-render sheet",
                        tint = Color.White.copy(alpha = 0.75f),
                    )
                }
            }

            // Status summary card
            Surface(
                color = ObsidianSurfaceContainer,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    when {
                        progress.isRendering -> CyberCyan.copy(alpha = 0.65f)
                        progress.isFullyCached() -> LunaMint.copy(alpha = 0.55f)
                        else -> OutlineSubtle
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (progress.isFullyCached()) Icons.Filled.CheckCircle else Icons.Filled.Cached,
                                contentDescription = null,
                                tint = when {
                                    progress.isRendering -> CyberCyan
                                    progress.isFullyCached() -> LunaMint
                                    else -> StudioAmber
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$cachedClipsCount / ${totalClips.coerceAtLeast(1)} clip(s) cached",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                        Surface(
                            color = ObsidianSurfaceHigh,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                text = progress.formattedCacheSize(),
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Text(
                        text = progress.statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (progress.isRendering) CyberCyan else TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (progress.isRendering) {
                        LinearProgressIndicator(
                            progress = { (progress.overallPercent / 100f).coerceIn(0f, 1f) },
                            color = LunaMint,
                            trackColor = ObsidianBackground,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(50))
                                .testTag("prerender_progress_bar"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = progress.currentClipName.ifBlank { "Rendering..." },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${progress.overallPercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = LunaMint,
                            )
                        }
                    }
                }
            }

            // Proxy Quality Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Proxy Resolution",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        PreviewQuality.LOW to "360p\nFastest",
                        PreviewQuality.AUTO to "540p\nBalanced",
                        PreviewQuality.HIGH to "720p\nSharp",
                    ).forEach { (q, label) ->
                        val selected = q == previewQuality
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CyberCyan.copy(alpha = 0.18f) else ObsidianSurfaceContainer)
                                .border(1.dp, if (selected) CyberCyan else OutlineSubtle, RoundedCornerShape(12.dp))
                                .clickable(enabled = !progress.isRendering) { onChangePreviewQuality(q) }
                                .padding(vertical = 8.dp, horizontal = 6.dp)
                                .testTag("prerender_quality_${q.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) CyberCyan else Color.White.copy(alpha = 0.85f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }

            // Toggles
            PreRenderToggleRow(
                title = "Auto pre-render on edits",
                subtitle = "Automatically rebuild proxy cache after pausing edits (OFF avoids spikes on slower phones)",
                checked = autoPreRenderEnabled,
                testTag = "prerender_auto_toggle",
                onCheckedChange = onToggleAutoPreRender,
            )
            PreRenderToggleRow(
                title = "Include raw clips (fix 4K lag)",
                subtitle = "Also create lightweight proxies for clips without effects yet",
                checked = preRenderAllClipsEnabled,
                testTag = "prerender_all_clips_toggle",
                onCheckedChange = onTogglePreRenderAllClips,
            )

            // Action Buttons
            if (progress.isRendering) {
                Button(
                    onClick = onCancelPreRender,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("prerender_cancel_button"),
                ) {
                    Text("Cancel Pre-render", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onStartPreRenderAll,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LunaMint,
                        contentColor = ObsidianBackground,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("prerender_timeline_button"),
                ) {
                    Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pre-render Timeline", fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onStartPreRenderSelected,
                        enabled = hasSelectedClip,
                        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("prerender_selected_button"),
                    ) {
                        Text(
                            text = "Selected Clip",
                            color = if (hasSelectedClip) Color.White else TextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    OutlinedButton(
                        onClick = onClearCache,
                        enabled = progress.cacheSizeBytes > 0L || cachedClipsCount > 0,
                        border = BorderStroke(1.dp, OutlineSubtle),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("prerender_clear_cache_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            tint = if (progress.cacheSizeBytes > 0L) StudioAmber else TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Clear Cache",
                            color = if (progress.cacheSizeBytes > 0L) StudioAmber else TextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun PreRenderToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurfaceContainer)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBackground,
                checkedTrackColor = LunaMint,
                uncheckedThumbColor = Color(0xFFD0D5E8),
                uncheckedTrackColor = ObsidianBackground,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}
