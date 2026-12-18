package com.example.domain.ai

import com.example.data.model.LunaEffectsCatalog
import com.example.domain.cc.XmlCcParser
import com.example.domain.video.CompositeLayerTemplate
import com.example.domain.video.DynamicEffectExtension
import com.example.domain.video.DynamicEffectMode
import com.example.domain.video.LunaDynamicEffectRegistry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Locale

@Serializable
data class AiPlannedEffectLayer(
    val shaderKey: String,
    val name: String,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val intensity: Float = 0.75f,
    val p1: Float = 0.5f,
    val p2: Float = 0.5f,
    val p3: Float = 0.5f,
    val p4: Float = 0.5f,
)

@Serializable
data class AiPlannedTransform(
    val zoomPercent: Float? = null,
    val posX: Float? = null,
    val posY: Float? = null,
    val rotateDeg: Float? = null,
)

data class AiXmlInterpretResult(
    val fileName: String,
    val presetName: String,
    val summary: String,
    val modelUsed: String,
    val fellBackToAutoFree: Boolean = false,
    val baseAmResult: XmlCcParser.AmXmlParseResult? = null,
    val ccAdjustments: Map<String, Float> = emptyMap(),
    val effectLayers: List<AiPlannedEffectLayer> = emptyList(),
    val speedMultiplier: Float? = null,
    val transform: AiPlannedTransform? = null,
    val newExtensions: List<DynamicEffectExtension> = emptyList(),
    val limitations: List<String> = emptyList(),
    val wasTruncated: Boolean = false,
) {
    fun hasAnyApplicableChanges(): Boolean =
        (baseAmResult?.hasAnyValidEdits == true) ||
            ccAdjustments.isNotEmpty() ||
            effectLayers.isNotEmpty() ||
            newExtensions.isNotEmpty() ||
            speedMultiplier != null ||
            transform != null
}

/**
 * Uses an OpenRouter free model (`openrouter/free` or any `:free` model) to read and interpret
 * Alight Motion / CapCut XML presets, map supported parameters onto LUNA's real engine, and
 * generate policy-safe runtime effect extensions (validated GLES 2.0 shaders or composite recipes)
 * for any XML effects that LUNA did not previously support.
 */
object AiXmlPresetInterpreter {

    const val MAX_XML_CHARS = 120_000
    private const val PROMPT_XML_SLICE = 42_000

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val ALLOWED_CC_KEYS = setOf(
        "exposure",
        "brightness",
        "contrast",
        "saturation",
        "hue_shift",
        "temperature",
        "tint",
        "highlights",
        "shadows",
        "whites",
        "blacks",
        "vibrance",
        "sharpen",
        "clarity",
        "brilliance",
        "fade",
        "vignette",
        "glow",
        "blur",
        "grain",
    )

