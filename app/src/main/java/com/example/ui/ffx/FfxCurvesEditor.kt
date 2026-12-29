package com.example.ui.ffx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.ffx.FfxColorConfig
import com.example.domain.ffx.FfxCurvePoint
import com.example.domain.ffx.FfxCurvesConfig
import com.example.domain.ffx.FfxLevelsConfig
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs

@Composable
fun FfxCcGradingPanel(
    curves: FfxCurvesConfig,
    levels: FfxLevelsConfig,
    color: FfxColorConfig,
    onCurvesChanged: (FfxCurvesConfig) -> Unit,
    onLevelsChanged: (FfxLevelsConfig) -> Unit,
    onColorChanged: (FfxColorConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Curves", "Levels", "Colour")

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEachIndexed { idx, label ->
                FilterChip(
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    label = { Text(label, style = MaterialTheme.typography.labelLarge) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LunaMint.copy(alpha = 0.2f),
                        selectedLabelColor = LunaMint,
                        containerColor = ObsidianSurfaceContainer,
                        labelColor = TextSecondary,
                    ),
                    modifier = Modifier.testTag("ffx_cc_tab_${label.lowercase(Locale.US)}"),
                )
            }
        }

        when (activeTab) {
            0 -> FfxCurvesEditor(curves = curves, onChanged = onCurvesChanged)
            1 -> FfxLevelsEditor(levels = levels, onChanged = onLevelsChanged)
            2 -> FfxColorSlidersEditor(color = color, onChanged = onColorChanged)
        }
    }
}

@Composable
fun FfxCurvesEditor(
    curves: FfxCurvesConfig,
    onChanged: (FfxCurvesConfig) -> Unit,
) {
    var channel by remember { mutableIntStateOf(0) }
    val channelNames = listOf("Master", "Red", "Green", "Blue")
    val channelColors = listOf(Color.White, Color(0xFFFF5A5F), Color(0xFF34D399), Color(0xFF60A5FA))
    val activeColor = channelColors[channel]
    val activePoints = when (channel) {
        1 -> curves.red
        2 -> curves.green
        3 -> curves.blue
        else -> curves.master
    }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                channelNames.forEachIndexed { idx, name ->
                    FilterChip(
                        selected = channel == idx,
                        onClick = { channel = idx },
                        label = { Text(name, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = channelColors[idx].copy(alpha = 0.2f),
                            selectedLabelColor = channelColors[idx],
                            containerColor = ObsidianSurfaceContainer,
                            labelColor = TextSecondary,
                        ),
                    )
                }
            }
            TextButton(
                onClick = {
                    val def = FfxCurvesConfig.defaultCurve()
                    onChanged(
                        when (channel) {
                            1 -> curves.copy(red = def)
                            2 -> curves.copy(green = def)
                            3 -> curves.copy(blue = def)
                            else -> curves.copy(master = def)
                        }
                    )
                },
            ) {
                Text("Reset", color = CyberCyan, style = MaterialTheme.typography.labelMedium)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.4f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0E131E))
                .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp))
                .pointerInput(channel, activePoints) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val ny = (1f - offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                            val nearest = activePoints.indices.minByOrNull { i ->
                                val p = activePoints[i]
                                abs(p.x - nx) + abs(p.y - ny)
                            }
                            draggingIndex = nearest
                        },
                        onDragEnd = { draggingIndex = null },
                        onDragCancel = { draggingIndex = null },
                        onDrag = { change, _ ->
                            val idx = draggingIndex ?: return@detectDragGestures
                            val nx = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val ny = (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                            val updated = activePoints.toMutableList()
                            val clampedX = when (idx) {
                                0 -> 0f
                                updated.lastIndex -> 1f
                                else -> nx.coerceIn(updated[idx - 1].x + 0.04f, updated[idx + 1].x - 0.04f)
                            }
                            updated[idx] = FfxCurvePoint(clampedX, ny)
                            onChanged(
                                when (channel) {
                                    1 -> curves.copy(red = updated)
                                    2 -> curves.copy(green = updated)
                                    3 -> curves.copy(blue = updated)
                                    else -> curves.copy(master = updated)
                                }
                            )
                        },
                    )
                }
                .testTag("ffx_curve_canvas"),
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                val w = size.width
                val h = size.height
                // Subtle grid
                for (i in 1..3) {
                    val x = w * (i / 4f)
                    val y = h * (i / 4f)
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, h), 1f)
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, y), Offset(w, y), 1f)
                }
                // Diagonal baseline
                drawLine(Color.White.copy(alpha = 0.16f), Offset(0f, h), Offset(w, 0f), 1.5f)
                // Smooth curve path
                val path = Path()
                val steps = 40
                for (s in 0..steps) {
                    val xNorm = s / steps.toFloat()
                    val yNorm = FfxCurvesConfig.evaluateCurve(activePoints, xNorm)
                    val pt = Offset(xNorm * w, (1f - yNorm) * h)
                    if (s == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                drawPath(path, color = activeColor, style = Stroke(width = 3.5f))
                // Draggable control points
                activePoints.forEach { p ->
                    val center = Offset(p.x * w, (1f - p.y) * h)
                    drawCircle(Color(0xFF0E131E), radius = 12f, center = center)
                    drawCircle(activeColor, radius = 9f, center = center, style = Stroke(width = 3f))
                }
            }
        }
    }
}

