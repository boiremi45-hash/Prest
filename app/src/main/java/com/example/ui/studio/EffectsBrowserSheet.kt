package com.example.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CatalogEffectSpec
import com.example.data.model.EffectSourceBadge
import com.example.data.model.EffectsBrowserCategory
import com.example.data.model.LunaEffectsCatalog
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class BrowserSectionFilter(val label: String) {
    ALL("All"),
    HIGHLIGHTS("Highlights"),
    COLLECTIONS("Creative collections"),
    RECENT("Recently used"),
    MY_EFFECTS("My effects"),
}

@Composable
fun LunaProceduralEffectThumbnail(
    spec: CatalogEffectSpec,
    modifier: Modifier = Modifier,
    showBadge: Boolean = true,
) {
    val c1 = Color(spec.accentHex)
    val c2 = Color(spec.secondaryHex)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF0E1220), c1.copy(alpha = 0.24f), c2.copy(alpha = 0.28f)),
                )
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            when {
                spec.shaderKey.contains("glitch") || spec.shaderKey.contains("chromatic") -> {
                    for (i in 0..4) {
                        val y = h * (0.16f + i * 0.17f)
                        drawRect(
                            color = if (i % 2 == 0) c1.copy(alpha = 0.72f) else c2.copy(alpha = 0.65f),
                            topLeft = Offset(w * (0.08f + (i % 3) * 0.1f), y),
                            size = Size(w * 0.68f, h * 0.08f),
                        )
                    }
                }
                spec.shaderKey.contains("blur") || spec.shaderKey.contains("radial") || spec.shaderKey.contains("ripple") -> {
                    val center = Offset(w * 0.5f, h * 0.5f)
                    for (r in 1..4) {
                        drawCircle(
                            color = (if (r % 2 == 0) c1 else c2).copy(alpha = 0.75f - r * 0.14f),
                            radius = (minOf(w, h) * 0.11f) * r,
                            center = center,
                            style = Stroke(width = 2.2f),
                        )
                    }
                }
                spec.shaderKey.contains("repeat") || spec.shaderKey.contains("matrix") || spec.shaderKey.contains("strip") || spec.shaderKey.contains("tile") -> {
                    val cols = 3
                    val rows = 2
                    val cw = w / (cols + 1)
                    val ch = h / (rows + 1)
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            drawRoundRect(
                                color = (if ((r + c) % 2 == 0) c1 else c2).copy(alpha = 0.65f),
                                topLeft = Offset(w * 0.12f + c * cw * 0.95f, h * 0.18f + r * ch * 0.95f),
                                size = Size(cw * 0.76f, ch * 0.76f),
                                cornerRadius = CornerRadius(4f, 4f),
                                style = Stroke(width = 2f),
                            )
                        }
                    }
                }
                spec.shaderKey == "time_slice" -> {
                    val slices = 5
                    val sw = (w * 0.8f) / slices
                    for (i in 0 until slices) {
                        drawRoundRect(
                            color = lerpColor(c1, c2, i / 4f).copy(alpha = 0.78f),
                            topLeft = Offset(w * 0.1f + i * sw, h * (0.14f + (i % 2) * 0.1f)),
                            size = Size(sw * 0.78f, h * 0.62f),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                    }
                }
                else -> {
                    val path = Path().apply {
                        moveTo(0f, h * 0.72f)
                        cubicTo(w * 0.25f, h * 0.22f, w * 0.62f, h * 0.92f, w, h * 0.34f)
                    }
                    drawPath(path = path, color = c1.copy(alpha = 0.9f), style = Stroke(width = 3.2f))
                    drawCircle(
                        color = c2.copy(alpha = 0.75f),
                        radius = minOf(w, h) * 0.18f,
                        center = Offset(w * 0.68f, h * 0.36f),
                    )
                }
            }
        }

        if (showBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xCC0D101B))
                    .border(0.75.dp, c1.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = spec.badge.label,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = c1,
                )
            }
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EffectsBrowserSheet(
    favoriteIds: List<String>,
    recentIds: List<String>,
    myEffectIds: List<String>,
    previewSpec: CatalogEffectSpec?,
    onPreviewEffect: (CatalogEffectSpec?) -> Unit,
    onAddEffect: (CatalogEffectSpec) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenTimesliceSheet: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var selectedBadge by remember { mutableStateOf<EffectSourceBadge?>(null) }
    var selectedSection by remember { mutableStateOf(BrowserSectionFilter.ALL) }
    var selectedCategory by remember { mutableStateOf<EffectsBrowserCategory?>(null) }

    val allCatalog = LunaEffectsCatalog.allEffects
    val filteredEffects = remember(
        searchQuery,
        favoritesOnly,
        selectedBadge,
        selectedSection,
        selectedCategory,
        favoriteIds,
        recentIds,
        myEffectIds,
    ) {
        allCatalog.filter { spec ->
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                spec.name.contains(q, ignoreCase = true) ||
                spec.summary.contains(q, ignoreCase = true) ||
                spec.category.label.contains(q, ignoreCase = true)
            val matchesFav = !favoritesOnly || spec.shaderKey in favoriteIds
            val matchesBadge = selectedBadge == null || spec.badge == selectedBadge
            val matchesCat = selectedCategory == null || spec.category == selectedCategory
            val matchesSec = when (selectedSection) {
                BrowserSectionFilter.ALL -> true
                BrowserSectionFilter.HIGHLIGHTS -> spec.isHighlight
                BrowserSectionFilter.COLLECTIONS -> spec.collectionTag.isNotBlank()
                BrowserSectionFilter.RECENT -> spec.shaderKey in recentIds
                BrowserSectionFilter.MY_EFFECTS -> spec.shaderKey in myEffectIds
            }
            matchesQuery && matchesFav && matchesBadge && matchesCat && matchesSec
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 340.dp, max = 470.dp),
        color = ObsidianSurface,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header + Count Badge + Favorites Filter + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LUNA Effects Browser",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ElectricViolet.copy(alpha = 0.22f))
                        .border(1.dp, ElectricViolet, RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${filteredEffects.size}/${allCatalog.size} FX",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(
                    onClick = { favoritesOnly = !favoritesOnly },
                    modifier = Modifier.size(36.dp).testTag("effects_browser_fav_filter"),
                ) {
                    Icon(
                        imageVector = if (favoritesOnly) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = "Filter Favorites",
                        tint = if (favoritesOnly) StudioAmber else TextSecondary,
                    )
                }
                IconButton(
                    onClick = {
                        onPreviewEffect(null)
                        onClose()
                    },
                    modifier = Modifier.size(36.dp).testTag("effects_browser_close"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Effects Browser", tint = TextSecondary)
                }
            }

            // Search input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search glow, glitch, blur, time...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("effects_browser_search"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyberCyan,
                    unfocusedBorderColor = OutlineSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = ObsidianBackground,
                    unfocusedContainerColor = ObsidianBackground,
                ),
                shape = RoundedCornerShape(12.dp),
            )

            // Source tabs: All, Pro, Cut, Node, FX, Color, Blur
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BrowserPillChip(
                    label = "All",
                    selected = selectedBadge == null,
                    accent = CyberCyan,
                    onClick = { selectedBadge = null },
                )
                EffectSourceBadge.entries.forEach { badge ->
                    val label = when (badge) {
                        EffectSourceBadge.PRO -> "Pro"
                        EffectSourceBadge.CUT -> "Cut"
                        EffectSourceBadge.NODE -> "Node"
                        EffectSourceBadge.FX -> "FX"
                        EffectSourceBadge.COLOR -> "Color"
                        EffectSourceBadge.BLUR -> "Blur"
                    }
                    BrowserPillChip(
                        label = label,
                        selected = selectedBadge == badge,
                        accent = ElectricViolet,
                        onClick = { selectedBadge = if (selectedBadge == badge) null else badge },
                    )
                }
            }

            // Sections row: Highlights, Creative collections, Recently used, My effects
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BrowserSectionFilter.entries.forEach { sec ->
                    BrowserPillChip(
                        label = sec.label,
                        selected = selectedSection == sec,
                        accent = LunaMint,
                        onClick = { selectedSection = sec },
                    )
                }
            }

            // 16 Category pills
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BrowserPillChip(
                    label = "All Categories",
                    selected = selectedCategory == null,
                    accent = StudioAmber,
                    onClick = { selectedCategory = null },
                )
                EffectsBrowserCategory.entries.forEach { cat ->
                    BrowserPillChip(
                        label = cat.label,
                        selected = selectedCategory == cat,
                        accent = StudioAmber,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                    )
                }
            }

            // Hint bar + live preview status
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (previewSpec != null) {
                        "Previewing ${previewSpec.name} — tap again or + Add to chain"
                    } else {
                        "Tap = Live Preview • Tap again = Add to chain • Hold = ★"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (previewSpec != null) LunaMint else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (previewSpec != null) {
                    Text(
                        text = "+ Add",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.Black,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LunaMint)
                            .clickable { onAddEffect(previewSpec) }
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                            .testTag("effects_browser_add_previewed"),
                    )
                }
            }

            // Effect cards grid
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filteredEffects, key = { it.shaderKey }) { spec ->
                    val isPreviewing = previewSpec?.shaderKey == spec.shaderKey
                    val isFav = spec.shaderKey in favoriteIds
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPreviewing) ObsidianSurfaceHigh else ObsidianSurfaceContainer)
                            .border(
                                width = if (isPreviewing) 1.5.dp else 1.dp,
                                color = if (isPreviewing) LunaMint else OutlineSubtle,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .combinedClickable(
                                onClick = {
                                    if (spec.shaderKey == "time_slice" && isPreviewing) {
                                        onPreviewEffect(null)
                                        onOpenTimesliceSheet()
                                    } else if (isPreviewing) {
                                        onAddEffect(spec)
                                    } else {
                                        onPreviewEffect(spec)
                                    }
                                },
                                onLongClick = { onToggleFavorite(spec.shaderKey) },
                            )
                            .padding(8.dp)
                            .testTag("catalog_effect_${spec.shaderKey}"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LunaProceduralEffectThumbnail(
                            spec = spec,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = spec.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = spec.category.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                )
                            }
                            if (isFav) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = "Favorite",
                                    tint = StudioAmber,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(CyberCyan.copy(alpha = 0.2f))
                                    .clickable {
                                        if (spec.shaderKey == "time_slice") {
                                            onPreviewEffect(null)
                                            onOpenTimesliceSheet()
                                        } else {
                                            onAddEffect(spec)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "Add ${spec.name}",
                                    tint = CyberCyan,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserPillChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.2f) else ObsidianBackground)
            .border(1.dp, if (selected) accent else OutlineSubtle, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) Color.White else TextSecondary,
            maxLines = 1,
        )
    }
}
