package com.example.domain.assistant

import com.example.data.model.CatalogEffectSpec
import com.example.data.model.CurveSpeedPreset
import com.example.data.model.LunaEffectsCatalog
import com.example.data.model.TransitionType
import com.example.data.model.VelocityPreset
import com.example.domain.chateditor.LunaChatAiBrain
import com.example.domain.enhancer.EnhanceResolution
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

enum class AssistantActionKind {
    SHAKE,
    REVERSE,
    SPEED,
    TRANSITION,
    UPSCALE,
    CATALOG_EFFECT,
    TIMESLICE,
    COLOR_AUTO_ADJUST,
    COLOR_ADJUST_CUSTOM,
    SPLIT,
    ADD_TEXT,
    ZOOM_TRANSFORM,
    RESET_TRANSFORM,
    PRE_RENDER,
}

data class AssistantTimelineContext(
    val clipCount: Int = 1,
    val activeClipId: String = "clip_main_1",
    val activeClipName: String = "Import Video Clip",
    val activeClipHasMedia: Boolean = false,
    val activeClipSourceUri: String? = null,
    val activeClipWidth: Int = 1080,
    val activeClipHeight: Int = 1920,
    val activeClipStartMs: Long = 0L,
    val activeClipEndMs: Long = 5_000L,
    val totalDurationMs: Long = 5_000L,
    val playheadMs: Long = 0L,
    val activeClipSpeed: Float = 1.0f,
    val activeClipIsReversed: Boolean = false,
)

data class AssistantSuggestion(
    val title: String,
    val subtitle: String,
    val kind: AssistantActionKind,
    val shaderKey: String? = null,
    val transitionType: TransitionType? = null,
    val speedMultiplier: Float? = null,
    val resolution: EnhanceResolution? = null,
)

data class AssistantActionSpec(
    val kind: AssistantActionKind,
    val title: String,
    val summary: String,
    val shaderKey: String? = null,
    val startMs: Long = 0L,
    val endMs: Long = 3_000L,
    val intensity: Float = 0.72f,
    val secondaryParam: Float = 0.65f,
    val speedMultiplier: Float = 1.0f,
    val velocityPreset: VelocityPreset = VelocityPreset.NONE,
    val curvePreset: CurveSpeedPreset = CurveSpeedPreset.CUSTOM,
    val transitionType: TransitionType = TransitionType.DREAMY_FLASH,
    val transitionDurationSec: Float = 0.4f,
    val upscaleResolution: EnhanceResolution = EnhanceResolution.P1080,
    val upscaleSharpness: Int = 70,
    val upscaleDenoise: Int = 35,
    val textContent: String = "",
    val zoomPercent: Float = 100f,
    val brightnessDelta: Float = 0f,
    val contrastDelta: Float = 0f,
    val saturationDelta: Float = 0f,
    val warmTempDelta: Float = 0f,
    val needsTimeRangePrompt: Boolean = false,
    val needsParamPrompt: Boolean = false,
    val needsSplitForTransition: Boolean = false,
)

sealed interface AssistantPlanResult {
    data class ActionPlan(
        val replyText: String,
        val action: AssistantActionSpec,
        val shouldAskBeforeApplying: Boolean,
        val usedGemini: Boolean = false,
    ) : AssistantPlanResult

    data class NotAvailable(
        val requestedFeature: String,
        val replyText: String,
        val suggestions: List<AssistantSuggestion>,
        val usedGemini: Boolean = false,
    ) : AssistantPlanResult
}

data class LunaUpscaleResult(
    val clipId: String,
    val clipName: String,
    val beforeUriString: String,
    val afterUriString: String,
    val inputResolution: String,
    val outputResolution: String,
    val targetResolution: EnhanceResolution,
    val durationMs: Long,
)

enum class AssistantMessageRole {
    USER,
    LUNA,
}

data class AssistantMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: AssistantMessageRole,
    val text: String,
    val actionSpec: AssistantActionSpec? = null,
    val isPendingConfig: Boolean = false,
    val isApplied: Boolean = false,
    val isUndone: Boolean = false,
    val isExpandingAdjust: Boolean = false,
    val appliedEffectLayerId: String? = null,
    val appliedClipId: String? = null,
    val canUndo: Boolean = false,
    val isProcessingUpscale: Boolean = false,
    val upscaleProgressPercent: Int = 0,
    val upscaleResult: LunaUpscaleResult? = null,
    val notAvailableSuggestions: List<AssistantSuggestion> = emptyList(),
    val aiXmlResult: com.example.domain.ai.AiXmlInterpretResult? = null,
    val aiXmlApplied: Boolean = false,
)

/**
 * Natural-language command planner for LUNA's Floating Assistant.
 * Uses Gemini (`gemini-3.5-flash-lite` -> `gemini-3-flash` -> `gemini-2.0-flash`) when an API key
 * is saved, plus deterministic local NLU fallback, strictly validating every result against LUNA's
 * real editor capabilities.
 */
object LunaAssistantEngine {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val unsupportedPatterns = listOf(
        "rotoscop" to "Rotoscoping",
        "roto brush" to "Roto Brush",
        "face swap" to "AI Face Swap",
        "deepfake" to "AI Face Swap",
        "3d camera track" to "3D Camera Tracking",
        "camera tracking" to "3D Camera Tracking",
        "optical flow" to "Optical Flow Interpolation",
        "voice clone" to "AI Voice Clone",
        "voice chang" to "AI Voice Changer",
        "object remov" to "Object Removal / Inpainting",
        "erase person" to "AI Object Erase",
        "remove person" to "AI Person Removal",
        "hair mask" to "Hair Segmentation",
        "rain particle" to "3D Rain Particles",
        "fire explosion" to "Fire / Explosion VFX",
        "lightning bolt" to "3D Lightning VFX",
        "saber" to "Saber Energy Beam",
        "stabilize" to "Auto Stabilization",
        "warp stabilizer" to "Warp Stabilizer",
        "autocaption" to "Speech-to-Text AI Captions",
        "transcribe" to "Speech-to-Text Transcription",
        "greenscreen remove" to "Full Chromakey Auto-Remove",
        "hologram" to "3D Hologram Shader",
        "liquify" to "Mesh Liquify Warp",
        "morph" to "Optical Frame Morph",
    )