@Composable
private fun FfxLevelsEditor(
    levels: FfxLevelsConfig,
    onChanged: (FfxLevelsConfig) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FfxLabeledSlider("Input Black", levels.inputBlack, 0f, 0.45f) {
            onChanged(levels.copy(inputBlack = it))
        }
        FfxLabeledSlider("Input White", levels.inputWhite, 0.55f, 1f) {
            onChanged(levels.copy(inputWhite = it))
        }
        FfxLabeledSlider("Gamma", levels.gamma, 0.35f, 2.5f) {
            onChanged(levels.copy(gamma = it))
        }
        FfxLabeledSlider("Output Black", levels.outputBlack, 0f, 0.45f) {
            onChanged(levels.copy(outputBlack = it))
        }
        FfxLabeledSlider("Output White", levels.outputWhite, 0.55f, 1f) {
            onChanged(levels.copy(outputWhite = it))
        }
    }
}

@Composable
private fun FfxColorSlidersEditor(
    color: FfxColorConfig,
    onChanged: (FfxColorConfig) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FfxLabeledSlider("Exposure", color.exposure, -1f, 1f) { onChanged(color.copy(exposure = it)) }
        FfxLabeledSlider("Contrast", color.contrast, -0.5f, 0.7f) { onChanged(color.copy(contrast = it)) }
        FfxLabeledSlider("Saturation", color.saturation, -0.8f, 0.8f) { onChanged(color.copy(saturation = it)) }
        FfxLabeledSlider("Vibrance", color.vibrance, -0.6f, 0.8f) { onChanged(color.copy(vibrance = it)) }
        FfxLabeledSlider("Temperature", color.temperature, -0.6f, 0.6f) { onChanged(color.copy(temperature = it)) }
        FfxLabeledSlider("Tint", color.tint, -0.5f, 0.5f) { onChanged(color.copy(tint = it)) }
        FfxLabeledSlider("Highlights", color.highlights, -0.6f, 0.6f) { onChanged(color.copy(highlights = it)) }
        FfxLabeledSlider("Shadows", color.shadows, -0.6f, 0.6f) { onChanged(color.copy(shadows = it)) }
        FfxLabeledSlider("Whites", color.whites, -0.5f, 0.5f) { onChanged(color.copy(whites = it)) }
        FfxLabeledSlider("Blacks", color.blacks, -0.5f, 0.5f) { onChanged(color.copy(blacks = it)) }
        FfxLabeledSlider("Vignette", color.vignette, 0f, 0.8f) { onChanged(color.copy(vignette = it)) }
        FfxLabeledSlider("Grain", color.grain, 0f, 0.6f) { onChanged(color.copy(grain = it)) }
    }
}

@Composable
fun FfxLabeledSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    unit: String = "",
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.9f),
            )
            Text(
                text = String.format(Locale.US, "%.2f%s", value, unit),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = LunaMint,
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Slider(
            value = value.coerceIn(min, max),
            onValueChange = onValueChange,
            valueRange = min..max,
            colors = SliderDefaults.colors(
                thumbColor = LunaMint,
                activeTrackColor = LunaMint,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
