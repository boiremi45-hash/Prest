package com.example.domain.chateditor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * LUNA AI Brain powered by Gemini Free (`gemini-3.5-flash-lite`, with automatic fallback
 * to `gemini-3-flash` and `gemini-2.0-flash`) via user-supplied API key stored in
 * Keystore-backed [com.example.domain.enhancer.SecureTokenStore].
 *
 * Converts ANY natural language video-editing prompt (and follow-up refinements) into a
 * structured [EditRecipe] JSON without hardcoding a single style, and strictly honors negative
 * constraints like "no shake" or slow/sad pacing.
 */
object LunaChatAiBrain {

    const val MODEL_ID = "gemini-3.5-flash-lite"
    val MODEL_FALLBACK_ORDER = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3-flash",
        "gemini-2.0-flash",
    )

    internal fun endpointForModel(modelId: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"

    internal fun shouldStopTryingFallbacks(httpCode: Int): Boolean =
        httpCode == 401 || httpCode == 403

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    data class BrainResponse(
        val recipe: EditRecipe,
        val usedGemini: Boolean,
        val usedFallbackNotice: String? = null,
    )

    internal fun <T> executeWithModelFallback(
        models: List<String> = MODEL_FALLBACK_ORDER,
        attempt: (modelId: String) -> Pair<Int?, Result<T>>,
    ): Result<T> {
        var lastError: Throwable? = null
        for (modelId in models) {
            val (httpCode, res) = attempt(modelId)
            if (res.isSuccess) return res
            lastError = res.exceptionOrNull()
            if (httpCode != null && shouldStopTryingFallbacks(httpCode)) {
                break
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Gemini Error: All fallback models failed"))
    }

    suspend fun testConnection(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key is empty"))
        }
        val payload = """
            {
              "contents": [{"role":"user","parts":[{"text":"Reply with OK"}]}],
              "generationConfig": {"maxOutputTokens": 8, "temperature": 0.0}
            }
        """.trimIndent()

        executeWithModelFallback { modelId ->
            var code: Int? = null
            val res = runCatching {
                val req = Request.Builder()
                    .url(endpointForModel(modelId))
                    .header("x-goog-api-key", cleaned)
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    code = resp.code
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val errMsg = extractApiErrorMessage(body) ?: "HTTP ${resp.code}"
                        throw IllegalStateException("Gemini Error: $errMsg")
                    }
                    "Connected to Gemini ✅"
                }
            }
            code to res
        }
    }

    suspend fun generateRecipe(
        apiKey: String?,
        userPrompt: String,
        clips: List<AttachedClipInfo>,
        hasMusic: Boolean,
        previousRecipe: EditRecipe?,
        recentHistory: List<ChatMessage>,
    ): BrainResponse = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isEmpty()) {
            val local = interpretWithoutKeyOrFallback(
                userPrompt = userPrompt,
                previousRecipe = previousRecipe,
                clips = clips,
            )
            return@withContext BrainResponse(
                recipe = local,
                usedGemini = false,
                usedFallbackNotice = "No Gemini key connected — using smart local preset rules. Connect a free Gemini key in Settings for full AI planning.",
            )
        }

        val remoteResult = runCatching {
            callGeminiForRecipe(
                apiKey = trimmedKey,
                userPrompt = userPrompt,
                clips = clips,
                hasMusic = hasMusic,
                previousRecipe = previousRecipe,
                recentHistory = recentHistory,
            )
        }

        remoteResult.fold(
            onSuccess = { recipe ->
                BrainResponse(recipe = recipe, usedGemini = true)
            },
            onFailure = { err ->
                val local = interpretWithoutKeyOrFallback(
                    userPrompt = userPrompt,
                    previousRecipe = previousRecipe,
                    clips = clips,
                )
                BrainResponse(
                    recipe = local,
                    usedGemini = false,
                    usedFallbackNotice = "Gemini offline/error (${err.message?.take(64) ?: "unavailable"}) — used local recipe fallback.",
                )
            },
        )
    }

    private fun callGeminiForRecipe(
        apiKey: String,
        userPrompt: String,
        clips: List<AttachedClipInfo>,
        hasMusic: Boolean,
        previousRecipe: EditRecipe?,
        recentHistory: List<ChatMessage>,
    ): EditRecipe {
        val clipSummary = if (clips.isEmpty()) {
            "No clips attached yet (plan ready for user upload)."
        } else {
            val totalSec = clips.sumOf { it.durationMs } / 1000f
            "${clips.size} clip(s), total ${String.format(java.util.Locale.US, "%.1fs", totalSec)}: " +
                clips.take(5).joinToString(", ") { "${it.displayName} (${it.durationMs / 1000f}s)" }
        }

        val prevJson = previousRecipe?.let { r ->
            """
            ACTIVE_PREVIOUS_RECIPE (update ONLY what the user asked to change if this is a follow-up request; keep all other fields intact):
            {
              "style_name": ${jsonString(r.styleName)},
              "cut_duration": ${r.cutDurationSec},
              "effects": [${r.effects.joinToString(",") { jsonString(it) }}],
              "cc": ${jsonString(r.cc)},
              "shake_intensity": ${jsonString(r.shakeIntensity.name.lowercase())},
              "sync": ${jsonString(r.sync.name.lowercase())},
              "captions": ${jsonString(r.captions.name.lowercase())},
              "caption_text": ${jsonString(r.captionText)},
              "export": ${jsonString(r.exportQuality)}
            }
            """.trimIndent()
        }.orEmpty()

        val historySnippet = recentHistory
            .takeLast(6)
            .joinToString("\n") { msg ->
                val who = if (msg.role == ChatRole.USER) "User" else "LUNA"
                "$who: ${msg.text.take(180)}"
            }

        val systemInstruction = """
            You are LUNA AI, an expert mobile video & football highlight editing assistant.
            Convert ANY user request into ONE valid JSON object matching the exact schema below.
            Do NOT restrict edits to a single style — generate a tailored recipe matching the exact mood, pacing, player/subject vibe, and constraints requested.

            SCHEMA (return JSON object ONLY, no markdown fences):
            {
              "style_name": "string (descriptive name matching user prompt)",
              "cut_duration": number between 0.3 and 1.5 (seconds per cut),
              "effects": array from ["shake", "motion_blur", "speed_ramp", "zoom", "reverse", "glitch", "flash", "fade", "transitions"],
              "cc": "string (e.g. cinematic_warm, dark_moody, vibrant, clean, cold, golden_hour, neon_night, film_vintage, or any color mood)",
              "shake_intensity": "none" | "low" | "medium" | "hard",
              "sync": "beat_sync" | "smooth" | "none",
              "captions": "none" | "top_small" | "big_tiktok",
              "caption_text": "string (short title/player caption if captions != none, else empty string)",
              "export": "4K UHD" (or user requested resolution),
              "plan_notes": ["2-3 short English bullet notes explaining how this recipe achieves their style"]
            }

            STRICT RULES:
            1. NEVER invent "I don't know" — for any player (Messi, Neymar, Ronaldo, Mbappe, Yamal, Jude, etc.) or vibe ("aura", "sad", "clean", "rage", "retro"), choose cohesive settings.
            2. Strictly obey negative requests: "no shake" / "without shake" MUST produce "shake_intensity": "none" and omit "shake" from "effects". "No glitch" removes "glitch".
            3. Respect pacing mood: "sad"/"slow"/"emotional"/"chill" => slower cut_duration (1.0 - 1.5), "smooth" sync, gentle fade/cc; "velocity"/"hype"/"aura" => fast cuts (0.35 - 0.65), speed_ramp/zoom/beat_sync.
            4. If ACTIVE_PREVIOUS_RECIPE is present and the user gives a follow-up adjustment (e.g. "Make shake stronger", "Remove glitch", "Make CC darker", "Add reverse", "Bigger captions"), preserve all unchanged fields from ACTIVE_PREVIOUS_RECIPE and update only the requested parameters.
        """.trimIndent()

        val userTurn = """
            Clip info: $clipSummary
            Background music attached: $hasMusic
            Recent conversation:
            $historySnippet

            $prevJson

            Current user prompt: "$userPrompt"
        """.trimIndent()

        val bodyObj = JsonObject(
            mapOf(
                "system_instruction" to JsonObject(
                    mapOf("parts" to JsonArray(listOf(JsonObject(mapOf("text" to JsonPrimitive(systemInstruction))))))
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
                        "temperature" to JsonPrimitive(0.35),
                        "maxOutputTokens" to JsonPrimitive(512),
                        "responseMimeType" to JsonPrimitive("application/json"),
                    )
                ),
            )
        )

        val payloadStr = bodyObj.toString()
        val mediaType = "application/json; charset=utf-8".toMediaType()
        return executeWithModelFallback { modelId ->
            var code: Int? = null
            val res = runCatching {
                val req = Request.Builder()
                    .url(endpointForModel(modelId))
                    .header("x-goog-api-key", apiKey)
                    .post(payloadStr.toRequestBody(mediaType))
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    code = resp.code
                    val rawBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = extractApiErrorMessage(rawBody) ?: "HTTP ${resp.code}"
                        throw IllegalStateException(err)
                    }
                    val text = extractGeminiTextCandidate(rawBody)
                        ?: throw IllegalStateException("Empty Gemini response")
                    parseAndNormalizeRecipeJson(
                        rawJsonText = text,
                        userPrompt = userPrompt,
                        previousRecipe = previousRecipe,
                    )
                }
            }
            code to res
        }.getOrThrow()
    }

    /**
     * Parses Gemini's JSON text into an [EditRecipe] and applies deterministic safety/constraint
     * guards (e.g., guaranteeing "no shake" ALWAYS results in zero shake).
     */
    fun parseAndNormalizeRecipeJson(
        rawJsonText: String,
        userPrompt: String,
        previousRecipe: EditRecipe? = null,
    ): EditRecipe {
        val cleanedJson = extractJsonObject(rawJsonText)
        val obj = jsonCodec.parseToJsonElement(cleanedJson).jsonObject

        val styleName = obj["style_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: previousRecipe?.styleName
            ?: deriveStyleName(userPrompt)

        val cutDuration = (obj["cut_duration"] as? JsonPrimitive)?.floatOrNull
            ?: previousRecipe?.cutDurationSec
            ?: 0.75f

        val rawEffects = (obj["effects"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: previousRecipe?.effects
            ?: emptyList()

        val cc = obj["cc"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: previousRecipe?.cc
            ?: "clean"

        val shake = ShakeIntensity.fromRaw(
            obj["shake_intensity"]?.jsonPrimitive?.contentOrNull
                ?: previousRecipe?.shakeIntensity?.name?.lowercase(),
        )

        val sync = SyncMode.fromRaw(
            obj["sync"]?.jsonPrimitive?.contentOrNull
                ?: previousRecipe?.sync?.name?.lowercase(),
        )

        val captions = CaptionStyle.fromRaw(
            obj["captions"]?.jsonPrimitive?.contentOrNull
                ?: previousRecipe?.captions?.name?.lowercase(),
        )

        val captionText = obj["caption_text"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: previousRecipe?.captionText
            ?: ""

        val exportQuality = obj["export"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: previousRecipe?.exportQuality
            ?: "4K UHD"

        val notes = (obj["plan_notes"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        val base = EditRecipe(
            styleName = styleName,
            cutDurationSec = cutDuration,
            effects = rawEffects,
            cc = cc,
            shakeIntensity = shake,
            sync = sync,
            captions = captions,
            captionText = captionText,
            exportQuality = exportQuality,
            planNotes = notes,
        ).normalized()

        return enforcePromptConstraints(base, userPrompt)
    }

    /**
     * Local prompt-aware recipe engine used cleanly when no Gemini API key is configured
     * or when offline/rate-limited. Handles initial prompts, any player/style keywords,
     * AND single-field follow-up refinements ("make shake stronger", "remove glitch", "make CC darker").
     */
    fun interpretWithoutKeyOrFallback(
        userPrompt: String,
        previousRecipe: EditRecipe?,
        clips: List<AttachedClipInfo> = emptyList(),
    ): EditRecipe {
        val lower = userPrompt.lowercase()

        // Detect follow-up tweak against previous recipe
        if (previousRecipe != null && looksLikeFollowUpEdit(lower)) {
            return applyFollowUpTweaks(previousRecipe, userPrompt)
        }

        val isSadOrSlow = lower.containsAny("sad", "slow", "emotional", "calm", "chill", "melancholy", "soft")
        val isClean = lower.contains("clean") && !lower.containsAny("glitch", "hard shake", "rage")
        val wantsVelocity = lower.containsAny("velocity", "speed ramp", "speed_ramp", "speed edit", "ramps", "fast")
        val wantsShake = !lower.hasNo("shake") && lower.containsAny("shake", "charxx", "aura", "velocity", "hard")
        val wantsHardShake = !lower.hasNo("shake") && lower.containsAny("hard shake", "heavy shake", "strong shake", "rage")
        val wantsMotionBlur = !lower.hasNo("blur") && lower.containsAny("blur", "motion blur", "velocity", "aura", "charxx", "smooth")
        val wantsZoom = !lower.hasNo("zoom") && lower.containsAny("zoom", "punch", "aura", "velocity", "charxx", "hard zoom")
        val wantsGlitch = !lower.hasNo("glitch") && lower.containsAny("glitch", "aura", "cyber", "rgb", "tracking")
        val wantsReverse = !lower.hasNo("reverse") && lower.containsAny("reverse", "rewind", "bounce")
        val wantsFlash = !lower.hasNo("flash") && lower.containsAny("flash", "strobe", "hype", "aura")
        val wantsFade = lower.containsAny("fade", "sad", "soft", "emotional")
        val wantsTransitions = !lower.hasNo("transition")

        val cutDuration = when {
            isSadOrSlow -> 1.25f
            isClean -> 1.0f
            wantsVelocity && wantsHardShake -> 0.42f
            wantsVelocity || wantsGlitch -> 0.50f
            else -> 0.72f
        }

        val effects = buildList {
            if (wantsShake) add(EditRecipe.EFFECT_SHAKE)
            if (wantsMotionBlur) add(EditRecipe.EFFECT_MOTION_BLUR)
            if (wantsVelocity) add(EditRecipe.EFFECT_SPEED_RAMP)
            if (wantsZoom) add(EditRecipe.EFFECT_ZOOM)
            if (wantsReverse) add(EditRecipe.EFFECT_REVERSE)
            if (wantsGlitch) add(EditRecipe.EFFECT_GLITCH)
            if (wantsFlash) add(EditRecipe.EFFECT_FLASH)
            if (wantsFade) add(EditRecipe.EFFECT_FADE)
            if (wantsTransitions) add(EditRecipe.EFFECT_TRANSITIONS)
        }.distinct()

        val shakeLevel = when {
            lower.hasNo("shake") -> ShakeIntensity.NONE
            wantsHardShake -> ShakeIntensity.HARD
            wantsShake && (wantsVelocity || lower.contains("aura")) -> ShakeIntensity.MEDIUM
            wantsShake -> ShakeIntensity.LOW
            else -> ShakeIntensity.NONE
        }

        val cc = when {
            lower.containsAny("dark", "moody", "sad", "shadow") -> "dark_moody"
            lower.containsAny("golden", "sunset", "amber") -> "golden_hour"
            lower.containsAny("cold", "ice", "blue") -> "cold"
            lower.containsAny("neon", "cyber", "night", "aura") -> "neon_night"
            lower.containsAny("vintage", "retro", "film", "16mm") -> "film_vintage"
            lower.containsAny("vibrant", "colorful", "saturation", "pop") -> "vibrant"
            lower.containsAny("cinematic", "warm", "film", "charxx") -> "cinematic_warm"
            else -> "clean"
        }

        val sync = when {
            lower.containsAny("beat", "music", "sync", "rhythm", "velocity") -> SyncMode.BEAT_SYNC
            isSadOrSlow || isClean || lower.contains("smooth") -> SyncMode.SMOOTH
            else -> SyncMode.SMOOTH
        }

        val captionStyle = when {
            lower.hasNo("caption") || lower.hasNo("text") -> CaptionStyle.NONE
            lower.containsAny("tiktok", "big caption", "big text") -> CaptionStyle.BIG_TIKTOK
            lower.containsAny("caption", "title", "text") -> CaptionStyle.TOP_SMALL
            else -> CaptionStyle.NONE
        }
        val detectedPlayer = detectPlayerName(userPrompt)
        val captionText = if (captionStyle != CaptionStyle.NONE) {
            detectedPlayer ?: clips.firstOrNull()?.displayName?.substringBeforeLast('.') ?: "LUNA EDIT"
        } else {
            ""
        }

        val notes = buildList {
            if (isSadOrSlow) add("Slow emotional pacing with smooth fade flow")
            if (wantsVelocity) add("Dynamic speed ramp curves synced to cuts")
            if (shakeLevel == ShakeIntensity.NONE) add("Zero camera shake applied")
            else add("${shakeLevel.label} kinetic shake accent")
            if (clips.size == 1 && clips.first().durationMs > 3500L) {
                add("Auto-sliced into dynamic highlight cuts from single clip")
            }
        }

        return enforcePromptConstraints(
            EditRecipe(
                styleName = deriveStyleName(userPrompt),
                cutDurationSec = cutDuration,
                effects = effects,
                cc = cc,
                shakeIntensity = shakeLevel,
                sync = sync,
                captions = captionStyle,
                captionText = captionText,
                exportQuality = if (lower.contains("1080")) "1080p HD" else "4K UHD",
                planNotes = notes.take(3),
            ).normalized(),
            userPrompt = userPrompt,
        )
    }

    fun applyFollowUpTweaks(previous: EditRecipe, followUpPrompt: String): EditRecipe {
        val lower = followUpPrompt.lowercase()
        val updatedEffects = previous.effects.toMutableList()
        var shake = previous.shakeIntensity
        var cutDur = previous.cutDurationSec
        var cc = previous.cc
        var sync = previous.sync
        var captions = previous.captions
        var captionText = previous.captionText
        var exportQ = previous.exportQuality

        // 1. Shake modifications
        when {
            lower.hasNo("shake") || lower.contains("remove shake") -> {
                shake = ShakeIntensity.NONE
                updatedEffects.remove(EditRecipe.EFFECT_SHAKE)
            }
            lower.contains("shake") && lower.containsAny("stronger", "harder", "more", "increase", "max", "heavy") -> {
                shake = when (previous.shakeIntensity) {
                    ShakeIntensity.NONE -> ShakeIntensity.MEDIUM
                    ShakeIntensity.LOW -> ShakeIntensity.MEDIUM
                    ShakeIntensity.MEDIUM, ShakeIntensity.HARD -> ShakeIntensity.HARD
                }
                if (!updatedEffects.contains(EditRecipe.EFFECT_SHAKE)) updatedEffects += EditRecipe.EFFECT_SHAKE
            }
            lower.contains("shake") && lower.containsAny("less", "softer", "weaker", "subtle", "light", "low") -> {
                shake = ShakeIntensity.LOW
                if (!updatedEffects.contains(EditRecipe.EFFECT_SHAKE)) updatedEffects += EditRecipe.EFFECT_SHAKE
            }
            lower.contains("add shake") -> {
                shake = ShakeIntensity.MEDIUM
                if (!updatedEffects.contains(EditRecipe.EFFECT_SHAKE)) updatedEffects += EditRecipe.EFFECT_SHAKE
            }
        }

        // 2. Individual effects add/remove
        val toggleMap = mapOf(
            EditRecipe.EFFECT_GLITCH to listOf("glitch", "rgb"),
            EditRecipe.EFFECT_MOTION_BLUR to listOf("motion blur", "blur"),
            EditRecipe.EFFECT_SPEED_RAMP to listOf("speed ramp", "velocity", "speed"),
            EditRecipe.EFFECT_ZOOM to listOf("zoom"),
            EditRecipe.EFFECT_REVERSE to listOf("reverse", "rewind"),
            EditRecipe.EFFECT_FLASH to listOf("flash"),
            EditRecipe.EFFECT_FADE to listOf("fade"),
            EditRecipe.EFFECT_TRANSITIONS to listOf("transition"),
        )
        for ((token, keywords) in toggleMap) {
            if (keywords.any { lower.hasNo(it) || lower.contains("remove $it") || lower.contains("without $it") }) {
                updatedEffects.remove(token)
            } else if (keywords.any { lower.contains("add $it") || lower.contains("with $it") || lower.contains("more $it") }) {
                if (!updatedEffects.contains(token)) updatedEffects += token
            }
        }

        // 3. CC modifications
        if (lower.containsAny("cc", "color", "darker", "warmer", "colder", "brighter", "vibrant", "cinematic", "moody", "neon", "vintage")) {
            cc = when {
                lower.containsAny("darker", "dark", "moody") -> "dark_moody"
                lower.containsAny("warmer", "warm", "golden") -> "cinematic_warm"
                lower.containsAny("colder", "cold", "ice", "blue") -> "cold"
                lower.containsAny("vibrant", "brighter", "pop") -> "vibrant"
                lower.containsAny("neon", "cyber") -> "neon_night"
                lower.containsAny("vintage", "retro", "film") -> "film_vintage"
                lower.contains("clean") -> "clean"
                else -> cc
            }
        }

        // 4. Pacing modifications
        if (lower.containsAny("faster", "quicker", "shorter cut")) {
            cutDur = (cutDur - 0.25f).coerceIn(0.3f, 1.5f)
        } else if (lower.containsAny("slower", "longer cut", "slow down")) {
            cutDur = (cutDur + 0.30f).coerceIn(0.3f, 1.5f)
            sync = SyncMode.SMOOTH
        }
        if (lower.contains("beat sync") || lower.contains("sync to music")) {
            sync = SyncMode.BEAT_SYNC
        }

        // 5. Captions
        if (lower.hasNo("caption") || lower.contains("remove caption")) {
            captions = CaptionStyle.NONE
            captionText = ""
        } else if (lower.containsAny("bigger caption", "tiktok caption", "big text")) {
            captions = CaptionStyle.BIG_TIKTOK
            if (captionText.isBlank()) captionText = previous.styleName
        } else if (lower.containsAny("add caption", "top caption", "small caption")) {
            captions = CaptionStyle.TOP_SMALL
            if (captionText.isBlank()) captionText = previous.styleName
        }

        if (lower.contains("4k")) exportQ = "4K UHD"

        return enforcePromptConstraints(
            previous.copy(
                cutDurationSec = cutDur,
                effects = updatedEffects,
                cc = cc,
                shakeIntensity = shake,
                sync = sync,
                captions = captions,
                captionText = captionText,
                exportQuality = exportQ,
            ).normalized(),
            userPrompt = followUpPrompt,
        )
    }

    /**
     * Hard safety enforcement so critical user negatives & pacing rules are NEVER violated.
     */
    fun enforcePromptConstraints(recipe: EditRecipe, userPrompt: String): EditRecipe {
        val lower = userPrompt.lowercase()
        var current = recipe.normalized()

        if (lower.hasNo("shake") || lower.contains("zero shake")) {
            current = current.copy(
                shakeIntensity = ShakeIntensity.NONE,
                effects = current.effects.filterNot { it == EditRecipe.EFFECT_SHAKE },
            )
        }
        if (lower.hasNo("glitch")) {
            current = current.copy(effects = current.effects.filterNot { it == EditRecipe.EFFECT_GLITCH })
        }
        if (lower.hasNo("flash")) {
            current = current.copy(effects = current.effects.filterNot { it == EditRecipe.EFFECT_FLASH })
        }
        if (lower.hasNo("reverse")) {
            current = current.copy(effects = current.effects.filterNot { it == EditRecipe.EFFECT_REVERSE })
        }
        if (lower.hasNo("blur") && lower.hasNo("motion blur")) {
            current = current.copy(effects = current.effects.filterNot { it == EditRecipe.EFFECT_MOTION_BLUR })
        }
        if (lower.hasNo("caption") || lower.hasNo("text")) {
            current = current.copy(captions = CaptionStyle.NONE, captionText = "")
        }

        // Slow / sad prompt guard: do not keep hyper-fast 0.35s jump cuts if user asked for slow
        if (lower.containsAny("slow", "sad", "emotional") && !lower.containsAny("fast", "velocity", "hard cut")) {
            if (current.cutDurationSec < 0.9f) {
                current = current.copy(cutDurationSec = 1.15f)
            }
        }

        return current.normalized()
    }

    private fun looksLikeFollowUpEdit(lower: String): Boolean {
        return lower.startsWith("make ") ||
            lower.startsWith("remove ") ||
            lower.startsWith("add ") ||
            lower.startsWith("change ") ||
            lower.startsWith("more ") ||
            lower.startsWith("less ") ||
            lower.startsWith("no ") ||
            lower.startsWith("without ") ||
            lower.startsWith("slower") ||
            lower.startsWith("faster") ||
            lower.containsAny("stronger", "darker", "warmer", "colder", "remove glitch", "remove shake", "add reverse")
    }

    private fun deriveStyleName(prompt: String): String {
        val cleaned = prompt.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return "Custom LUNA Edit"
        val words = cleaned.split(' ').take(5)
        return words.joinToString(" ") { w ->
            w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }.trimEnd(',', '.', '!')
    }

    private fun detectPlayerName(prompt: String): String? {
        val known = listOf(
            "Neymar", "Messi", "Ronaldo", "Mbappe", "Yamal", "Vinicius", "Vini",
            "Bellingham", "Haaland", "Salah", "Pedri", "Modric", "De Bruyne",
            "Palmeiras", "Real Madrid", "Barcelona", "PSG", "Brazil", "Argentina",
        )
        return known.firstOrNull { prompt.contains(it, ignoreCase = true) }
    }

    private fun extractGeminiTextCandidate(responseJson: String): String? {
        return runCatching {
            val root = jsonCodec.parseToJsonElement(responseJson).jsonObject
            val candidates = root["candidates"]?.jsonArray ?: return@runCatching null
            val first = candidates.firstOrNull()?.jsonObject ?: return@runCatching null
            val content = first["content"]?.jsonObject ?: return@runCatching null
            val parts = content["parts"]?.jsonArray ?: return@runCatching null
            parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("\n")
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun extractApiErrorMessage(responseBody: String): String? {
        return runCatching {
            val root = jsonCodec.parseToJsonElement(responseBody).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    private fun extractJsonObject(raw: String): String {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        return if (start in 0..end) stripped.substring(start, end + 1) else stripped
    }

    private fun jsonString(value: String): String =
        JsonPrimitive(value).toString()

    private fun String.containsAny(vararg tokens: String): Boolean =
        tokens.any { this.contains(it) }

    private fun String.hasNo(term: String): Boolean =
        this.contains("no $term") ||
            this.contains("without $term") ||
            this.contains("zero $term") ||
            this.contains("0 $term") ||
            this.contains("remove $term") ||
            this.contains("disable $term")
}