    suspend fun interpretPrompt(
        prompt: String,
        timelineContext: AssistantTimelineContext,
        geminiApiKey: String?,
        openRouterApiKey: String? = null,
        openRouterModelId: String = com.example.domain.ai.OpenRouterModels.AUTO_FREE_ID,
    ): AssistantPlanResult = withContext(Dispatchers.IO) {
        val cleaned = prompt.trim()
        if (cleaned.isBlank()) {
            return@withContext AssistantPlanResult.ActionPlan(
                replyText = "Tell me what you want to apply — for example \"Add shake\", \"Reverse clip\", \"Speed 0.5x\", \"Pre-render\", or tap AI Read XML.",
                action = buildDefaultShakeSpec(timelineContext, needsRange = true, needsParams = true),
                shouldAskBeforeApplying = true,
                usedGemini = false,
            )
        }

        // 1. Check Gemini first if user saved a key, and strictly validate its returned action against real capabilities
        val key = geminiApiKey?.trim().orEmpty()
        if (key.isNotEmpty()) {
            val geminiRes = runCatching { callGeminiPlanner(key, cleaned, timelineContext) }.getOrNull()
            if (geminiRes != null) {
                return@withContext geminiRes
            }
        }

        // 2. Check OpenRouter free model (openrouter/free or selected :free model) if configured via Secrets
        if (com.example.domain.ai.OpenRouterClient.isConfiguredKey(openRouterApiKey)) {
            val orRes = runCatching {
                callOpenRouterPlanner(
                    apiKey = openRouterApiKey!!.trim(),
                    modelId = openRouterModelId,
                    prompt = cleaned,
                    ctx = timelineContext,
                )
            }.getOrNull()
            if (orRes != null) {
                return@withContext orRes
            }
        }

        // 3. Deterministic offline NLU fallback (never fakes unsupported tools)
        interpretLocally(cleaned, timelineContext, usedGemini = false)
    }

