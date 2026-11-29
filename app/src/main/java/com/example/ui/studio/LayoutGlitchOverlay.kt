package com.example.ui.studio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.EditorLayoutMode
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.sin
import kotlin.random.Random

private const val LUNA_GLITCH_CHARSET = "LUNA01XY#%*+=-<>[]{}0123456789/\\"

@Composable
fun LayoutGlitchOverlay(
    triggerNonce: Int,
    modifier: Modifier = Modifier,
) {
    if (triggerNonce <= 0) return

    val progress = remember { Animatable(1f) }
    var active by remember { mutableStateOf(false) }

    LaunchedEffect(triggerNonce) {
        active = true
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 400, easing = LinearEasing),
        )
        active = false
    }

    if (!active) return

    val p = progress.value
    val fade = (1f - ((p - 0.65f) / 0.35f).coerceIn(0f, 1f))
    val stepSeed = (p * 18f).toInt() + triggerNonce * 31
    val scrambleLines = remember(stepSeed) {
        val rng = Random(stepSeed)
        List(7) {
            buildString {
                repeat(24) {
                    append(LUNA_GLITCH_CHARSET[rng.nextInt(LUNA_GLITCH_CHARSET.length)])
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .alpha(fade * 0.92f)
            .background(Color(0xCC060812))
            .testTag("layout_glitch_overlay"),
    ) {
        // Horizontal RGB split + displacement slices
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bandCount = 12
            val bandH = size.height / bandCount
            val rng = Random(stepSeed * 7 + 3)
            for (i in 0 until bandCount) {
                val shift = (rng.nextFloat() - 0.5f) * size.width * 0.14f * (1f - p * 0.5f)
                val y = i * bandH
                val h = bandH * rng.nextFloat().coerceIn(0.25f, 0.85f)
                drawRect(
                    color = if (i % 2 == 0) CyberCyan.copy(alpha = 0.28f) else Color(0xFFFF2E63).copy(alpha = 0.25f),
                    topLeft = Offset(shift, y),
                    size = Size(size.width, h),
                )
                drawRect(
                    color = LunaMint.copy(alpha = 0.22f * sin(p * Math.PI).toFloat().coerceAtLeast(0f)),
                    topLeft = Offset(-shift * 0.8f, y + h * 0.3f),
                    size = Size(size.width * 0.72f, (h * 0.45f).coerceAtLeast(2f)),
                )
            }
        }

        // Scrambled ASCII lattice (strictly LUNA charset, zero forbidden words)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            scrambleLines.forEachIndexed { idx, line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = line,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = if (idx == 3) 14.sp else 11.sp,
                        fontWeight = if (idx == 3) FontWeight.Bold else FontWeight.Medium,
                        color = when (idx % 3) {
                            0 -> CyberCyan
                            1 -> LunaMint
                            else -> Color(0xFFFF4D6D)
                        }.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayoutSwitcherSheet(
    currentMode: EditorLayoutMode,
    screenWidthDp: Float,
    onSelectMode: (EditorLayoutMode) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "LUNA Workspace Layout",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Text(
                text = "Switch workflows anytime without losing your timeline or playhead",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(2.dp))

            EditorLayoutMode.entries.forEach { mode ->
                val selected = mode == currentMode
                val isFxPhoneBlocked = mode == EditorLayoutMode.LUNA_FX && screenWidthDp < 600f
                val icon = when (mode) {
                    EditorLayoutMode.LUNA_PRO -> Icons.Filled.AutoAwesome
                    EditorLayoutMode.LUNA_CUT -> Icons.Filled.ContentCut
                    EditorLayoutMode.LUNA_NODE -> Icons.Filled.AccountTree
                    EditorLayoutMode.LUNA_FX -> Icons.Filled.DesktopWindows
                }
                val accent = when (mode) {
                    EditorLayoutMode.LUNA_PRO -> ElectricViolet
                    EditorLayoutMode.LUNA_CUT -> CyberCyan
                    EditorLayoutMode.LUNA_NODE -> LunaMint
                    EditorLayoutMode.LUNA_FX -> StudioAmber
                }
                val subtitle = if (isFxPhoneBlocked) {
                    "Needs a large screen"
                } else {
                    mode.subtitle
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) accent.copy(alpha = 0.16f) else ObsidianSurfaceContainer)
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) accent else OutlineSubtle,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable {
                            onSelectMode(mode)
                            if (!isFxPhoneBlocked) onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("layout_option_${mode.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBackground),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = mode.displayName,
                            tint = accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mode.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isFxPhoneBlocked) StudioAmber else TextSecondary,
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Active layout",
                            tint = accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
