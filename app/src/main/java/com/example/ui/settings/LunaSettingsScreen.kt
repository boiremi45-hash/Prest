package com.example.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.example.domain.ai.OpenRouterClient
import com.example.domain.ai.OpenRouterModels
import com.example.domain.chateditor.LunaChatAiBrain
import com.example.domain.enhancer.CloudModelChoice
import com.example.domain.enhancer.EnhancerComputeMode
import com.example.domain.enhancer.LunaEnhancerCoordinator
import com.example.domain.enhancer.SecureTokenStore
import com.example.domain.enhancer.huggingface_config
import com.example.domain.video.LunaDynamicEffectRegistry
import com.example.domain.video.ProxyEffectPreviewCache
import androidx.compose.ui.graphics.Brush
import com.example.ui.assistant.OpenRouterModelPickerSheet
import com.example.ui.home.LunaGlowIconBadge
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.LunaMint
import com.example.ui.theme.LunaMintContainer
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianSurfaceLow
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.StudioAmber
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LunaSettingsScreen(
    coordinator: LunaEnhancerCoordinator,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val appSettings by coordinator.appSettings.collectAsStateWithLifecycle()
    val maskedToken by coordinator.maskedToken.collectAsStateWithLifecycle()
    val hasToken by coordinator.hasToken.collectAsStateWithLifecycle()
    val maskedGeminiKey by coordinator.tokenStore.maskedGeminiKey.collectAsStateWithLifecycle()
    val hasGeminiKey by coordinator.tokenStore.hasGeminiKey.collectAsStateWithLifecycle()
    val availableOrModels by OpenRouterClient.availableModels.collectAsStateWithLifecycle()
    val preRenderProgress by ProxyEffectPreviewCache.progressState.collectAsStateWithLifecycle()
    val installedExtensions by LunaDynamicEffectRegistry.extensions.collectAsStateWithLifecycle()
    val isOpenRouterConfigured = remember { OpenRouterClient.isConfigured() }

    var showOpenRouterPicker by remember { mutableStateOf(false) }
    var isTestingOpenRouter by remember { mutableStateOf(false) }
    var openRouterResultText by remember { mutableStateOf<String?>(null) }
    var openRouterResultSuccess by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        LunaDynamicEffectRegistry.init(context)
        ProxyEffectPreviewCache.refreshCacheStats(context)
    }

    var geminiInput by remember { mutableStateOf("") }
    var showGeminiInput by remember { mutableStateOf(false) }
    var isTestingGemini by remember { mutableStateOf(false) }
    var geminiResultText by remember { mutableStateOf<String?>(null) }
    var geminiResultSuccess by remember { mutableStateOf(false) }

    var tokenInput by remember { mutableStateOf("") }
    var showTokenInput by remember { mutableStateOf(false) }
    var spaceInput by remember(appSettings.spaceId) { mutableStateOf(appSettings.spaceId) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var connectionResultText by remember { mutableStateOf<String?>(null) }
    var connectionResultSuccess by remember { mutableStateOf(false) }

    val resolvedPreviewUrl = remember(spaceInput) {
        huggingface_config.resolveSpaceBaseUrl(spaceInput).getOrElse { it.message ?: "Invalid Space" }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground),
    ) {
        // Header
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(ObsidianSurfaceLow, ObsidianBackground)))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                LunaGlowIconBadge(
                    colors = listOf(LunaMint, CyberCyan),
                    size = 36.dp,
                    glowAlpha = 0.34f,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = ObsidianBackground,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "OpenRouter Free AI, Pre-render, Gemini & Enhancer",
                        style = MaterialTheme.typography.labelSmall,
                        color = LunaMint,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Section Header: HOME APPEARANCE (CHRISTMAS THEME)
            item {
                Text(
                    text = "HOME THEME • CHRISTMAS",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFFFE58F),
                    fontWeight = FontWeight.Bold,
                )
            }

            item {
                SettingsCard(
                    title = "Christmas Home & Opening Splash",
                    subtitle = "Opening animation splash, Christmas tree Home background & Liquid Glass UI",
                ) {
                    SettingsSwitchRow(
                        title = "Show Opening Animation",
                        subtitle = "Play full-screen Christmas welcome video with music once on app launch",
                        checked = appSettings.showOpeningAnimation,
                        enabled = true,
                        testTag = "settings_show_opening_animation_switch",
                        onCheckedChange = { coordinator.setShowOpeningAnimation(it) },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Christmas Theme",
                        subtitle = "Animated tree background, 55% contrast scrim, Liquid Glass cards & gold template rings",
                        checked = appSettings.christmasThemeEnabled,
                        enabled = true,
                        testTag = "settings_christmas_theme_switch",
                        onCheckedChange = { coordinator.setChristmasThemeEnabled(it) },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Animated Background",
                        subtitle = if (appSettings.reduceMotionEnabled) {
                            "Paused while Reduce Motion is ON (static first frame shown)"
                        } else {
                            "Loop muted snow & twinkling lights; shows static first frame when OFF"
                        },
                        checked = appSettings.animatedBackgroundEnabled,
                        enabled = appSettings.christmasThemeEnabled && !appSettings.reduceMotionEnabled,
                        testTag = "settings_animated_bg_switch",
                        onCheckedChange = { coordinator.setAnimatedBackgroundEnabled(it) },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Reduce Motion",
                        subtitle = "Low-end device mode: shows static first frame & disables glass blur",
                        checked = appSettings.reduceMotionEnabled,
                        enabled = appSettings.christmasThemeEnabled,
                        testTag = "settings_reduce_motion_switch",
                        onCheckedChange = { coordinator.setReduceMotionEnabled(it) },
                    )
                }
            }

            // Section Header: OPENROUTER FREE AI MODELS
            item {
                Text(
                    text = "OPENROUTER • FREE AI MODELS",
                    style = MaterialTheme.typography.labelLarge,
                    color = CyberCyan,
                    fontWeight = FontWeight.Bold,
                )
            }

            item {
                SettingsCard(
                    title = "OpenRouter XML Interpreter & Assistant",
                    subtitle = "Default: openrouter/free • Reads XML presets & builds safe runtime extensions",
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianSurfaceHigh)
                            .border(
                                1.dp,
                                if (isOpenRouterConfigured) LunaMint.copy(alpha = 0.4f) else StudioAmber.copy(alpha = 0.45f),
                                RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isOpenRouterConfigured) Icons.Filled.CheckCircle else Icons.Filled.Key,
                            contentDescription = null,
                            tint = if (isOpenRouterConfigured) LunaMint else StudioAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (isOpenRouterConfigured) {
                                "OPENROUTER_API_KEY configured via AI Studio Secrets"
                            } else {
                                "Add OPENROUTER_API_KEY in the Secrets panel in AI Studio to use free OpenRouter models."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOpenRouterConfigured) LunaMint else StudioAmber,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianSurfaceHigh.copy(alpha = 0.9f))
                            .border(1.dp, CyberCyan.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .clickable { showOpenRouterPicker = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("settings_openrouter_model_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CyberCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = OpenRouterModels.displayLabelFor(appSettings.selectedOpenRouterModelId, availableOrModels),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = appSettings.selectedOpenRouterModelId,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelMedium,
                            color = LunaMint,
                            fontWeight = FontWeight.Bold,
                        )
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Choose OpenRouter model",
                            tint = LunaMint,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            isTestingOpenRouter = true
                            openRouterResultText = null
                            scope.launch {
                                val res = OpenRouterClient.testConnection(appSettings.selectedOpenRouterModelId)
                                isTestingOpenRouter = false
                                openRouterResultSuccess = res.isSuccess
                                openRouterResultText = res.getOrElse { it.message ?: "Connection failed" }
                            }
                        },
                        enabled = !isTestingOpenRouter && isOpenRouterConfigured,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_openrouter_test_button"),
                    ) {
                        if (isTestingOpenRouter) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = CyberCyan,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Testing OpenRouter…")
                        } else {
                            Text("Test OpenRouter Connection")
                        }
                    }

                    openRouterResultText?.let { msg ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (openRouterResultSuccess) LunaMint else StudioAmber,
                        )
                    }
                }
            }

            // Section Header: EDITOR PRE-RENDER CACHE
            item {
                Text(
                    text = "EDITOR • PRE-RENDER CACHE",
                    style = MaterialTheme.typography.labelLarge,
                    color = StudioAmber,
                    fontWeight = FontWeight.Bold,
                )
            }

            item {
                SettingsCard(
                    title = "Smooth Proxy Pre-render",
                    subtitle = "Eliminates editing lag using local H.264 proxies (Export always uses original full-res)",
                ) {
                    SettingsSwitchRow(
                        title = "Auto pre-render on edits",
                        subtitle = "Automatically rebuild proxy cache after timeline changes",
                        checked = appSettings.autoPreRenderEnabled,
                        enabled = true,
                        testTag = "settings_auto_prerender_switch",
                        onCheckedChange = { coordinator.setAutoPreRenderEnabled(it) },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Include raw clips (fix 4K lag)",
                        subtitle = "Also proxy-cache unmodified clips for silky scrubbing",
                        checked = appSettings.preRenderAllClipsEnabled,
                        enabled = true,
                        testTag = "settings_prerender_all_clips_switch",
                        onCheckedChange = { coordinator.setPreRenderAllClipsEnabled(it) },
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianSurfaceHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = StudioAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Proxy cache size",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                            )
                        }
                        Text(
                            text = preRenderProgress.formattedCacheSize(),
                            style = MaterialTheme.typography.labelLarge,
                            color = CyberCyan,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch { ProxyEffectPreviewCache.clearDiskCache(context) }
                        },
                        enabled = !preRenderProgress.isRendering,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_clear_prerender_cache_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear Pre-render Cache")
                    }
                }
            }

            // Section Header: AI RUNTIME EFFECT EXTENSIONS
            item {
                Text(
                    text = "AI RUNTIME EFFECT EXTENSIONS",
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricViolet,
                    fontWeight = FontWeight.Bold,
                )
            }

            item {
                SettingsCard(
                    title = "Installed Extensions (${installedExtensions.size})",
                    subtitle = "Validated GPU shaders & composite recipes saved locally (no executable code)",
                ) {
                    if (installedExtensions.isEmpty()) {
                        Text(
                            text = "No AI extensions installed yet. Open the floating LUNA Assistant and tap \"AI Read XML\" to interpret an XML preset and automatically extend LUNA for unsupported effects.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            installedExtensions.forEach { ext ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ObsidianSurfaceHigh)
                                        .border(1.dp, OutlineSubtle, RoundedCornerShape(12.dp))
                                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Extension,
                                        contentDescription = null,
                                        tint = ElectricViolet,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ext.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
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
                                        onClick = {
                                            LunaDynamicEffectRegistry.removeExtension(ext.id)
                                            ProxyEffectPreviewCache.invalidateAll()
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_delete_ext_${ext.id}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Delete ${ext.name}",
                                            tint = StudioAmber,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section Header: LUNA AI CHAT EDITOR (GEMINI)
            item {
                Text(
                    text = "LUNA CHAT EDITOR • GEMINI AI",
                    style = MaterialTheme.typography.labelLarge,
                    color = LunaMint,
                    fontWeight = FontWeight.Bold,
                )
            }

            item {
                SettingsCard(
                    title = "Gemini API Key (Free Tier)",
                    subtitle = "Model: ${LunaChatAiBrain.MODEL_ID} • Encrypted via Android Keystore",
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianSurfaceHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (hasGeminiKey) Icons.Filled.CheckCircle else Icons.Filled.Key,
                                contentDescription = null,
                                tint = if (hasGeminiKey) LunaMint else StudioAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (hasGeminiKey) "Saved key: $maskedGeminiKey" else "No Gemini key saved (3 basic presets active)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasGeminiKey) LunaMint else StudioAmber,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "Keystore Protected",
                            tint = CyberCyan,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = geminiInput,
                        onValueChange = { geminiInput = it },
                        label = { Text("Paste Gemini API Key (AIza...)") },
                        placeholder = { Text("AIzaSy...") },
                        singleLine = true,
                        visualTransformation = if (showGeminiInput) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showGeminiInput = !showGeminiInput }) {
                                Icon(
                                    imageVector = if (showGeminiInput) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showGeminiInput) "Hide key" else "Show key",
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_gemini_key_input"),
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val res = coordinator.tokenStore.saveGeminiKey(geminiInput)
                                if (res.isSuccess) {
                                    geminiInput = ""
                                    showGeminiInput = false
                                    geminiResultSuccess = true
                                    geminiResultText = "Saved encrypted Gemini key (${res.getOrNull()})"
                                } else {
                                    geminiResultSuccess = false
                                    geminiResultText = res.exceptionOrNull()?.message
                                }
                            },
                            enabled = geminiInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LunaMint,
                                contentColor = ObsidianBackground,
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(0.85f)
                                .testTag("settings_save_gemini_button"),
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold, softWrap = false, maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                isTestingGemini = true
                                geminiResultText = null
                                scope.launch {
                                    val keyToTest = geminiInput.trim().takeIf { it.isNotEmpty() }
                                        ?: coordinator.tokenStore.getRawGeminiKey().orEmpty()
                                    val testRes = LunaChatAiBrain.testConnection(keyToTest)
                                    isTestingGemini = false
                                    geminiResultSuccess = testRes.isSuccess
                                    geminiResultText = testRes.getOrElse {
                                        it.message ?: "Connection failed"
                                    }
                                }
                            },
                            enabled = !isTestingGemini && (hasGeminiKey || geminiInput.isNotBlank()),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1.45f)
                                .testTag("settings_test_gemini_button"),
                        ) {
                            if (isTestingGemini) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CyberCyan,
                                )
                            } else {
                                Text("Test Connection", maxLines = 1, softWrap = false)
                            }
                        }

                        IconButton(
                            onClick = {
                                coordinator.tokenStore.deleteGeminiKey()
                                geminiInput = ""
                                geminiResultText = "Gemini key removed from Keystore"
                                geminiResultSuccess = false
                            },
                            enabled = hasGeminiKey,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_delete_gemini_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete Gemini Key",
                                tint = if (hasGeminiKey) MaterialTheme.colorScheme.error else Color.Gray,
                            )
                        }
                    }

                    if (!geminiResultText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = if (geminiResultSuccess) LunaMintContainer else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = geminiResultText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (geminiResultSuccess) LunaMint else MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(SecureTokenStore.GEMINI_API_KEYS_URL))
                                )
                            }
                        },
                        modifier = Modifier.testTag("settings_get_gemini_link"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = null,
                            tint = CyberCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Get free Gemini key (AI Studio)", color = CyberCyan)
                    }
                }
            }

            // Section Header: LUNA ENHANCER
            item {
                Text(
                    text = "LUNA ENHANCER",
                    style = MaterialTheme.typography.labelLarge,
                    color = CyberCyan,
                    fontWeight = FontWeight.Bold,
                )
            }

            // 1. Mode Selection
            item {
                SettingsCard(title = "Processing Mode", subtitle = "Choose default Enhancer backend") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EnhancerComputeMode.entries.forEach { mode ->
                            val selected = appSettings.mode == mode
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) LunaMintContainer else ObsidianSurfaceHigh)
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) LunaMint else OutlineSubtle,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .clickable { coordinator.setComputeMode(mode) }
                                    .padding(horizontal = 10.dp, vertical = 12.dp)
                                    .testTag("settings_mode_${mode.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = if (mode == EnhancerComputeMode.CLOUD_HF) Icons.Filled.Cloud else Icons.Filled.Memory,
                                    contentDescription = null,
                                    tint = if (selected) LunaMint else Color(0xFFB3B8D0),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (mode == EnhancerComputeMode.CLOUD_HF) "Cloud AI\nHugging Face" else "On-Device\nGPU",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) LunaMint else Color.White,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Hugging Face Token (Keystore-encrypted, masked display only)
            item {
                SettingsCard(
                    title = "Hugging Face Token",
                    subtitle = "Encrypted on device via Android Keystore (AES-256-GCM)",
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianSurfaceHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (hasToken) Icons.Filled.CheckCircle else Icons.Filled.Key,
                                contentDescription = null,
                                tint = if (hasToken) LunaMint else StudioAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (hasToken) "Saved token: $maskedToken" else "No token saved",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasToken) LunaMint else StudioAmber,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "Keystore Protected",
                            tint = CyberCyan,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Paste Hugging Face Token (hf_...)") },
                        placeholder = { Text("hf_xxxxxxxxxxxxxxxxxxxx") },
                        singleLine = true,
                        visualTransformation = if (showTokenInput) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showTokenInput = !showTokenInput }) {
                                Icon(
                                    imageVector = if (showTokenInput) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showTokenInput) "Hide token draft" else "Show token draft",
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_hf_token_input"),
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val res = coordinator.saveHuggingFaceToken(tokenInput)
                                if (res.isSuccess) {
                                    tokenInput = ""
                                    showTokenInput = false
                                    connectionResultSuccess = true
                                    connectionResultText = "Saved encrypted token (${res.getOrNull()})"
                                } else {
                                    connectionResultSuccess = false
                                    connectionResultText = res.exceptionOrNull()?.message
                                }
                            },
                            enabled = tokenInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LunaMint,
                                contentColor = ObsidianBackground,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_save_token_button"),
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                isTestingConnection = true
                                connectionResultText = null
                                scope.launch {
                                    val draftOrSaved = tokenInput.trim().takeIf { it.isNotEmpty() }
                                    val testRes = coordinator.testHuggingFaceConnection(
                                        spaceIdOverride = spaceInput,
                                        tokenOverride = draftOrSaved,
                                    )
                                    isTestingConnection = false
                                    connectionResultSuccess = testRes.isSuccess
                                    connectionResultText = testRes.getOrElse {
                                        it.message ?: "Connection failed"
                                    }
                                }
                            },
                            enabled = !isTestingConnection && (hasToken || tokenInput.isNotBlank()),
                            modifier = Modifier
                                .weight(1.25f)
                                .testTag("settings_test_connection_button"),
                        ) {
                            if (isTestingConnection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CyberCyan,
                                )
                            } else {
                                Text("Test Connection", maxLines = 1)
                            }
                        }

                        IconButton(
                            onClick = {
                                coordinator.deleteHuggingFaceToken()
                                tokenInput = ""
                                connectionResultText = "Token removed from Keystore"
                                connectionResultSuccess = false
                            },
                            enabled = hasToken,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_delete_token_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete Token",
                                tint = if (hasToken) MaterialTheme.colorScheme.error else Color.Gray,
                            )
                        }
                    }

                    if (!connectionResultText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = if (connectionResultSuccess) LunaMintContainer else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = connectionResultText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (connectionResultSuccess) LunaMint else MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(huggingface_config.HF_TOKENS_URL))
                                )
                            }
                        },
                        modifier = Modifier.testTag("settings_get_token_link"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = null,
                            tint = CyberCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("How to get free token?", color = CyberCyan)
                    }
                }
            }

            // 3. Hugging Face Space ID
            item {
                SettingsCard(
                    title = "Hugging Face Space",
                    subtitle = "Default: ${huggingface_config.SPACE_ID}",
                ) {
                    OutlinedTextField(
                        value = spaceInput,
                        onValueChange = {
                            spaceInput = it
                            coordinator.updateSpaceId(it)
                        },
                        label = { Text("Space ID (owner/space)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_hf_space_input"),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = resolvedPreviewUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = CyberCyan,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                spaceInput = huggingface_config.SPACE_ID
                                coordinator.updateSpaceId(huggingface_config.SPACE_ID)
                            },
                        ) {
                            Text("Reset Default")
                        }
                    }
                }
            }

            // 4. Cloud Model Selection
            item {
                SettingsCard(
                    title = "Cloud Model",
                    subtitle = "Select primary Hugging Face AI enhancement model",
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CloudModelChoice.entries.forEach { choice ->
                            val selected = appSettings.cloudModel == choice
                            FilterChip(
                                selected = selected,
                                onClick = { coordinator.updateCloudModel(choice) },
                                label = {
                                    Text(
                                        text = choice.label,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricViolet.copy(alpha = 0.25f),
                                    selectedLabelColor = Color.White,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_cloud_model_${choice.name}"),
                            )
                        }
                    }
                }
            }

            // 5. Privacy & Clear History
            item {
                SettingsCard(
                    title = "Cloud Privacy & Auto-Fallback",
                    subtitle = "Max 60s per cloud upload • Max 4K • Auto-cleans temp chunks",
                ) {
                    Text(
                        text = "Videos are only uploaded after explicit confirmation. Temp cache files are deleted automatically after rebuild, and any Cloud timeout (>5 min), sleeping Space retry failure, or offline network automatically falls back to real On-Device GPU enhancement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { coordinator.tokenStore.clearAllProjects() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear Saved Enhancer History")
                    }
                }
            }
        }
    }

    if (showOpenRouterPicker) {
        OpenRouterModelPickerSheet(
            selectedModelId = appSettings.selectedOpenRouterModelId,
            onSelectModel = { modelId ->
                coordinator.setSelectedOpenRouterModel(modelId)
                openRouterResultText = null
                showOpenRouterPicker = false
            },
            onDismiss = { showOpenRouterPicker = false },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(ObsidianSurfaceContainer, ObsidianSurfaceLow)))
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f))),
                RoundedCornerShape(22.dp),
            )
            .padding(16.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianSurfaceHigh.copy(alpha = 0.82f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.45f),
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.45f),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBackground,
                checkedTrackColor = LunaMint,
                uncheckedThumbColor = Color(0xFFD0D5E8),
                uncheckedTrackColor = ObsidianSurface,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}
