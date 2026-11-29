package com.example.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AnimationCategory
import com.example.data.model.AnimationSettings
import com.example.data.model.CapCutEffectType
import com.example.data.model.CcPreset
import com.example.data.model.ClipAnimationType
import com.example.data.model.EffectMainTab
import com.example.data.model.EffectSubCategory
import com.example.data.model.TimesliceMode
import com.example.data.model.TimesliceSettings
import com.example.data.model.TransitionSpec
import com.example.data.model.TransitionType
import com.example.data.model.VideoClipSegment
import com.example.data.model.VideoEffectLayer
import com.example.ui.components.AdjustCcPanel
import com.example.ui.components.CcPreviewThumbnail
import com.example.ui.components.SaveCcPopupDialog
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

private enum class LunaCutEffectTab(val label: String) {
    POPULAR("Popular"),
    COLOR("Color"),
    LOOKS("Looks"),
    BLUR("Blur"),
    TIME("Time"),
    DISTORTION("Distortion"),
    STYLIZE("Stylize"),
    CUTOUT("Cutout"),
}

@Composable
fun EffectsToolSheet(
    activeEffects: List<VideoEffectLayer>,
    selectedEffectId: String?,
    timesliceActive: Boolean = false,
    onOpenTimeslice: () -> Unit = {},
    onApplyEffect: (CapCutEffectType, Float) -> Unit,
    onApplyCatalogEffect: (com.example.data.model.CatalogEffectSpec) -> Unit = {},
    onUpdateEffectParams: (effectId: String, intensity: Float, p1: Float, p2: Float, p3: Float, p4: Float, commit: Boolean) -> Unit = { _, _, _, _, _, _, _ -> },
    onResetEffectParams: (String) -> Unit = {},
    onOpenEffectsBrowser: () -> Unit = {},
    onClose: () -> Unit,
) {
    var selectedTab by remember { mutableStateOf(LunaCutEffectTab.POPULAR) }
    var query by remember { mutableStateOf("") }
    var showAdjustPanel by remember { mutableStateOf(false) }

    val currentLayer = activeEffects.firstOrNull { it.id == selectedEffectId } ?: activeEffects.lastOrNull()
    val currentSpec = remember(currentLayer) {
        currentLayer?.let { com.example.data.model.LunaEffectsCatalog.resolveSpec(it) }
    }

    val catalogEffects = remember(selectedTab, query) {
        val all = com.example.data.model.LunaEffectsCatalog.allEffects
        val q = query.trim()
        if (q.isNotEmpty()) {
            all.filter { it.name.contains(q, ignoreCase = true) || it.category.label.contains(q, ignoreCase = true) }
        } else {
            when (selectedTab) {
                LunaCutEffectTab.POPULAR -> all.filter { it.isHighlight } + all.filterNot { it.isHighlight }
                LunaCutEffectTab.COLOR -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.COLOR_LIGHT }
                LunaCutEffectTab.LOOKS -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.LOOKS }
                LunaCutEffectTab.BLUR -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.BLUR }
                LunaCutEffectTab.TIME -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.TIME }
                LunaCutEffectTab.DISTORTION -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.DISTORTION }
                LunaCutEffectTab.STYLIZE -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.STYLIZE }
                LunaCutEffectTab.CUTOUT -> all.filter { it.category == com.example.data.model.EffectsBrowserCategory.CUTOUT }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface)
            .navigationBarsPadding()
            .padding(bottom = 10.dp),
    ) {
        // Tabs: Popular | Color | Looks | Blur | Time | Distortion | Stylize | Cutout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LunaCutEffectTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LunaMintContainer,
                            selectedLabelColor = LunaMint,
                        ),
                    )
                }
            }
            if (currentLayer != null) {
                FilterChip(
                    selected = showAdjustPanel,
                    onClick = { showAdjustPanel = !showAdjustPanel },
                    label = { Text("Adjust", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberCyan.copy(alpha = 0.2f),
                        selectedLabelColor = CyberCyan,
                    ),
                    modifier = Modifier.padding(end = 4.dp).testTag("fx_adjust_toggle"),
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.Check, contentDescription = "Apply effects", tint = LunaMint)
            }
        }

        // Search + All Browser shortcut
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search LUNA FX...", style = MaterialTheme.typography.labelSmall) },
                leadingIcon = { Icon(Icons.Filled.Search, null, modifier = Modifier.size(16.dp)) },
                singleLine = true,
                modifier = Modifier.weight(1f).height(46.dp),
            )
            OutlinedButton(
                onClick = onOpenEffectsBrowser,
                modifier = Modifier.height(40.dp).testTag("fx_open_full_browser_btn"),
            ) {
                Text("All FX", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Featured LUNA-exclusive Timeslice button
        if (query.isBlank() || "timeslice".contains(query.trim(), ignoreCase = true)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                ElectricViolet.copy(alpha = if (timesliceActive) 0.34f else 0.22f),
                                CyberCyan.copy(alpha = 0.14f),
                            )
                        )
                    )
                    .border(
                        1.5.dp,
                        if (timesliceActive) ElectricViolet else CyberCyan.copy(alpha = 0.5f),
                        RoundedCornerShape(12.dp),
                    )
                    .clickable(onClick = onOpenTimeslice)
                    .minimumInteractiveComponentSize()
                    .padding(horizontal = 12.dp, vertical = 9.dp)
                    .testTag("fx_timeslice_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ElectricViolet.copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewWeek,
                        contentDescription = "Timeslice",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Timeslice",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Text(
                        text = "LUNA Cut Ghost Mode (Delay Glitch + Stretch) & LUNA Node Time Slice",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
                Surface(
                    color = if (timesliceActive) ElectricViolet else CyberCyan.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = if (timesliceActive) "ACTIVE" else "2 MODES",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = if (timesliceActive) Color.White else CyberCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Procedural LUNA thumbnail cards carousel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (currentLayer == null) LunaMintContainer else ObsidianSurfaceContainer)
                    .border(1.5.dp, if (currentLayer == null) LunaMint else OutlineSubtle, RoundedCornerShape(10.dp))
                    .clickable { onApplyEffect(CapCutEffectType.NONE, 0f) }
                    .padding(6.dp)
                    .testTag("fx_none"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 62.dp, height = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Block, contentDescription = "None", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text("None", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = Color.White, maxLines = 1)
            }

            catalogEffects.forEach { spec ->
                val isSelected = currentLayer?.resolvedShaderKey() == spec.shaderKey
                Column(
                    modifier = Modifier
                        .width(86.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) LunaMintContainer else ObsidianSurfaceContainer)
                        .border(1.5.dp, if (isSelected) LunaMint else OutlineSubtle, RoundedCornerShape(10.dp))
                        .clickable {
                            if (spec.shaderKey == "time_slice") {
                                onOpenTimeslice()
                            } else {
                                onApplyCatalogEffect(spec)
                                showAdjustPanel = true
                            }
                        }
                        .padding(6.dp)
                        .testTag("fx_${spec.shaderKey}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LunaProceduralEffectThumbnail(
                        spec = spec,
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = spec.name,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (isSelected) LunaMint else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (currentLayer != null) {
            if (showAdjustPanel && currentSpec != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${currentSpec.name} Controls",
                            style = MaterialTheme.typography.labelLarge,
                            color = CyberCyan,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onResetEffectParams(currentLayer.id) }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("fx_adjust_reset"),
                        )
                    }
                    EffectParamSliderRow(
                        label = currentSpec.param1Spec.label,
                        norm = currentLayer.param1,
                        spec = currentSpec.param1Spec,
                        onChange = { onUpdateEffectParams(currentLayer.id, currentLayer.intensity, it, currentLayer.param2, currentLayer.param3, currentLayer.param4, false) },
                        onFinish = { onUpdateEffectParams(currentLayer.id, currentLayer.intensity, currentLayer.param1, currentLayer.param2, currentLayer.param3, currentLayer.param4, true) },
                    )
                    currentSpec.param2Spec?.let { p2 ->
                        EffectParamSliderRow(
                            label = p2.label,
                            norm = currentLayer.param2,
                            spec = p2,
                            onChange = { onUpdateEffectParams(currentLayer.id, currentLayer.intensity, currentLayer.param1, it, currentLayer.param3, currentLayer.param4, false) },
                            onFinish = { onUpdateEffectParams(currentLayer.id, currentLayer.intensity, currentLayer.param1, currentLayer.param2, currentLayer.param3, currentLayer.param4, true) },
                        )
                    }
                    currentSpec.param3Spec?.let { p3 ->
                        EffectParamSliderRow(
                            label = p3.label,
                            norm = currentLayer.param3,
                            spec = p3,
                            onChange = { onUpdateEffectParams(currentLayer.id, currentLayer.intensity, currentLayer.param1, currentLayer.param2, it, currentLayer.param4, false) },
                            onFinish = { onUpdateEffectParams(currentLayer.id, currentLayer.intensity, currentLayer.param1, currentLayer.param2, currentLayer.param3, currentLayer.param4, true) },
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    LabeledSlider(
                        label = "Intensity (${currentLayer.effectiveDisplayName()})",
                        value = currentLayer.intensity * 100f,
                        range = 0f..100f,
                        readout = "${(currentLayer.intensity * 100).roundToInt()}%",
                    ) { v ->
                        onUpdateEffectParams(
                            currentLayer.id,
                            (v / 100f).coerceIn(0f, 1f),
                            currentLayer.param1,
                            currentLayer.param2,
                            currentLayer.param3,
                            currentLayer.param4,
                            false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnimationsToolSheet(
    animation: AnimationSettings,
    onUpdateAnimation: (AnimationSettings) -> Unit,
    onClose: () -> Unit,
) {
    var cat by remember { mutableStateOf(AnimationCategory.IN) }
    val selectedType = when (cat) {
        AnimationCategory.IN -> animation.inType
        AnimationCategory.OUT -> animation.outType
        AnimationCategory.COMBO -> animation.comboType
    }
    val selectedDur = when (cat) {
        AnimationCategory.IN -> animation.inDurationSec
        AnimationCategory.OUT -> animation.outDurationSec
        AnimationCategory.COMBO -> animation.comboDurationSec
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface)
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        SheetHeader(title = "Animations", subtitle = "${cat.label}: ${selectedType.label}", onClose = onClose)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimationCategory.entries.forEach { c ->
                FilterChip(
                    selected = cat == c,
                    onClick = { cat = c },
                    label = { Text(c.label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = LunaMintContainer, selectedLabelColor = LunaMint),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ClipAnimationType.entries.forEach { animType ->
                val isSel = selectedType == animType
                Column(
                    modifier = Modifier
                        .width(76.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) LunaMintContainer else ObsidianSurfaceContainer)
                        .border(1.5.dp, if (isSel) LunaMint else OutlineSubtle, RoundedCornerShape(10.dp))
                        .clickable {
                            val next = when (cat) {
                                AnimationCategory.IN -> animation.copy(inType = animType)
                                AnimationCategory.OUT -> animation.copy(outType = animType)
                                AnimationCategory.COMBO -> animation.copy(comboType = animType)
                            }
                            onUpdateAnimation(next)
                        }
                        .padding(8.dp)
                        .testTag("anim_${animType.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = animType.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSel) LunaMint else Color.White,
                        maxLines = 2,
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            LabeledSlider(
                label = "Duration",
                value = selectedDur,
                range = 0.1f..3.0f,
                readout = String.format(Locale.US, "%.1fs", selectedDur),
            ) { sec ->
                val next = when (cat) {
                    AnimationCategory.IN -> animation.copy(inDurationSec = sec)
                    AnimationCategory.OUT -> animation.copy(outDurationSec = sec)
                    AnimationCategory.COMBO -> animation.copy(comboDurationSec = sec)
                }
                onUpdateAnimation(next)
            }
        }
    }
}

@Composable
fun TransitionsToolSheet(
    afterClipId: String,
    currentSpec: TransitionSpec?,
    onUpdateTransition: (afterClipId: String, TransitionType, Float, applyToAll: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    var selectedType by remember(currentSpec?.id) { mutableStateOf(currentSpec?.type ?: TransitionType.NONE) }
    var durationSec by remember(currentSpec?.id) { mutableFloatStateOf(currentSpec?.durationSec ?: 0.4f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface)
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        SheetHeader(
            title = "Transitions",
            subtitle = "${selectedType.label} (${String.format(Locale.US, "%.1fs", durationSec)})",
            onClose = onClose,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TransitionType.entries.forEach { tType ->
                val active = selectedType == tType
                Column(
                    modifier = Modifier
                        .width(82.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) LunaMintContainer else ObsidianSurfaceContainer)
                        .border(1.5.dp, if (active) LunaMint else OutlineSubtle, RoundedCornerShape(10.dp))
                        .clickable {
                            selectedType = tType
                            onUpdateTransition(afterClipId, tType, durationSec, false)
                        }
                        .padding(10.dp)
                        .testTag("trans_${tType.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tType.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) LunaMint else Color.White,
                        maxLines = 2,
                    )
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            LabeledSlider(
                label = "Transition Duration (0.1s – 0.8s)",
                value = durationSec,
                range = 0.1f..0.8f,
                readout = String.format(Locale.US, "%.1fs", durationSec),
            ) { s ->
                durationSec = s
                onUpdateTransition(afterClipId, selectedType, s, false)
            }
            OutlinedButton(
                onClick = {
                    onUpdateTransition(afterClipId, selectedType, durationSec, true)
                    onClose()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Apply to all cuts", color = CyberCyan)
            }
        }
    }
}

@Composable
fun FiltersToolSheet(
    presets: List<CcPreset>,
    activePreset: CcPreset,
    filterIntensity: Float,
    onSelectPreset: (CcPreset) -> Unit,
    onChangeIntensity: (Float) -> Unit,
    onUpdateClipCcLive: (CcPreset, Float, Boolean) -> Unit,
    onSaveClipCc: (name: String, folder: String, asNew: Boolean, overrideCc: CcPreset?, overrideIntensity: Float?) -> Unit,
    onRemoveClipCc: () -> Unit,
    onImportCc: () -> Unit,
    onClose: () -> Unit,
) {
    var showAdjustPanel by remember { mutableStateOf(false) }
    var showMyCcsOnly by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveDialogAsNew by remember { mutableStateOf(false) }
    var pendingSaveOverride by remember { mutableStateOf<Pair<CcPreset, Float>?>(null) }

    val hasActiveCc = activePreset.hasAnyVisualEffect() || activePreset.name.isNotBlank()
    val myCcsCount = remember(presets) { presets.count { it.isUserCc() } }
    val displayed = remember(presets, showMyCcsOnly) {
        if (showMyCcsOnly) presets.filter { it.isUserCc() } else presets
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface)
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        SheetHeader(
            title = "XML CC & Color Presets",
            subtitle = if (hasActiveCc) "${activePreset.name.ifBlank { "Custom CC" }} (${if (activePreset.presetFormat == "CUBE_LUT") "3D LUT" else "XML CC"})" else "Select or import XML CC",
            onClose = onClose,
        )

        // Action Bar: [All / My CCs (N)] [Save CC] [Adjust CC]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (!showAdjustPanel && !showMyCcsOnly) LunaMintContainer else ObsidianSurfaceContainer)
                    .border(1.dp, if (!showAdjustPanel && !showMyCcsOnly) LunaMint else OutlineSubtle, RoundedCornerShape(8.dp))
                    .clickable {
                        showAdjustPanel = false
                        showMyCcsOnly = false
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("All CCs (${presets.size})", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (!showAdjustPanel && showMyCcsOnly) LunaMintContainer else ObsidianSurfaceContainer)
                    .border(1.dp, if (!showAdjustPanel && showMyCcsOnly) LunaMint else OutlineSubtle, RoundedCornerShape(8.dp))
                    .clickable {
                        showAdjustPanel = false
                        showMyCcsOnly = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("cc_sheet_my_ccs_tab"),
            ) {
                Text("My CCs ($myCcsCount)", style = MaterialTheme.typography.labelSmall, color = LunaMint)
            }
            if (hasActiveCc) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showAdjustPanel) CyberCyan.copy(alpha = 0.22f) else ObsidianSurfaceContainer)
                        .border(1.dp, if (showAdjustPanel) CyberCyan else OutlineSubtle, RoundedCornerShape(8.dp))
                        .clickable { showAdjustPanel = !showAdjustPanel }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("adjust_cc_toggle_button"),
                ) {
                    Text("Adjust CC", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(LunaMint)
                        .clickable {
                            saveDialogAsNew = false
                            pendingSaveOverride = null
                            showSaveDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("save_cc_button"),
                ) {
                    Text("Save CC", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = ObsidianBackground)
                }
            }
        }

        if (showAdjustPanel && hasActiveCc) {
            AdjustCcPanel(
                cc = activePreset,
                intensity = filterIntensity,
                onChange = { updatedCc, updatedIntensity, commit ->
                    onUpdateClipCcLive(updatedCc, updatedIntensity, commit)
                },
                onSaveAsNew = { updatedCc, updatedIntensity ->
                    saveDialogAsNew = true
                    pendingSaveOverride = updatedCc to updatedIntensity
                    showSaveDialog = true
                },
                onReset = {
                    val original = presets.firstOrNull { it.id == activePreset.id }
                    if (original != null) {
                        onUpdateClipCcLive(original, 1.0f, true)
                    } else {
                        onUpdateClipCcLive(
                            activePreset.copy(
                                brightness = 0.0,
                                contrast = 0.0,
                                saturation = 0.0,
                                temperature = 0.0,
                                tint = 0.0,
                                shakeIntensity = 0.0,
                            ),
                            1.0f,
                            true,
                        )
                    }
                },
                onRemoveCc = {
                    showAdjustPanel = false
                    onRemoveClipCc()
                },
                modifier = Modifier.heightIn(max = 260.dp),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // [+ Add XML CC] card (always visible)
                Column(
                    modifier = Modifier
                        .width(92.dp)
                        .height(82.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurfaceContainer)
                        .border(1.dp, LunaMint, RoundedCornerShape(10.dp))
                        .clickable(onClick = onImportCc)
                        .padding(6.dp)
                        .testTag("cc_sheet_add_xml_button"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Filled.FileUpload, null, tint = LunaMint, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (showMyCcsOnly) "+ Add More" else "+ Add XML CC",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = LunaMint,
                    )
                }

                displayed.forEach { preset ->
                    val selected = (activePreset.id.isNotBlank() && activePreset.id == preset.id) ||
                        (activePreset.id.isBlank() && activePreset.name == preset.name)
                    Column(
                        modifier = Modifier
                            .width(96.dp)
                            .height(82.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) LunaMintContainer else ObsidianSurfaceContainer)
                            .border(1.5.dp, if (selected) LunaMint else OutlineSubtle, RoundedCornerShape(10.dp))
                            .clickable { onSelectPreset(preset) }
                            .padding(6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CcPreviewThumbnail(
                            cc = preset,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .clip(RoundedCornerShape(6.dp)),
                        )
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp),
                            color = if (selected) LunaMint else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (preset.presetFormat == "CUBE_LUT") "3D LUT" else "XML CC",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                            color = CyberCyan,
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                LabeledSlider(
                    label = "CC Intensity",
                    value = filterIntensity * 100f,
                    range = 0f..100f,
                    readout = "${(filterIntensity * 100).roundToInt()}%",
                ) { onChangeIntensity(it / 100f) }
            }
        }
    }

    if (showSaveDialog) {
        val defaultName = if (saveDialogAsNew) {
            "${activePreset.name.ifBlank { "Custom CC" }} Edit"
        } else {
            activePreset.name.ifBlank { "My Custom CC" }
        }
        SaveCcPopupDialog(
            initialName = defaultName,
            defaultFolder = "My CCs",
            titleText = if (saveDialogAsNew) "Save as New CC" else "Save CC",
            onDismiss = { showSaveDialog = false },
            onSave = { name, folder ->
                showSaveDialog = false
                val override = pendingSaveOverride
                pendingSaveOverride = null
                onSaveClipCc(name, folder, saveDialogAsNew, override?.first, override?.second)
            },
        )
    }
}

@Composable
fun TimesliceToolSheet(
    clip: VideoClipSegment,
    onApplyCapCutMode: () -> Unit,
    onApplyNodeMode: () -> Unit,
    onUpdateTimeslice: (TimesliceSettings, Boolean) -> Unit,
    onTogglePreview: () -> Unit,
    isCapCutLooping: Boolean = false,
    onToggleCapCutLoopPreview: () -> Unit = {},
    onRemoveTimeslice: () -> Unit,
    onSaveAsPreset: () -> Unit,
    onClose: () -> Unit,
) {
    var localSettings by remember(clip.id) { mutableStateOf(clip.timeslice) }
    var isSliding by remember(clip.id) { mutableStateOf(false) }
    val latestSettings by rememberUpdatedState(localSettings)
    LaunchedEffect(clip.timeslice) {
        if (!isSliding) {
            localSettings = clip.timeslice
        }
    }
    val clipDurSec = clip.baseDurationMs() / 1000f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 14.dp),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewWeek,
                        contentDescription = null,
                        tint = ElectricViolet,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Timeslice",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    if (localSettings.enabled) {
                        Surface(
                            color = if (localSettings.isNodeModeActive()) CyberCyan.copy(alpha = 0.2f) else ElectricViolet.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = localSettings.mode.badgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = if (localSettings.isNodeModeActive()) CyberCyan else Color.White,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "${clip.displayName} • ${String.format(Locale.US, "%.1fs", clipDurSec)} (Choose Mode 1 or Mode 2)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("timeslice_done_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Done Timeslice",
                    tint = LunaMint,
                )
            }
        }

        // 2 Mode Selection Cards: CapCut Mode + Node Mode
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val capcutSelected = localSettings.isCapCutModeActive()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (capcutSelected) ElectricViolet.copy(alpha = 0.22f)
                        else ObsidianSurfaceContainer
                    )
                    .border(
                        width = if (capcutSelected) 1.5.dp else 1.dp,
                        color = if (capcutSelected) ElectricViolet else OutlineSubtle,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable(onClick = onApplyCapCutMode)
                    .padding(12.dp)
                    .testTag("timeslice_capcut_mode_card"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "LUNA Cut Mode",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Surface(
                        color = ElectricViolet.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "Easy / Ghost",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "3-frame Ghost Trail (0.8s cut) + Stretch Left (0.4s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = onApplyCapCutMode,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (capcutSelected) ElectricViolet else ObsidianSurface,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .testTag("timeslice_apply_capcut_btn"),
                ) {
                    Text(
                        text = if (capcutSelected) "Applied" else "Apply",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }

            val nodeSelected = localSettings.isNodeModeActive()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (nodeSelected) CyberCyan.copy(alpha = 0.16f)
                        else ObsidianSurfaceContainer
                    )
                    .border(
                        width = if (nodeSelected) 1.5.dp else 1.dp,
                        color = if (nodeSelected) CyberCyan else OutlineSubtle,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable(onClick = onApplyNodeMode)
                    .padding(12.dp)
                    .testTag("timeslice_node_mode_card"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "LUNA Node Mode",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Surface(
                        color = CyberCyan.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "Real / Pro",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = CyberCyan,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "Real Time Slice strips at T + (i·Interval + Offset) with soft feather",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = onApplyNodeMode,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (nodeSelected) CyberCyan else ObsidianSurface,
                        contentColor = if (nodeSelected) ObsidianBackground else Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .testTag("timeslice_apply_node_btn"),
                ) {
                    Text(
                        text = if (nodeSelected) "Applied" else "Apply",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (localSettings.enabled) {
            if (localSettings.isCapCutModeActive()) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianSurfaceContainer)
                            .border(1.dp, ElectricViolet.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.Layers, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(16.dp))
                        Text(
                            text = "0.8s Cut Window: 3-Frame Ghost Trail + Stretch Left",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }

                    TimesliceParamSlider(
                        label = "Amount",
                        value = localSettings.clampedCapCutAmount(),
                        range = 0f..100f,
                        steps = 0,
                        readout = "${localSettings.clampedCapCutAmount().roundToInt()}",
                        sliderTag = "timeslice_capcut_amount_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(capcutAmount = v.coerceIn(0f, 100f))
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    TimesliceParamSlider(
                        label = "Speed",
                        value = localSettings.clampedCapCutSpeed(),
                        range = 0f..100f,
                        steps = 0,
                        readout = "${localSettings.clampedCapCutSpeed().roundToInt()}",
                        sliderTag = "timeslice_capcut_speed_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(capcutSpeed = v.coerceIn(0f, 100f))
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    TimesliceParamSlider(
                        label = "Rotate",
                        value = localSettings.clampedCapCutRotateDeg(),
                        range = -20f..20f,
                        steps = 0,
                        readout = "${localSettings.clampedCapCutRotateDeg().roundToInt()}°",
                        sliderTag = "timeslice_capcut_rotate_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(capcutRotateDeg = v.coerceIn(-20f, 20f))
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    TimesliceParamSlider(
                        label = "Stretch Left Duration",
                        value = localSettings.clampedCapCutStretchSec(),
                        range = 0.3f..0.5f,
                        steps = 0,
                        readout = String.format(Locale.US, "%.2fs", localSettings.clampedCapCutStretchSec()),
                        sliderTag = "timeslice_capcut_stretch_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0.3f, 0.5f)
                            val next = latestSettings.copy(capcutStretchDurationSec = snapped)
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )
                }
            } else {
                // Node Mode: Viral Node preset button + Animate toggle + 5 exact sliders
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val preset = TimesliceSettings.viralNodePreset(
                                previewEnabled = localSettings.previewEnabled,
                                animate = localSettings.animate,
                            )
                            localSettings = preset
                            onUpdateTimeslice(preset, true)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("timeslice_viral_node_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CyberCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Viral Node", color = CyberCyan, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianSurfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Animate",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                            )
                            Text(
                                text = if (localSettings.animate) "Offset moves over time" else "Static offset",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = localSettings.animate,
                            onCheckedChange = { checked ->
                                val next = localSettings.copy(
                                    enabled = true,
                                    mode = TimesliceMode.NODE,
                                    animate = checked,
                                )
                                localSettings = next
                                onUpdateTimeslice(next, true)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBackground,
                                checkedTrackColor = CyberCyan,
                            ),
                            modifier = Modifier.testTag("timeslice_animate_toggle"),
                        )
                    }
                }

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // Slice Count: 1 to 10 (default 5)
                    TimesliceParamSlider(
                        label = "Slice Count",
                        value = localSettings.clampedSliceCount().toFloat(),
                        range = 1f..10f,
                        steps = 8,
                        readout = "${localSettings.clampedSliceCount()}",
                        sliderTag = "timeslice_slice_count_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(
                                enabled = true,
                                mode = TimesliceMode.NODE,
                                sliceCount = v.roundToInt().coerceIn(1, 10),
                            )
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    // Slice Angle: 0° to 360° (default 0°, 0=Vertical, 90=Horizontal)
                    TimesliceParamSlider(
                        label = "Slice Angle",
                        value = localSettings.clampedAngleDeg(),
                        range = 0f..360f,
                        steps = 0,
                        readout = "${localSettings.clampedAngleDeg().roundToInt()}°" +
                            when (localSettings.clampedAngleDeg().roundToInt()) {
                                0, 180, 360 -> " (Vert)"
                                90, 270 -> " (Horiz)"
                                else -> ""
                            },
                        sliderTag = "timeslice_slice_angle_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(
                                enabled = true,
                                mode = TimesliceMode.NODE,
                                sliceAngleDeg = v.roundToInt().coerceIn(0, 360).toFloat(),
                            )
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    // Frame Interval: 0 to 10 (default 2)
                    TimesliceParamSlider(
                        label = "Frame Interval",
                        value = localSettings.clampedFrameInterval().toFloat(),
                        range = 0f..10f,
                        steps = 9,
                        readout = "${localSettings.clampedFrameInterval()}f",
                        sliderTag = "timeslice_frame_interval_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(
                                enabled = true,
                                mode = TimesliceMode.NODE,
                                frameInterval = v.roundToInt().coerceIn(0, 10),
                            )
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    // Frame Offset: 0 to 100 (default 25)
                    TimesliceParamSlider(
                        label = "Frame Offset",
                        value = localSettings.clampedFrameOffset().toFloat(),
                        range = 0f..100f,
                        steps = 0,
                        readout = "${localSettings.clampedFrameOffset()}f",
                        sliderTag = "timeslice_frame_offset_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val next = latestSettings.copy(
                                enabled = true,
                                mode = TimesliceMode.NODE,
                                frameOffset = v.roundToInt().coerceIn(0, 100),
                            )
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )

                    // Feather: 0.00 to 1.00 (default 0.10, 0 = sharp)
                    TimesliceParamSlider(
                        label = "Feather",
                        value = localSettings.clampedFeather(),
                        range = 0f..1f,
                        steps = 0,
                        readout = String.format(Locale.US, "%.2f", localSettings.clampedFeather()),
                        sliderTag = "timeslice_feather_slider",
                        onValueChange = { v ->
                            isSliding = true
                            val snapped = ((v * 100f).roundToInt() / 100f).coerceIn(0f, 1f)
                            val next = latestSettings.copy(
                                enabled = true,
                                mode = TimesliceMode.NODE,
                                sliceFeather = snapped,
                            )
                            localSettings = next
                            onUpdateTimeslice(next, false)
                        },
                        onValueChangeFinished = {
                            isSliding = false
                            onUpdateTimeslice(latestSettings, true)
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Shared Actions Row: [Preview], [Remove Timeslice], [Save as Preset]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isCapCutMode = localSettings.isCapCutModeActive()
                OutlinedButton(
                    onClick = {
                        if (isCapCutMode) onToggleCapCutLoopPreview() else onTogglePreview()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("timeslice_preview_button"),
                ) {
                    val activePreview = if (isCapCutMode) isCapCutLooping else localSettings.previewEnabled
                    Icon(
                        imageVector = when {
                            isCapCutMode && isCapCutLooping -> Icons.Filled.Stop
                            isCapCutMode -> Icons.Filled.PlayArrow
                            localSettings.previewEnabled -> Icons.Filled.Visibility
                            else -> Icons.Filled.VisibilityOff
                        },
                        contentDescription = "Preview",
                        tint = if (activePreview) CyberCyan else TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when {
                            isCapCutMode && isCapCutLooping -> "Stop 0.8s"
                            isCapCutMode -> "Preview"
                            localSettings.previewEnabled -> "Preview ON"
                            else -> "Preview OFF"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (activePreview) CyberCyan else TextSecondary,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = {
                        onRemoveTimeslice()
                        onClose()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("timeslice_remove_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Remove Timeslice",
                        tint = Color(0xFFFB7185),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Remove",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFFFB7185),
                        maxLines = 1,
                    )
                }

                Button(
                    onClick = onSaveAsPreset,
                    colors = ButtonDefaults.buttonColors(containerColor = LunaMint, contentColor = ObsidianBackground),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("timeslice_save_preset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.BookmarkAdded,
                        contentDescription = "Save as Preset",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Save Preset",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimesliceParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    readout: String,
    sliderTag: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
            Text(readout, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = CyberCyan)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { onValueChange(it.coerceIn(range.start, range.endInclusive)) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = ElectricViolet,
                activeTrackColor = ElectricViolet,
            ),
            modifier = Modifier.testTag(sliderTag),
        )
    }
}