    internal fun interpretLocally(
        prompt: String,
        ctx: AssistantTimelineContext,
        usedGemini: Boolean = false,
    ): AssistantPlanResult {
        val low = prompt.lowercase(Locale.US).trim()
        val explicitRange = extractTimeRangeMs(low, ctx)
        val explicitIntensity = extractPercent(low)
        val explicitSpeed = extractSpeedMultiplier(low)
        val explicitResolution = extractResolution(low)
        val explicitDurationSec = extractDurationSec(low)

        // Check known unsupported requests first
        unsupportedPatterns.firstOrNull { (token, _) -> low.contains(token) }?.let { (_, label) ->
            return buildNotAvailable(label, low, ctx, usedGemini)
        }

        // 0. PRE-RENDER / FIX EDITING LAG
        if (low.contains("pre-render") || low.contains("prerender") || low.contains("pre render") ||
            low.contains("fix lag") || low.contains("lagging") || low.contains("laggy") ||
            low.contains("render cache") || low.contains("proxy cache") || low.contains("smooth preview")
        ) {
            return AssistantPlanResult.ActionPlan(
                replyText = "Pre-rendering smooth proxy frames to eliminate editing lag.",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.PRE_RENDER,
                    title = "Pre-render Timeline",
                    summary = "Bake smooth H.264 preview proxy cache",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 1. UPSCALE / ENHANCE (Real Media3 Transformer 720p/1080p/2K/4K)
        if (low.contains("upscale") || low.contains("enhance") || low.contains("4k") || low.contains("2k") ||
            low.contains("1080p") || low.contains("720p") || low.contains("hd") || low.contains("quality") ||
            low.contains("deblur")
        ) {
            val hasExplicitRes = explicitResolution != null
            val targetRes = explicitResolution ?: EnhanceResolution.K4
            val sharp = when {
                low.contains("max") || low.contains("ultra") || low.contains("crisp") -> 85
                low.contains("soft") || low.contains("subtle") -> 50
                else -> 72
            }
            val askParams = !hasExplicitRes
            return AssistantPlanResult.ActionPlan(
                replyText = if (askParams) {
                    "Choose target upscale resolution and clarity below to enhance \"${ctx.activeClipName}\" with Media3 GPU Transform:"
                } else {
                    "Upscaling \"${ctx.activeClipName}\" to ${targetRes.fullLabel} via Media3 Transformer…"
                },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.UPSCALE,
                    title = "Upscale to ${targetRes.shortLabel}",
                    summary = "Media3 GPU sharpen + denoise + ${targetRes.fullLabel} scale",
                    upscaleResolution = targetRes,
                    upscaleSharpness = sharp,
                    upscaleDenoise = 35,
                    needsParamPrompt = askParams,
                ),
                shouldAskBeforeApplying = askParams,
                usedGemini = usedGemini,
            )
        }

        // 2. REVERSE
        if (low.contains("reverse") || low.contains("backwards") || low.contains("rewind")) {
            val label = if (ctx.activeClipIsReversed) "Restore Forward Playback" else "Reverse Clip"
            return AssistantPlanResult.ActionPlan(
                replyText = if (ctx.activeClipIsReversed) {
                    "Restoring forward playback on \"${ctx.activeClipName}\"."
                } else {
                    "Reversing \"${ctx.activeClipName}\" cleanly from end to start (keeping same length and resetting transform)."
                },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.REVERSE,
                    title = label,
                    summary = "End-to-start FFmpeg/MediaCodec reverse • full duration",
                    startMs = ctx.activeClipStartMs,
                    endMs = ctx.activeClipEndMs,
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 3. TIMESLICE (real vertical freeze slices)
        if (low.contains("timeslice") || low.contains("time slice") || low.contains("slice")) {
            return AssistantPlanResult.ActionPlan(
                replyText = "Applying real vertical Timeslice freeze-frame at playhead (${formatSec(ctx.playheadMs)}s).",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.TIMESLICE,
                    title = "Timeslice Freeze Slices",
                    summary = "5 crisp vertical slices at playhead • clean slide-in",
                    shaderKey = "time_slice",
                    startMs = ctx.activeClipStartMs,
                    endMs = ctx.activeClipEndMs,
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 4. SHAKE
        if (low.contains("shake") || low.contains("tremble") || low.contains("Impact") || low.contains("bounce")) {
            val intensity = when {
                explicitIntensity != null -> explicitIntensity
                low.contains("hard") || low.contains("heavy") || low.contains("strong") || low.contains("intense") -> 0.88f
                low.contains("light") || low.contains("soft") || low.contains("subtle") -> 0.35f
                else -> 0.68f
            }
            val speedParam = when {
                low.contains("fast") || low.contains("hard") -> 0.80f
                low.contains("slow") -> 0.35f
                else -> 0.65f
            }
            val hasRange = explicitRange != null || mentionsWholeRange(low)
            val range = explicitRange ?: defaultEffectRange(ctx, fullClip = mentionsWholeRange(low))
            val askUser = !hasRange && explicitIntensity == null &&
                !low.contains("hard") && !low.contains("soft") && !low.contains("subtle")
            return AssistantPlanResult.ActionPlan(
                replyText = if (askUser) {
                    "Pick the time range and Shake intensity you want on the timeline:"
                } else {
                    "Added Kinetic Shake (${(intensity * 100).toInt()}%) from ${formatSec(range.first)}s to ${formatSec(range.second)}s."
                },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.SHAKE,
                    title = "Kinetic Shake",
                    summary = "${(intensity * 100).toInt()}% strength • ${formatSec(range.first)}s–${formatSec(range.second)}s",
                    shaderKey = "kinetic_shake",
                    startMs = range.first,
                    endMs = range.second,
                    intensity = intensity,
                    secondaryParam = speedParam,
                    needsTimeRangePrompt = askUser,
                    needsParamPrompt = askUser,
                ),
                shouldAskBeforeApplying = askUser,
                usedGemini = usedGemini,
            )
        }

        // 5. SPEED / VELOCITY / SLOW MO
        if (low.contains("speed") || low.contains("slow") || low.contains("fast") ||
            low.contains("velocity") || low.contains("ramp") || explicitSpeed != null
        ) {
            val velPreset = when {
                low.contains("hero drop") -> VelocityPreset.HERO_DROP
                low.contains("flash ramp") -> VelocityPreset.FLASH_RAMP
                low.contains("pulse") -> VelocityPreset.PULSE_BEAT
                low.contains("velocity") -> VelocityPreset.AUTO_VELOCITY
                else -> VelocityPreset.NONE
            }
            val curvePreset = when {
                low.contains("montage") -> CurveSpeedPreset.MONTAGE
                low.contains("hero") && velPreset == VelocityPreset.NONE -> CurveSpeedPreset.HERO
                low.contains("bullet") -> CurveSpeedPreset.BULLET
                low.contains("jump cut") -> CurveSpeedPreset.JUMP_CUT
                low.contains("flash in") -> CurveSpeedPreset.FLASH_IN
                low.contains("flash out") -> CurveSpeedPreset.FLASH_OUT
                else -> CurveSpeedPreset.CUSTOM
            }
            val multiplier = explicitSpeed ?: when {
                low.contains("very slow") -> 0.3f
                low.contains("slow") -> 0.5f
                low.contains("very fast") || low.contains("timelapse") -> 3.0f
                low.contains("fast") || low.contains("speed up") -> 1.8f
                else -> 1.0f
            }
            val hasExplicit = explicitSpeed != null || velPreset != VelocityPreset.NONE ||
                curvePreset != CurveSpeedPreset.CUSTOM || low.contains("slow") || low.contains("fast")
            val summaryText = when {
                velPreset != VelocityPreset.NONE -> "${velPreset.label} curve"
                curvePreset != CurveSpeedPreset.CUSTOM -> "${curvePreset.label} speed curve"
                else -> "${String.format(Locale.US, "%.1fx", multiplier)} playback speed"
            }
            return AssistantPlanResult.ActionPlan(
                replyText = if (!hasExplicit) {
                    "Pick your playback speed or velocity curve with the slider below:"
                } else {
                    "Applied $summaryText to \"${ctx.activeClipName}\"."
                },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.SPEED,
                    title = "Speed • $summaryText",
                    summary = summaryText,
                    speedMultiplier = multiplier,
                    velocityPreset = velPreset,
                    curvePreset = curvePreset,
                    needsParamPrompt = !hasExplicit,
                ),
                shouldAskBeforeApplying = !hasExplicit,
                usedGemini = usedGemini,
            )
        }

        // 6. TRANSITION
        if (low.contains("transition") || low.contains("flash cut") || low.contains("glitch split") ||
            low.contains("pulse fade") || low.contains("stretch left") || low.contains("light twist")
        ) {
            val resolvedType = when {
                low.contains("glitch") && low.contains("scan") -> TransitionType.SCANLINE_GLITCH
                low.contains("glitch") -> TransitionType.GLITCH_SPLIT
                low.contains("pumpkin") -> TransitionType.PUMPKIN_DROP
                low.contains("sparkle") -> TransitionType.SPARKLE_POPS
                low.contains("twist") -> TransitionType.LIGHT_TWIST
                low.contains("fade") -> TransitionType.PULSE_FADE
                low.contains("stretch") -> TransitionType.STRETCH_LEFT
                else -> TransitionType.DREAMY_FLASH
            }
            val dur = (explicitDurationSec ?: 0.4f).coerceIn(0.1f, 0.8f)
            val explicitTypeMentioned = low.contains("flash") || low.contains("glitch") || low.contains("sparkle") ||
                low.contains("twist") || low.contains("fade") || low.contains("stretch") || low.contains("pumpkin")
            val askUser = !explicitTypeMentioned || ctx.clipCount <= 1
            val needsSplit = ctx.clipCount <= 1
            return AssistantPlanResult.ActionPlan(
                replyText = when {
                    needsSplit -> "Transitions sit between 2 clips. Adjust transition style & duration below — tapping Apply will split \"${ctx.activeClipName}\" at the playhead and add the transition:"
                    askUser -> "Pick the Transition style and duration (0.1s–0.8s):"
                    else -> "Applied ${resolvedType.label} transition (${String.format(Locale.US, "%.2fs", dur)})."
                },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.TRANSITION,
                    title = "Transition • ${resolvedType.label}",
                    summary = "${resolvedType.label} • ${String.format(Locale.US, "%.2fs", dur)}",
                    transitionType = resolvedType,
                    transitionDurationSec = dur,
                    needsParamPrompt = askUser,
                    needsSplitForTransition = needsSplit,
                ),
                shouldAskBeforeApplying = askUser,
                usedGemini = usedGemini,
            )
        }

        // 7. SPLIT AT PLAYHEAD
        if (low == "split" || low.contains("split clip") || low.contains("cut at playhead") || low.contains("split here")) {
            return AssistantPlanResult.ActionPlan(
                replyText = "Splitting active clip at ${formatSec(ctx.playheadMs)}s.",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.SPLIT,
                    title = "Split Clip",
                    summary = "Cut clip at playhead ${formatSec(ctx.playheadMs)}s",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 8. ADD TEXT
        if (low.startsWith("add text") || low.startsWith("text ") || low.contains("caption ") || low.contains("title ")) {
            val extractedText = prompt
                .replace(Regex("^(?i)(add\\s+)?(text|caption|title)\\s*[:\\-]?\\s*"), "")
                .trim()
                .ifBlank { "LUNA EDIT" }
            val range = explicitRange ?: defaultEffectRange(ctx, fullClip = false)
            return AssistantPlanResult.ActionPlan(
                replyText = "Added text overlay \"$extractedText\" from ${formatSec(range.first)}s to ${formatSec(range.second)}s.",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.ADD_TEXT,
                    title = "Add Text: $extractedText",
                    summary = "${formatSec(range.first)}s–${formatSec(range.second)}s",
                    textContent = extractedText,
                    startMs = range.first,
                    endMs = range.second,
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 9. TRANSFORM ZOOM / RESET TRANSFORM
        if (low.contains("reset transform")) {
            return AssistantPlanResult.ActionPlan(
                replyText = "Resetting clip zoom, position, rotation, and transform keyframes.",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.RESET_TRANSFORM,
                    title = "Reset Transform",
                    summary = "Zoom 100%, Pos (0, 0), Rotation 0°",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }
        if (low.contains("zoom")) {
            val z = extractZoomPercent(low) ?: 135f
            return AssistantPlanResult.ActionPlan(
                replyText = "Set clip zoom to ${z.toInt()}%.",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.ZOOM_TRANSFORM,
                    title = "Zoom ${z.toInt()}%",
                    summary = "Transform scale ${z.toInt()}%",
                    zoomPercent = z.coerceIn(100f, 300f),
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 10. COLOR / AUTO ADJUST / CC LOOKS
        if (low.contains("auto adjust") || low.contains("auto color") || low.contains("color grade") ||
            low.contains("cc") || low.contains("brighten") || low.contains("darker") ||
            low.contains("contrast") || low.contains("vibrant") || low.contains("warm") || low.contains("cinematic")
        ) {
            if (low.contains("warm") || low.contains("brighten") || low.contains("darker") || low.contains("vibrant")) {
                val b = when {
                    low.contains("brighten") -> 14f
                    low.contains("darker") || low.contains("dark") -> -14f
                    else -> 2f
                }
                val c = if (low.contains("contrast") || low.contains("cinematic") || low.contains("dark")) 14f else 6f
                val s = if (low.contains("vibrant")) 18f else 8f
                val t = if (low.contains("warm")) 16f else 0f
                return AssistantPlanResult.ActionPlan(
                    replyText = "Adjusted clip color balance to match your prompt.",
                    action = AssistantActionSpec(
                        kind = AssistantActionKind.COLOR_ADJUST_CUSTOM,
                        title = "Color Adjustment",
                        summary = "Brightness ${b.toInt()} • Contrast ${c.toInt()} • Sat ${s.toInt()}",
                        brightnessDelta = b,
                        contrastDelta = c,
                        saturationDelta = s,
                        warmTempDelta = t,
                    ),
                    shouldAskBeforeApplying = false,
                    usedGemini = usedGemini,
                )
            }
            return AssistantPlanResult.ActionPlan(
                replyText = "Applied Smart Auto Color & Contrast balance to \"${ctx.activeClipName}\".",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.COLOR_AUTO_ADJUST,
                    title = "Smart Auto Color Adjust",
                    summary = "Balanced brilliance, clarity, highlights & shadows",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 11. REAL CATALOG GPU EFFECTS (23 shaders)
        val matchedCatalog = matchCatalogEffect(low)
        if (matchedCatalog != null) {
            val intensity = explicitIntensity ?: matchedCatalog.defaultIntensity
            val hasExplicitRange = explicitRange != null || mentionsWholeRange(low)
            val range = explicitRange ?: defaultEffectRange(ctx, fullClip = mentionsWholeRange(low))
            val askUser = !hasExplicitRange && explicitIntensity == null
            return AssistantPlanResult.ActionPlan(
                replyText = if (askUser) {
                    "Pick the timeline range and ${matchedCatalog.name} intensity:"
                } else {
                    "Added ${matchedCatalog.name} (${(intensity * 100).toInt()}%) from ${formatSec(range.first)}s to ${formatSec(range.second)}s."
                },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.CATALOG_EFFECT,
                    title = matchedCatalog.name,
                    summary = "${matchedCatalog.name} • ${(intensity * 100).toInt()}% • ${formatSec(range.first)}s–${formatSec(range.second)}s",
                    shaderKey = matchedCatalog.shaderKey,
                    startMs = range.first,
                    endMs = range.second,
                    intensity = intensity,
                    secondaryParam = 0.6f,
                    needsTimeRangePrompt = askUser,
                    needsParamPrompt = askUser,
                ),
                shouldAskBeforeApplying = askUser,
                usedGemini = usedGemini,
            )
        }

        // 11b. INSTALLED AI RUNTIME EFFECT EXTENSIONS (ext:*)
        val matchedExt = com.example.domain.video.LunaDynamicEffectRegistry.extensions.value.firstOrNull { ext ->
            val n = ext.name.trim().lowercase(Locale.US)
            val idSpaced = ext.id.replace('_', ' ').lowercase(Locale.US)
            (n.length >= 3 && low.contains(n)) || (idSpaced.length >= 3 && low.contains(idSpaced))
        }
        if (matchedExt != null) {
            val intensity = explicitIntensity ?: matchedExt.defaultIntensity
            val range = explicitRange ?: defaultEffectRange(ctx, fullClip = mentionsWholeRange(low))
            return AssistantPlanResult.ActionPlan(
                replyText = "Added installed extension ${matchedExt.name} (${(intensity * 100).toInt()}%) from ${formatSec(range.first)}s to ${formatSec(range.second)}s.",
                action = AssistantActionSpec(
                    kind = AssistantActionKind.CATALOG_EFFECT,
                    title = matchedExt.name,
                    summary = "${matchedExt.mode.label} • ${(intensity * 100).toInt()}% • ${formatSec(range.first)}s–${formatSec(range.second)}s",
                    shaderKey = matchedExt.shaderKey(),
                    startMs = range.first,
                    endMs = range.second,
                    intensity = intensity,
                    secondaryParam = matchedExt.defaultP1,
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedGemini,
            )
        }

        // 12. Anything not recognized cleanly -> explicit "not available yet" + 3 closest real LUNA tools
        return buildNotAvailable(
            requestedFeature = extractFeatureLabelFromPrompt(prompt),
            promptLow = low,
            ctx = ctx,
            usedGemini = usedGemini,
        )
    }

    private fun buildPlannerSystemText(): String {
        val effectList = LunaEffectsCatalog.allEffects.joinToString(", ") { "${it.shaderKey} (${it.name})" }
        val extList = com.example.domain.video.LunaDynamicEffectRegistry.extensions.value
            .take(16)
            .joinToString(", ") { "${it.shaderKey()} (${it.name})" }
        val extClause = if (extList.isNotBlank()) "\n            - installed_extensions (also valid for catalog_effect): $extList" else ""
        return """
            You are LUNA Assistant, an on-device mobile video editor AI inside LUNA Studio.
            Map the user's natural language request to ONE REAL editor action, OR set "supported": false if LUNA does NOT support that effect/feature.
            NEVER pretend an unsupported feature is supported.

            REAL SUPPORTED CAPABILITIES:
            - shake (Kinetic Shake, requires time range + intensity 0.1..1.0)
            - reverse (True end-to-start FFmpeg/MediaCodec reverse on active clip)
            - speed (Speed multiplier 0.1..10.0 OR velocity_preset from [AUTO_VELOCITY, PULSE_BEAT, FLASH_RAMP, HERO_DROP] OR curve from [MONTAGE, HERO, BULLET, JUMP_CUT, FLASH_IN, FLASH_OUT])
            - transition (Type from [DREAMY_FLASH, GLITCH_SPLIT, PUMPKIN_DROP, SPARKLE_POPS, LIGHT_TWIST, SCANLINE_GLITCH, PULSE_FADE, STRETCH_LEFT], duration_sec 0.1..0.8)
            - upscale (Media3 GPU Enhancer + Presentation scaler to target_resolution in [P720, P1080, K2, K4])
            - timeslice (Freeze frame vertical slices at playhead)
            - pre_render (Pre-render proxy preview cache to fix editing lag/stutter)
            - color_auto (Smart auto color/contrast)
            - split (Split clip at playhead)
            - add_text (Add text overlay)
            - catalog_effect (shader_key strictly from: $effectList)$extClause

            Respond with ONE valid JSON object ONLY:
            {
              "supported": true | false,
              "requested_feature": "short name if unsupported",
              "action_type": "shake" | "reverse" | "speed" | "transition" | "upscale" | "catalog_effect" | "timeslice" | "pre_render" | "color_auto" | "split" | "add_text" | "none",
              "shader_key": "exact shaderKey or empty",
              "start_sec": number or null,
              "end_sec": number or null,
              "whole_clip": boolean,
              "intensity": number 0.1..1.0 or null,
              "speed_multiplier": number 0.1..10.0 or null,
              "velocity_preset": "AUTO_VELOCITY" | "PULSE_BEAT" | "FLASH_RAMP" | "HERO_DROP" | "NONE",
              "transition_type": "DREAMY_FLASH" | "GLITCH_SPLIT" | "PUMPKIN_DROP" | "SPARKLE_POPS" | "LIGHT_TWIST" | "SCANLINE_GLITCH" | "PULSE_FADE" | "STRETCH_LEFT",
              "transition_duration_sec": number 0.1..0.8 or null,
              "target_resolution": "P720" | "P1080" | "K2" | "K4" or null,
              "text_content": "string or empty",
              "needs_clarification": boolean,
              "closest_three_keys": ["3 exact keys from real actions/catalog_effects when supported=false"],
              "reply": "1-2 short natural sentences"
            }
        """.trimIndent()
    }

    private fun buildPlannerUserTurn(prompt: String, ctx: AssistantTimelineContext): String = """
        Active timeline context:
        - clip: "${ctx.activeClipName}", clips=${ctx.clipCount}, has_media=${ctx.activeClipHasMedia}
        - clip range: ${formatSec(ctx.activeClipStartMs)}s .. ${formatSec(ctx.activeClipEndMs)}s (total=${formatSec(ctx.totalDurationMs)}s, playhead=${formatSec(ctx.playheadMs)}s)
        - current speed=${ctx.activeClipSpeed}x, reversed=${ctx.activeClipIsReversed}

        User command: "$prompt"
    """.trimIndent()

    private suspend fun callOpenRouterPlanner(
        apiKey: String,
        modelId: String,
        prompt: String,
        ctx: AssistantTimelineContext,
    ): AssistantPlanResult? {
        val completion = com.example.domain.ai.OpenRouterClient.chatCompletion(
            modelId = modelId,
            systemPrompt = buildPlannerSystemText(),
            userPrompt = buildPlannerUserTurn(prompt, ctx),
            expectJson = true,
            temperature = 0.2f,
            maxTokens = 640,
            apiKeyOverride = apiKey,
        ).getOrNull() ?: return null
        return runCatching {
            parsePlannerJsonText(completion.content, prompt, ctx, usedCloud = true)
        }.getOrNull()
    }

    private fun callGeminiPlanner(
        apiKey: String,
        prompt: String,
        ctx: AssistantTimelineContext,
    ): AssistantPlanResult? {
        val systemText = buildPlannerSystemText()
        val userTurn = buildPlannerUserTurn(prompt, ctx)

        val bodyObj = JsonObject(
            mapOf(
                "system_instruction" to JsonObject(
                    mapOf("parts" to JsonArray(listOf(JsonObject(mapOf("text" to JsonPrimitive(systemText))))))
                ),
                "contents" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "role" to JsonPrimitive("user"),
                                "parts" to JsonArray(listOf(JsonObject(mapOf("text" to JsonPrimitive(userTurn))))),
                            )
                        )
                    )
                ),
                "generationConfig" to JsonObject(
                    mapOf(
                        "temperature" to JsonPrimitive(0.2f),
                        "responseMimeType" to JsonPrimitive("application/json"),
                        "maxOutputTokens" to JsonPrimitive(512),
                    )
                ),
            )
        )

        val result = LunaChatAiBrain.executeWithModelFallback { modelId ->
            var code: Int? = null
            val callRes = runCatching {
                val req = Request.Builder()
                    .url(LunaChatAiBrain.endpointForModel(modelId))
                    .header("x-goog-api-key", apiKey)
                    .post(bodyObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    code = resp.code
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    parseGeminiPlannerResponse(raw, prompt, ctx)
                }
            }
            code to callRes
        }
        return result.getOrNull()
    }

    private fun parseGeminiPlannerResponse(
        rawBody: String,
        originalPrompt: String,
        ctx: AssistantTimelineContext,
    ): AssistantPlanResult {
        val root = jsonCodec.parseToJsonElement(rawBody).jsonObject
        val text = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull
            ?: return interpretLocally(originalPrompt, ctx, usedGemini = false)
        return parsePlannerJsonText(text, originalPrompt, ctx, usedCloud = true)
    }

    private fun parsePlannerJsonText(
        rawText: String,
        originalPrompt: String,
        ctx: AssistantTimelineContext,
        usedCloud: Boolean,
    ): AssistantPlanResult {
        val cleaned = com.example.domain.ai.AiXmlPresetInterpreter.extractJsonObjectText(rawText)
        val obj = jsonCodec.parseToJsonElement(cleaned).jsonObject
        val supported = obj["supported"]?.jsonPrimitive?.booleanOrNull ?: true
        if (!supported) {
            val feature = obj["requested_feature"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: extractFeatureLabelFromPrompt(originalPrompt)
            val suggestedKeys = obj["closest_three_keys"]?.jsonArray?.mapNotNull {
                it.jsonPrimitive.contentOrNull
            }.orEmpty()
            val mappedSuggestions = resolveClosestThree(suggestedKeys, originalPrompt.lowercase(Locale.US), ctx)
            return AssistantPlanResult.NotAvailable(
                requestedFeature = feature,
                replyText = "\"$feature\" is not available yet in LUNA. Closest 3 real tools you can apply:",
                suggestions = mappedSuggestions,
                usedGemini = true,
            )
        }

        val actionType = obj["action_type"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase(Locale.US)
        val shaderKey = obj["shader_key"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val startSec = obj["start_sec"]?.jsonPrimitive?.floatOrNull
        val endSec = obj["end_sec"]?.jsonPrimitive?.floatOrNull
        val wholeClip = obj["whole_clip"]?.jsonPrimitive?.booleanOrNull ?: false
        val intensity = obj["intensity"]?.jsonPrimitive?.floatOrNull
        val speedMul = obj["speed_multiplier"]?.jsonPrimitive?.floatOrNull
        val velRaw = obj["velocity_preset"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val transRaw = obj["transition_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val transDur = obj["transition_duration_sec"]?.jsonPrimitive?.floatOrNull
        val resRaw = obj["target_resolution"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val textContent = obj["text_content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val reply = obj["reply"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val needsClarify = obj["needs_clarification"]?.jsonPrimitive?.booleanOrNull ?: false

        val total = ctx.totalDurationMs.coerceAtLeast(1_000L)
        val resolvedStart = if (wholeClip) {
            ctx.activeClipStartMs
        } else {
            startSec?.let { (it * 1000f).roundToLong().coerceIn(0L, total - 300L) }
                ?: defaultEffectRange(ctx, fullClip = false).first
        }
        val resolvedEnd = if (wholeClip) {
            ctx.activeClipEndMs
        } else {
            endSec?.let { (it * 1000f).roundToLong().coerceIn(resolvedStart + 300L, total) }
                ?: defaultEffectRange(ctx, fullClip = false).second
        }
        val hasBounds = (startSec != null && endSec != null) || wholeClip

        return when (actionType) {
            "shake" -> {
                val str = (intensity ?: 0.68f).coerceIn(0.15f, 1.0f)
                val ask = needsClarify || (!hasBounds && intensity == null)
                AssistantPlanResult.ActionPlan(
                    replyText = reply.ifBlank {
                        if (ask) "Pick the Shake time range and intensity below:"
                        else "Added Kinetic Shake (${(str * 100).toInt()}%) from ${formatSec(resolvedStart)}s to ${formatSec(resolvedEnd)}s."
                    },
                    action = AssistantActionSpec(
                        kind = AssistantActionKind.SHAKE,
                        title = "Kinetic Shake",
                        summary = "${(str * 100).toInt()}% strength • ${formatSec(resolvedStart)}s–${formatSec(resolvedEnd)}s",
                        shaderKey = "kinetic_shake",
                        startMs = resolvedStart,
                        endMs = resolvedEnd,
                        intensity = str,
                        needsTimeRangePrompt = ask,
                        needsParamPrompt = ask,
                    ),
                    shouldAskBeforeApplying = ask,
                    usedGemini = true,
                )
            }

            "reverse" -> AssistantPlanResult.ActionPlan(
                replyText = reply.ifBlank { "Reversing \"${ctx.activeClipName}\" cleanly end-to-start." },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.REVERSE,
                    title = if (ctx.activeClipIsReversed) "Restore Forward Playback" else "Reverse Clip",
                    summary = "End-to-start FFmpeg/MediaCodec reverse • full duration",
                    startMs = ctx.activeClipStartMs,
                    endMs = ctx.activeClipEndMs,
                ),
                shouldAskBeforeApplying = false,
                usedGemini = true,
            )

            "speed" -> {
                val vel = VelocityPreset.entries.firstOrNull { it.name.equals(velRaw, ignoreCase = true) } ?: VelocityPreset.NONE
                val spd = (speedMul ?: 1.0f).coerceIn(0.1f, 10.0f)
                val ask = needsClarify && speedMul == null && vel == VelocityPreset.NONE
                AssistantPlanResult.ActionPlan(
                    replyText = reply.ifBlank {
                        if (ask) "Choose playback speed or velocity preset below:"
                        else "Applied ${if (vel != VelocityPreset.NONE) vel.label else "${spd}x"} speed."
                    },
                    action = AssistantActionSpec(
                        kind = AssistantActionKind.SPEED,
                        title = if (vel != VelocityPreset.NONE) "Speed • ${vel.label}" else "Speed • ${spd}x",
                        summary = if (vel != VelocityPreset.NONE) vel.label else "${spd}x speed",
                        speedMultiplier = spd,
                        velocityPreset = vel,
                        needsParamPrompt = ask,
                    ),
                    shouldAskBeforeApplying = ask,
                    usedGemini = true,
                )
            }

            "transition" -> {
                val type = TransitionType.entries.firstOrNull {
                    it != TransitionType.NONE && it.name.equals(transRaw, ignoreCase = true)
                } ?: TransitionType.DREAMY_FLASH
                val dur = (transDur ?: 0.4f).coerceIn(0.1f, 0.8f)
                val ask = needsClarify || ctx.clipCount <= 1
                AssistantPlanResult.ActionPlan(
                    replyText = reply.ifBlank {
                        if (ctx.clipCount <= 1) "Transitions sit between 2 clips — tap Apply to split at playhead and insert ${type.label}:"
                        else "Applied ${type.label} transition (${dur}s)."
                    },
                    action = AssistantActionSpec(
                        kind = AssistantActionKind.TRANSITION,
                        title = "Transition • ${type.label}",
                        summary = "${type.label} • ${String.format(Locale.US, "%.2fs", dur)}",
                        transitionType = type,
                        transitionDurationSec = dur,
                        needsParamPrompt = ask,
                        needsSplitForTransition = ctx.clipCount <= 1,
                    ),
                    shouldAskBeforeApplying = ask,
                    usedGemini = true,
                )
            }

            "upscale" -> {
                val targetRes = EnhanceResolution.entries.firstOrNull {
                    it.name.equals(resRaw, ignoreCase = true)
                }
                val resolvedRes = targetRes ?: EnhanceResolution.K4
                val ask = targetRes == null || needsClarify
                AssistantPlanResult.ActionPlan(
                    replyText = reply.ifBlank {
                        if (ask) "Select target resolution for Media3 GPU Upscale:"
                        else "Upscaling \"${ctx.activeClipName}\" to ${resolvedRes.fullLabel} via Media3 Transformer…"
                    },
                    action = AssistantActionSpec(
                        kind = AssistantActionKind.UPSCALE,
                        title = "Upscale to ${resolvedRes.shortLabel}",
                        summary = "Media3 GPU + ${resolvedRes.fullLabel}",
                        upscaleResolution = resolvedRes,
                        needsParamPrompt = ask,
                    ),
                    shouldAskBeforeApplying = ask,
                    usedGemini = true,
                )
            }

            "timeslice" -> AssistantPlanResult.ActionPlan(
                replyText = reply.ifBlank { "Applying crisp vertical Timeslice at playhead." },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.TIMESLICE,
                    title = "Timeslice Freeze Slices",
                    summary = "5 crisp slices at playhead",
                    shaderKey = "time_slice",
                    startMs = ctx.activeClipStartMs,
                    endMs = ctx.activeClipEndMs,
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedCloud,
            )

            "pre_render" -> AssistantPlanResult.ActionPlan(
                replyText = reply.ifBlank { "Starting proxy pre-render to eliminate editing lag." },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.PRE_RENDER,
                    title = "Pre-render Timeline",
                    summary = "Bake smooth H.264 preview proxy cache",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = usedCloud,
            )

            "color_auto" -> AssistantPlanResult.ActionPlan(
                replyText = reply.ifBlank { "Applied Smart Auto Color balance." },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.COLOR_AUTO_ADJUST,
                    title = "Smart Auto Color Adjust",
                    summary = "Balanced brilliance, clarity & shadows",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = true,
            )

            "split" -> AssistantPlanResult.ActionPlan(
                replyText = reply.ifBlank { "Splitting active clip at ${formatSec(ctx.playheadMs)}s." },
                action = AssistantActionSpec(
                    kind = AssistantActionKind.SPLIT,
                    title = "Split Clip",
                    summary = "Cut at ${formatSec(ctx.playheadMs)}s",
                ),
                shouldAskBeforeApplying = false,
                usedGemini = true,
            )

            "add_text" -> {
                val cleanText = textContent.ifBlank { "LUNA EDIT" }
                AssistantPlanResult.ActionPlan(
                    replyText = reply.ifBlank { "Added text \"$cleanText\"." },
                    action = AssistantActionSpec(
                        kind = AssistantActionKind.ADD_TEXT,
                        title = "Add Text: $cleanText",
                        summary = "${formatSec(resolvedStart)}s–${formatSec(resolvedEnd)}s",
                        textContent = cleanText,
                        startMs = resolvedStart,
                        endMs = resolvedEnd,
                    ),
                    shouldAskBeforeApplying = false,
                    usedGemini = true,
                )
            }

            "catalog_effect" -> {
                val spec = LunaEffectsCatalog.byShaderKey(shaderKey)
                val ext = if (spec == null) com.example.domain.video.LunaDynamicEffectRegistry.findByShaderKey(shaderKey) else null
                if (spec == null && ext == null) {
                    buildNotAvailable(
                        requestedFeature = extractFeatureLabelFromPrompt(originalPrompt),
                        promptLow = originalPrompt.lowercase(Locale.US),
                        ctx = ctx,
                        usedGemini = usedCloud,
                    )
                } else {
                    val fxName = spec?.name ?: ext!!.name
                    val fxKey = spec?.shaderKey ?: ext!!.shaderKey()
                    val defaultInt = spec?.defaultIntensity ?: ext!!.defaultIntensity
                    val str = (intensity ?: defaultInt).coerceIn(0.15f, 1.0f)
                    val ask = needsClarify || (!hasBounds && intensity == null)
                    AssistantPlanResult.ActionPlan(
                        replyText = reply.ifBlank {
                            if (ask) "Pick the time range and $fxName strength:"
                            else "Added $fxName (${(str * 100).toInt()}%) from ${formatSec(resolvedStart)}s to ${formatSec(resolvedEnd)}s."
                        },
                        action = AssistantActionSpec(
                            kind = AssistantActionKind.CATALOG_EFFECT,
                            title = fxName,
                            summary = "$fxName • ${(str * 100).toInt()}% • ${formatSec(resolvedStart)}s–${formatSec(resolvedEnd)}s",
                            shaderKey = fxKey,
                            startMs = resolvedStart,
                            endMs = resolvedEnd,
                            intensity = str,
                            needsTimeRangePrompt = ask,
                            needsParamPrompt = ask,
                        ),
                        shouldAskBeforeApplying = ask,
                        usedGemini = usedCloud,
                    )
                }
            }

            else -> interpretLocally(originalPrompt, ctx, usedGemini = true)
        }
    }

    private fun buildNotAvailable(
        requestedFeature: String,
        promptLow: String,
        ctx: AssistantTimelineContext,
        usedGemini: Boolean,
    ): AssistantPlanResult.NotAvailable {
        val closest = resolveClosestThree(emptyList(), promptLow, ctx)
        return AssistantPlanResult.NotAvailable(
            requestedFeature = requestedFeature,
            replyText = "\"$requestedFeature\" is not available yet in LUNA. Here are the closest 3 tools you can apply right now:",
            suggestions = closest,
            usedGemini = usedGemini,
        )
    }

    private fun resolveClosestThree(
        geminiKeys: List<String>,
        promptLow: String,
        @Suppress("UNUSED_PARAMETER") ctx: AssistantTimelineContext,
    ): List<AssistantSuggestion> {
        val out = mutableListOf<AssistantSuggestion>()

        // Map any valid keys returned by Gemini first
        for (rawKey in geminiKeys) {
            if (out.size >= 3) break
            val spec = LunaEffectsCatalog.byShaderKey(rawKey)
            if (spec != null && out.none { it.shaderKey == spec.shaderKey }) {
                out += suggestionFromCatalog(spec)
            } else if (rawKey.equals("upscale", ignoreCase = true) && out.none { it.kind == AssistantActionKind.UPSCALE }) {
                out += AssistantSuggestion("Upscale 1080p / 4K", "Media3 GPU Enhancer upscale", AssistantActionKind.UPSCALE, resolution = EnhanceResolution.P1080)
            } else if (rawKey.equals("reverse", ignoreCase = true) && out.none { it.kind == AssistantActionKind.REVERSE }) {
                out += AssistantSuggestion("Reverse Clip", "True end-to-start clip reverse", AssistantActionKind.REVERSE)
            }
        }

        // Semantic heuristic matching against real LUNA tools
        val pool: List<AssistantSuggestion> = when {
            promptLow.contains("fire") || promptLow.contains("rain") || promptLow.contains("saber") || promptLow.contains("lightning") -> listOf(
                suggestionFromCatalogKey("particle_spark"),
                suggestionFromCatalogKey("golden_ray"),
                suggestionFromCatalogKey("neon_ray"),
            )
            promptLow.contains("rotoscop") || promptLow.contains("person") || promptLow.contains("erase") || promptLow.contains("hair") -> listOf(
                suggestionFromCatalogKey("luma_cutout"),
                suggestionFromCatalogKey("depth_fog"),
                suggestionFromCatalogKey("luma_fade"),
            )
            promptLow.contains("3d") || promptLow.contains("camera") || promptLow.contains("stabiliz") -> listOf(
                suggestionFromCatalogKey("perspective_3d"),
                suggestionFromCatalogKey("kinetic_shake"),
                suggestionFromCatalogKey("radial_blur"),
            )
            promptLow.contains("voice") || promptLow.contains("caption") || promptLow.contains("transcrib") -> listOf(
                AssistantSuggestion("Add Text Title", "Place custom text on timeline", AssistantActionKind.ADD_TEXT),
                suggestionFromCatalogKey("audio_beat_flash"),
                suggestionFromCatalogKey("text_glow_pulse"),
            )
            promptLow.contains("optical") || promptLow.contains("morph") -> listOf(
                AssistantSuggestion("Speed Ramp (0.5x)", "Smooth slow motion speed", AssistantActionKind.SPEED, speedMultiplier = 0.5f),
                AssistantSuggestion("Upscale 4K", "Media3 GPU sharpness & upscale", AssistantActionKind.UPSCALE, resolution = EnhanceResolution.K4),
                suggestionFromCatalogKey("radial_blur"),
            )
            else -> listOf(
                suggestionFromCatalogKey("kinetic_shake"),
                suggestionFromCatalogKey("rgb_glitch"),
                suggestionFromCatalogKey("golden_ray"),
            )
        }

        for (item in pool) {
            if (out.size >= 3) break
            if (out.none { it.title == item.title }) {
                out += item
            }
        }
        return out.take(3)
    }

    private fun suggestionFromCatalogKey(key: String): AssistantSuggestion {
        val spec = LunaEffectsCatalog.byShaderKey(key) ?: LunaEffectsCatalog.allEffects.first()
        return suggestionFromCatalog(spec)
    }

    private fun suggestionFromCatalog(spec: CatalogEffectSpec): AssistantSuggestion =
        AssistantSuggestion(
            title = spec.name,
            subtitle = spec.summary,
            kind = if (spec.shaderKey == "kinetic_shake") AssistantActionKind.SHAKE else AssistantActionKind.CATALOG_EFFECT,
            shaderKey = spec.shaderKey,
        )

    private fun matchCatalogEffect(low: String): CatalogEffectSpec? {
        val keywordPairs = listOf(
            listOf("rgb glitch", "rgb", "glitch") to "rgb_glitch",
            listOf("tracking glitch", "tracking", "vhs") to "tracking_glitch",
            listOf("delay glitch", "ghost trail", "ghost") to "delay_glitch",
            listOf("radial blur", "zoom blur") to "radial_blur",
            listOf("blur", "gaussian", "defocus") to "blur",
            listOf("ripple", "wave") to "ripple",
            listOf("neon outline", "outline") to "neon_outline",
            listOf("neon brush", "brush") to "neon_brush",
            listOf("neon ray", "neon") to "neon_ray",
            listOf("golden ray", "golden", "sunbeam") to "golden_ray",
            listOf("retro ray", "retro", "vintage") to "retro_rays",
            listOf("dreamland", "halation", "dream") to "dreamland",
            listOf("sharpen", "clarity") to "sharpen_pro",
            listOf("beat flash", "strobe", "flash") to "audio_beat_flash",
            listOf("spark", "bokeh", "particles") to "particle_spark",
            listOf("snow", "analog", "grain") to "analog_snow",
            listOf("mirror", "kaleidoscope") to "mirror_tile",
            listOf("3d perspective", "3d tilt", "tilt") to "perspective_3d",
            listOf("depth fog", "fog", "haze") to "depth_fog",
            listOf("chromatic", "aberration") to "chromatic_split",
            listOf("laser", "laser grid") to "laser_grid",
            listOf("led matrix", "led") to "led_matrix",
            listOf("matrix", "mosaic", "panels") to "matrix_panels",
            listOf("flash copies", "clone") to "flash_copies",
            listOf("photo strip", "filmstrip") to "photo_strip",
            listOf("luma fade", "fade") to "luma_fade",
            listOf("luma cutout", "cutout") to "luma_cutout",
            listOf("gradient look", "gradient") to "gradient_looks",
            listOf("box repeat", "nested") to "box_repeat",
            listOf("text glow", "pulse") to "text_glow_pulse",
        )
        for ((keys, shader) in keywordPairs) {
            if (keys.any { k -> low.contains(k) }) {
                return LunaEffectsCatalog.byShaderKey(shader)
            }
        }
        return null
    }

    private fun extractFeatureLabelFromPrompt(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("^(?i)(please\\s+|can you\\s+|add\\s+|apply\\s+|do\\s+|make\\s+|create\\s+)"), "")
            .trim()
        return cleaned.take(42).ifBlank { "Requested effect" }
    }

    private fun defaultEffectRange(ctx: AssistantTimelineContext, fullClip: Boolean): Pair<Long, Long> {
        if (fullClip) {
            return ctx.activeClipStartMs to ctx.activeClipEndMs.coerceAtLeast(ctx.activeClipStartMs + 500L)
        }
        val total = ctx.totalDurationMs.coerceAtLeast(1_000L)
        val clipStart = ctx.activeClipStartMs.coerceIn(0L, total - 400L)
        val clipEnd = ctx.activeClipEndMs.coerceIn(clipStart + 400L, total)
        val clipDur = clipEnd - clipStart
        if (clipDur <= 2_500L) return clipStart to clipEnd
        val s = ctx.playheadMs.coerceIn(clipStart, clipEnd - 800L)
        val e = (s + 2_000L).coerceAtMost(clipEnd)
        return s to e
    }

    private fun mentionsWholeRange(low: String): Boolean =
        low.contains("whole") || low.contains("full") || low.contains("entire") || low.contains("all clip") || low.contains("all video")

    private fun extractTimeRangeMs(low: String, ctx: AssistantTimelineContext): Pair<Long, Long>? {
        val total = ctx.totalDurationMs.coerceAtLeast(1_000L)
        // Match "from 1.5s to 4s" or "1s-3s" or "2 to 5 sec"
        val rangeRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|seconds?)?\\s*(?:to|-|–|->)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|seconds?)?")
        rangeRegex.find(low)?.let { m ->
            val a = m.groupValues[1].toFloatOrNull() ?: return@let
            val b = m.groupValues[2].toFloatOrNull() ?: return@let
            if (b > a) {
                val s = (a * 1000f).roundToLong().coerceIn(0L, (total - 300L).coerceAtLeast(0L))
                val e = (b * 1000f).roundToLong().coerceIn(s + 300L, total)
                return s to e
            }
        }
        // Match "first 2s" / "first 1.5 seconds"
        val firstRegex = Regex("first\\s+(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|seconds?)")
        firstRegex.find(low)?.let { m ->
            val len = m.groupValues[1].toFloatOrNull() ?: return@let
            val e = (len * 1000f).roundToLong().coerceIn(400L, total)
            return 0L to e
        }
        // Match "last 2s"
        val lastRegex = Regex("last\\s+(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|seconds?)")
        lastRegex.find(low)?.let { m ->
            val len = m.groupValues[1].toFloatOrNull() ?: return@let
            val d = (len * 1000f).roundToLong().coerceIn(400L, total)
            return (total - d).coerceAtLeast(0L) to total
        }
        return null
    }

    private fun extractPercent(low: String): Float? {
        val pctRegex = Regex("(\\d{1,3})\\s*%")
        val valNum = pctRegex.find(low)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return (valNum / 100f).coerceIn(0.10f, 1.0f)
    }

    private fun extractSpeedMultiplier(low: String): Float? {
        val speedRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*x\\b")
        return speedRegex.find(low)?.groupValues?.get(1)?.toFloatOrNull()?.coerceIn(0.1f, 10.0f)
    }

    private fun extractDurationSec(low: String): Float? {
        val durRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|seconds?)\\b")
        return durRegex.find(low)?.groupValues?.get(1)?.toFloatOrNull()?.coerceIn(0.1f, 0.8f)
    }

    private fun extractZoomPercent(low: String): Float? {
        val rawPct = Regex("(\\d{2,3})\\s*%").find(low)?.groupValues?.get(1)?.toFloatOrNull()
        if (rawPct != null) return rawPct.coerceIn(100f, 300f)
        val mul = Regex("zoom\\s*(?:to|at)?\\s*(\\d+(?:\\.\\d+)?)\\s*x").find(low)?.groupValues?.get(1)?.toFloatOrNull()
        if (mul != null) return (mul * 100f).coerceIn(100f, 300f)
        return null
    }

    private fun extractResolution(low: String): EnhanceResolution? = when {
        low.contains("4k") || low.contains("2160") || low.contains("uhd") -> EnhanceResolution.K4
        low.contains("2k") || low.contains("1440") || low.contains("qhd") -> EnhanceResolution.K2
        low.contains("1080") || low.contains("full hd") || low.contains("fhd") -> EnhanceResolution.P1080
        low.contains("720") -> EnhanceResolution.P720
        else -> null
    }

    private fun buildDefaultShakeSpec(
        ctx: AssistantTimelineContext,
        needsRange: Boolean,
        needsParams: Boolean,
    ): AssistantActionSpec {
        val range = defaultEffectRange(ctx, fullClip = false)
        return AssistantActionSpec(
            kind = AssistantActionKind.SHAKE,
            title = "Kinetic Shake",
            summary = "68% strength • ${formatSec(range.first)}s–${formatSec(range.second)}s",
            shaderKey = "kinetic_shake",
            startMs = range.first,
            endMs = range.second,
            intensity = 0.68f,
            secondaryParam = 0.65f,
            needsTimeRangePrompt = needsRange,
            needsParamPrompt = needsParams,
        )
    }

    private fun formatSec(ms: Long): String = String.format(Locale.US, "%.1f", ms / 1000f)
}