    suspend fun interpretXml(
        fileName: String,
        rawXmlText: String,
        modelId: String,
        clipDurationMs: Long = 5_000L,
        existingExtensions: List<DynamicEffectExtension> = LunaDynamicEffectRegistry.extensions.value,
    ): Result<AiXmlInterpretResult> {
        val cleaned = rawXmlText.trimStart('\uFEFF').trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("The selected XML file is empty."))
        }
        val capped = cleaned.take(MAX_XML_CHARS)
        val localAm = runCatching {
            if (XmlCcParser.looksLikeAlightMotionXml(fileName, capped)) {
                XmlCcParser.parseAlightMotionDocument(fileName, capped)
            } else {
                null
            }
        }.getOrNull()

        val (xmlForPrompt, wasTruncated) = if (capped.length > PROMPT_XML_SLICE) {
            val head = capped.take(PROMPT_XML_SLICE - 3_500)
            val tail = capped.takeLast(3_000)
            "$head\n<!-- ... truncated ${capped.length - (PROMPT_XML_SLICE - 500)} chars ... -->\n$tail" to true
        } else {
            capped to (cleaned.length > MAX_XML_CHARS)
        }

        val systemPrompt = buildSystemPrompt(existingExtensions)
        val userPrompt = buildUserPrompt(
            fileName = fileName,
            xmlForPrompt = xmlForPrompt,
            clipDurationMs = clipDurationMs.coerceAtLeast(500L),
            localAm = localAm,
        )

        val completion = OpenRouterClient.chatCompletion(
            modelId = modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            expectJson = true,
            temperature = 0.2f,
            maxTokens = 2800,
        )
        return completion.mapCatching { resp ->
            parseModelJson(
                rawModelText = resp.content,
                fileName = fileName,
                modelUsed = resp.modelUsed,
                fellBackToAutoFree = resp.fellBackToAutoFree,
                clipDurationMs = clipDurationMs.coerceAtLeast(500L),
                baseAmResult = localAm,
                wasTruncated = wasTruncated,
            )
        }
    }

    internal fun buildSystemPrompt(existingExtensions: List<DynamicEffectExtension>): String {
        val builtInShaders = LunaEffectsCatalog.allEffects.joinToString(", ") { it.shaderKey }
        val installedList = if (existingExtensions.isEmpty()) {
            "none yet"
        } else {
            existingExtensions.joinToString(", ") { "${it.shaderKey()} (${it.name}; xml=${it.matchedXmlIds.joinToString("/")})" }
        }
        return """
You are LUNA's XML Preset Interpreter & Runtime Effect Engineer inside LUNA Video Studio (Android, Media3 OpenGL ES 2.0).
Your job: read an uploaded Alight Motion (.xml / .am) or CapCut XML preset, explain what it does clearly, map its effects to LUNA's real controls, AND whenever the XML uses an effect that LUNA does NOT natively support, create a safe LUNA Runtime Effect Extension so LUNA can render it immediately in both Preview and Export!

BUILT-IN LUNA CC PARAMETERS (use normalized offsets):
- exposure, brightness, contrast, temperature, tint, highlights, shadows, whites, blacks: -1.0 .. 1.0
- saturation, vibrance: -100.0 .. 100.0
- hue_shift: -180.0 .. 180.0
- vignette, glow, grain, fade, sharpen, clarity, brilliance: 0.0 .. 1.0
- blur: 0.0 .. 25.0

BUILT-IN LUNA SHADER KEYS (shaderKey values):
$builtInShaders

ALREADY INSTALLED RUNTIME EXTENSIONS:
$installedList

RULES FOR CREATING NEW EXTENSIONS (newExtensions):
- Only create a new extension if the XML contains a visual effect not already covered by a built-in shaderKey or CC parameter above.
- Two allowed modes:
  1. "COMPOSITE": Combine 1-3 built-in shaderKeys in "compositeLayers" (and optional "ccAdjustments").
  2. "CUSTOM_GLSL": Provide a GLSL ES 2.0 snippet in "glslBody" that runs inside LUNA's sandboxed fragment shader.
     Available variables: `vec2 uv`, `vec2 sUv`, `vec3 color`, `float alpha`, `float fxI` (0..1), `float uTimeSec`, `vec2 uTexelSize`, `float uP1`, `float uP2`, `float uP3`, `float uP4`.
     Available helpers: `vec4 sampleTex(vec2 p)`, `float hash12(vec2 p)`, `float noise2d(vec2 p)`, `mat2 rot2(float a)`.
     STRICT GLSL RULES:
     - Write ONLY statements that update `sUv`, `color`, or `alpha`. If you modify `sUv`, re-sample with `color = sampleTex(sUv).rgb;`.
     - NO `void main()`, NO `#version`/`#define`/`#include`, NO `uniform`/`varying`/`precision`, NO `gl_FragColor`, NO `while`, NO `do`, NO `discard`, NO `return`, NO `struct`.
     - Any `for` loop MUST use constant integer bounds <= 24 (e.g. `for (int i = 0; i < 6; i++)`).
     - Always supply a valid built-in `fallbackShaderKey` in case a GPU rejects the shader.
- Reference a newly proposed extension in `effectLayers` with `"shaderKey": "ext:<id>"`.
- If something is genuinely impossible without external assets (e.g. missing 3D .obj file, missing PNG overlay, AI face swap), list it in `limitations`.

RESPOND WITH EXACTLY ONE VALID JSON OBJECT (no markdown explanation outside JSON):
{
  "presetName": "Short descriptive name",
  "summary": "2-3 concise sentences explaining the visual look and motion of this XML preset.",
  "ccAdjustments": { "contrast": 0.15, "saturation": 20.0 },
  "effectLayers": [
    { "shaderKey": "wave_warp", "name": "Wave Warp", "startMs": 0, "endMs": 5000, "intensity": 0.7, "p1": 0.4, "p2": 0.5, "p3": 0.0, "p4": 0.4 }
  ],
  "speedMultiplier": null,
  "transform": null,
  "newExtensions": [
    {
      "id": "example_effect_id",
      "name": "Example Effect",
      "description": "What this extension adds to LUNA.",
      "matchedXmlIds": ["com.alightcreative.effects.example"],
      "mode": "CUSTOM_GLSL",
      "glslBody": "float v = sin(uv.y * 40.0 + uTimeSec * 4.0) * 0.01 * fxI; sUv.x += v; color = sampleTex(sUv).rgb;",
      "fallbackShaderKey": "wave_warp",
      "compositeLayers": [],
      "defaultIntensity": 0.75,
      "defaultP1": 0.5,
      "defaultP2": 0.5,
      "defaultP3": 0.5,
      "defaultP4": 0.5
    }
  ],
  "limitations": []
}
        """.trimIndent()
    }

    private fun buildUserPrompt(
        fileName: String,
        xmlForPrompt: String,
        clipDurationMs: Long,
        localAm: XmlCcParser.AmXmlParseResult?,
    ): String {
        val localNote = if (localAm != null) {
            val skipped = if (localAm.skippedEffects.isEmpty()) "none" else localAm.skippedEffects.joinToString(", ")
            "Local AM parser already extracted: ${localAm.effectCount} effect(s), ${localAm.keyframeCount} keyframe(s), duration=${localAm.durationMs}ms. Skipped/unsupported effects: [$skipped]."
        } else {
            "Local AM parser did not recognize this as a standard AM project."
        }
        return """
File: "$fileName"
Target clip duration on timeline: ${clipDurationMs}ms
$localNote

Interpret the XML below, create `newExtensions` for every unsupported visual effect (if any), and return the JSON object:
```xml
$xmlForPrompt
```
        """.trimIndent()
    }

    internal fun extractJsonObjectText(raw: String): String {
        var text = raw.trim()
        // Strip DeepSeek-R1 style <think>...</think> blocks if present
        text = text.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
        // Strip fenced code block if present
        val fenceMatch = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(text)
        if (fenceMatch != null) {
            val inside = fenceMatch.groupValues[1].trim()
            if (inside.startsWith("{")) text = inside
        }
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return text.substring(firstBrace, lastBrace + 1)
        }
        return text
    }

    internal fun parseModelJson(
        rawModelText: String,
        fileName: String,
        modelUsed: String,
        fellBackToAutoFree: Boolean = false,
        clipDurationMs: Long = 5_000L,
        baseAmResult: XmlCcParser.AmXmlParseResult? = null,
        wasTruncated: Boolean = false,
    ): AiXmlInterpretResult {
        val jsonText = extractJsonObjectText(rawModelText)
        val root = jsonCodec.parseToJsonElement(jsonText).jsonObject

        val presetName = root["presetName"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.take(60)?.ifBlank { null }
            ?: fileName.substringBeforeLast('.').ifBlank { "AI XML Preset" }
        val summary = root["summary"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.take(600)?.ifBlank { null }
            ?: "Interpreted $fileName and mapped its effects for LUNA."

        val ccMap = linkedMapOf<String, Float>()
        (root["ccAdjustments"] as? JsonObject)?.forEach { (k, v) ->
            val normKey = k.trim().lowercase(Locale.US)
            val num = v.jsonPrimitive.floatOrNull ?: return@forEach
            if (normKey in ALLOWED_CC_KEYS && num.isFinite()) {
                val clamped = when (normKey) {
                    "saturation", "vibrance" -> num.coerceIn(-100f, 100f)
                    "hue_shift" -> num.coerceIn(-180f, 180f)
                    "blur" -> num.coerceIn(0f, 25f)
                    "vignette", "glow", "grain", "fade", "sharpen", "clarity", "brilliance" -> num.coerceIn(0f, 1f)
                    else -> num.coerceIn(-1f, 1f)
                }
                if (kotlin.math.abs(clamped) > 0.001f) {
                    ccMap[normKey] = clamped
                }
            }
        }

        val builtInKeys = LunaEffectsCatalog.allEffects.map { it.shaderKey.lowercase(Locale.US) }.toSet()
        val rawExtensions = (root["newExtensions"] as? JsonArray).orEmpty().take(8)
        val parsedExtensions = rawExtensions.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawId = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (rawId.isBlank() && rawName.isBlank()) return@mapNotNull null
            val safeId = DynamicEffectExtension.sanitizeId(rawId.ifBlank { rawName })
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val matchedIds = (obj["matchedXmlIds"] as? JsonArray)?.mapNotNull {
                it.jsonPrimitive.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() }
            }.orEmpty().ifEmpty { listOf(rawName.ifBlank { safeId }) }

            val modeStr = obj["mode"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase(Locale.US)
            val mode = if (modeStr == "CUSTOM_GLSL") DynamicEffectMode.CUSTOM_GLSL else DynamicEffectMode.COMPOSITE
            val glslBody = obj["glslBody"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val fallbackRaw = obj["fallbackShaderKey"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.US).orEmpty()
            val fallbackKey = if (fallbackRaw in builtInKeys) fallbackRaw else "dreamland"

            val composites = (obj["compositeLayers"] as? JsonArray).orEmpty().take(4).mapNotNull { ce ->
                val co = ce as? JsonObject ?: return@mapNotNull null
                val sk = co["shaderKey"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.US).orEmpty()
                if (sk !in builtInKeys) return@mapNotNull null
                CompositeLayerTemplate(
                    shaderKey = sk,
                    name = co["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                    intensity = (co["intensity"]?.jsonPrimitive?.floatOrNull ?: 0.7f).coerceIn(0.05f, 1f),
                    p1 = (co["p1"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    p2 = (co["p2"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    p3 = (co["p3"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    p4 = (co["p4"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                )
            }

            val extCc = linkedMapOf<String, Float>()
            (obj["ccAdjustments"] as? JsonObject)?.forEach { (k, v) ->
                val nk = k.trim().lowercase(Locale.US)
                val fv = v.jsonPrimitive.floatOrNull ?: return@forEach
                if (nk in ALLOWED_CC_KEYS && fv.isFinite()) extCc[nk] = fv
            }

            LunaDynamicEffectRegistry.normalizeExtension(
                DynamicEffectExtension(
                    id = safeId,
                    name = rawName.ifBlank { safeId.replace('_', ' ') },
                    description = desc,
                    matchedXmlIds = matchedIds,
                    mode = mode,
                    glslBody = glslBody,
                    fallbackShaderKey = fallbackKey,
                    compositeLayers = composites,
                    ccAdjustments = extCc,
                    defaultIntensity = (obj["defaultIntensity"]?.jsonPrimitive?.floatOrNull ?: 0.75f).coerceIn(0.1f, 1f),
                    defaultP1 = (obj["defaultP1"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    defaultP2 = (obj["defaultP2"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    defaultP3 = (obj["defaultP3"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    defaultP4 = (obj["defaultP4"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                    createdByModel = modelUsed,
                )
            )
        }

        val proposedExtKeys = parsedExtensions.map { it.shaderKey().lowercase(Locale.US) }.toSet()
        val installedExtKeys = LunaDynamicEffectRegistry.extensions.value.map { it.shaderKey().lowercase(Locale.US) }.toSet()

        val layers = (root["effectLayers"] as? JsonArray).orEmpty().take(12).mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            var sk = obj["shaderKey"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.US).orEmpty()
            if (sk.isEmpty()) return@mapNotNull null
            if (!sk.startsWith(DynamicEffectExtension.EXT_PREFIX) && sk !in builtInKeys) {
                val asExt = "${DynamicEffectExtension.EXT_PREFIX}${DynamicEffectExtension.sanitizeId(sk)}"
                sk = if (asExt in proposedExtKeys || asExt in installedExtKeys) asExt else return@mapNotNull null
            } else if (sk.startsWith(DynamicEffectExtension.EXT_PREFIX)) {
                val sanitized = "${DynamicEffectExtension.EXT_PREFIX}${DynamicEffectExtension.sanitizeId(sk)}"
                if (sanitized !in proposedExtKeys && sanitized !in installedExtKeys) return@mapNotNull null
                sk = sanitized
            }
            val startMs = (obj["startMs"]?.jsonPrimitive?.longOrNull ?: 0L).coerceIn(0L, (clipDurationMs - 200L).coerceAtLeast(0L))
            val rawEnd = obj["endMs"]?.jsonPrimitive?.longOrNull ?: clipDurationMs
            val endMs = if (rawEnd <= startMs) clipDurationMs.coerceAtLeast(startMs + 300L) else rawEnd.coerceIn(startMs + 200L, maxOf(clipDurationMs, rawEnd).coerceAtMost(120_000L))
            val label = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.take(48)?.ifBlank { null }
                ?: LunaEffectsCatalog.byShaderKey(sk)?.name
                ?: parsedExtensions.firstOrNull { it.shaderKey().equals(sk, true) }?.name
                ?: sk.removePrefix(DynamicEffectExtension.EXT_PREFIX).replace('_', ' ')
            AiPlannedEffectLayer(
                shaderKey = sk,
                name = label,
                startMs = startMs,
                endMs = endMs,
                intensity = (obj["intensity"]?.jsonPrimitive?.floatOrNull ?: 0.75f).coerceIn(0.05f, 1f),
                p1 = (obj["p1"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                p2 = (obj["p2"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                p3 = (obj["p3"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
                p4 = (obj["p4"]?.jsonPrimitive?.floatOrNull ?: 0.5f).coerceIn(0f, 1f),
            )
        }.toMutableList()

        // Ensure every newly created extension is also applied if the model forgot to list it in effectLayers
        parsedExtensions.forEach { ext ->
            if (layers.none { it.shaderKey.equals(ext.shaderKey(), ignoreCase = true) }) {
                layers += AiPlannedEffectLayer(
                    shaderKey = ext.shaderKey(),
                    name = ext.name,
                    startMs = 0L,
                    endMs = clipDurationMs.coerceAtLeast(1_000L),
                    intensity = ext.defaultIntensity,
                    p1 = ext.defaultP1,
                    p2 = ext.defaultP2,
                    p3 = ext.defaultP3,
                    p4 = ext.defaultP4,
                )
            }
        }

        val speedMul = root["speedMultiplier"]?.jsonPrimitive?.floatOrNull
            ?.takeIf { it.isFinite() && it > 0.05f && kotlin.math.abs(it - 1.0f) > 0.02f }
            ?.coerceIn(0.1f, 4.0f)

        val transformObj = root["transform"] as? JsonObject
        val transform = transformObj?.let { t ->
            val z = t["zoomPercent"]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }?.coerceIn(100f, 320f)
            val px = t["posX"]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }?.coerceIn(-1f, 1f)
            val py = t["posY"]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }?.coerceIn(-1f, 1f)
            val rot = t["rotateDeg"]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }?.coerceIn(-360f, 360f)
            if (z != null || px != null || py != null || rot != null) {
                AiPlannedTransform(zoomPercent = z, posX = px, posY = py, rotateDeg = rot)
            } else null
        }

        val limitations = (root["limitations"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.contentOrNull?.trim()?.take(180)?.takeIf { s -> s.isNotEmpty() }
        }.orEmpty().take(8)

        return AiXmlInterpretResult(
            fileName = fileName,
            presetName = presetName,
            summary = summary,
            modelUsed = modelUsed,
            fellBackToAutoFree = fellBackToAutoFree,
            baseAmResult = baseAmResult,
            ccAdjustments = ccMap,
            effectLayers = layers,
            speedMultiplier = speedMul,
            transform = transform,
            newExtensions = parsedExtensions,
            limitations = limitations,
            wasTruncated = wasTruncated,
        )
    }
}
