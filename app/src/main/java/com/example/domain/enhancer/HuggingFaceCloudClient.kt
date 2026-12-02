package com.example.domain.enhancer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed class GradioPollStatus {
    data class Queued(val detail: String) : GradioPollStatus()
    data class Processing(val detail: String) : GradioPollStatus()
    data class Succeeded(val outputPathOrUrl: String, val rawJson: String = "") : GradioPollStatus()
    data class Failed(val reason: String, val isSleeping: Boolean = false) : GradioPollStatus()
}

data class GradioParamSpec(
    val name: String,
    val component: String,
    val hasDefault: Boolean,
    val defaultValueText: String?,
    val defaultBool: Boolean?,
    val defaultNumber: Double?,
    val isStringDefault: Boolean,
)

data class GradioEndpointPlan(
    val endpointName: String,
    val params: List<GradioParamSpec>,
)

data class CloudFramesEnhanceResult(
    val enhancedFrames: List<ExtractedCloudFrame>,
    val modelUsed: String,
    val usedFaceSpace: Boolean,
)

object GradioApiMathAndParser {

    private val parserJson = Json { ignoreUnknownKeys = true }

    fun computeTransferPercent(transferredBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0L) return 0
        return ((transferredBytes.coerceAtLeast(0L) * 100.0) / totalBytes.toDouble())
            .toInt()
            .coerceIn(0, 100)
    }

    fun formatCloudError(rawMessage: String?): String {
        val cleaned = rawMessage?.trim().orEmpty().ifBlank { "Unknown Hugging Face error" }
        return if (cleaned.startsWith("Cloud Error:", ignoreCase = true)) {
            cleaned
        } else {
            "Cloud Error: $cleaned"
        }
    }

    fun isSleepingResponse(httpCode: Int, responseBody: String): Boolean {
        if (httpCode == 503) return true
        val lower = responseBody.lowercase(Locale.US)
        return lower.contains("space is sleeping") ||
            lower.contains("space is paused") ||
            lower.contains("waking up") ||
            (lower.contains("building") && lower.contains("space")) ||
            (lower.contains("restarting") && lower.contains("space")) ||
            (lower.contains("<html") && lower.contains("huggingface") && lower.contains("starting"))
    }

    fun parseHubSpaceStage(hubApiJson: String): String {
        if (hubApiJson.isBlank()) return "UNKNOWN"
        return runCatching {
            val root = parserJson.parseToJsonElement(hubApiJson) as? JsonObject ?: return "UNKNOWN"
            val runtime = root["runtime"] as? JsonObject
            val stage = (runtime?.get("stage") as? JsonPrimitive)?.contentOrNull
                ?: (root["stage"] as? JsonPrimitive)?.contentOrNull
                ?: "UNKNOWN"
            stage.trim().uppercase(Locale.US)
        }.getOrElse { "UNKNOWN" }
    }

    fun extractSpaceSlug(spaceSlugOrUrl: String): String? {
        val trimmed = spaceSlugOrUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("http", ignoreCase = true) && trimmed.contains('/')) {
            return trimmed
        }
        return runCatching {
            val uri = java.net.URI(trimmed)
            val segments = uri.path.trim('/').split('/').filter { it.isNotBlank() }
            if (segments.size >= 3 && segments[0] == "spaces") {
                "${segments[1]}/${segments[2]}"
            } else if (segments.size >= 2) {
                "${segments[0]}/${segments[1]}"
            } else null
        }.getOrNull()
    }

    fun parseGradioEndpointPlan(infoJson: String): GradioEndpointPlan? {
        if (infoJson.isBlank()) return null
        val root = runCatching { parserJson.parseToJsonElement(infoJson) as? JsonObject }.getOrNull()
            ?: return null
        val named = root["named_endpoints"] as? JsonObject ?: return null
        if (named.isEmpty()) return null

        val preferredKeys = listOf("/predict", "predict", "/inference", "inference", "/infer", "infer", "/upscale", "upscale", "/run", "run")
        val chosenKey = preferredKeys.firstOrNull { named.containsKey(it) }
            ?: named.keys.firstOrNull()
            ?: return null
        val epObj = named[chosenKey] as? JsonObject ?: return null
        val paramsArr = epObj["parameters"] as? JsonArray ?: JsonArray(emptyList())

        val specs = paramsArr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = (obj["parameter_name"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["label"] as? JsonPrimitive)?.contentOrNull
                ?: ""
            val component = (obj["component"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val hasDefault = (obj["parameter_has_default"] as? JsonPrimitive)?.booleanOrNull == true
            val defEl = obj["parameter_default"]
            val defPrim = defEl as? JsonPrimitive
            GradioParamSpec(
                name = name,
                component = component,
                hasDefault = hasDefault,
                defaultValueText = defPrim?.contentOrNull,
                defaultBool = defPrim?.booleanOrNull,
                defaultNumber = defPrim?.doubleOrNull,
                isStringDefault = defPrim?.isString == true,
            )
        }
        return GradioEndpointPlan(
            endpointName = chosenKey.removePrefix("/").ifBlank { "predict" },
            params = specs,
        )
    }

    /**
     * Parses Gradio /gradio_api/call/<endpoint>/<event_id> SSE stream payload into
     * structured QUEUED / PROCESSING / SUCCEEDED / FAILED states.
     */
    fun parseSseResponse(rawSse: String): GradioPollStatus {
        val trimmed = rawSse.trim()
        if (trimmed.isEmpty()) {
            return GradioPollStatus.Queued("Waiting in Hugging Face queue...")
        }
        if (isSleepingResponse(200, trimmed)) {
            return GradioPollStatus.Failed("Space is sleeping", isSleeping = true)
        }

        var lastEvent = ""
        var lastData = ""
        val lines = trimmed.lines()
        for (line in lines) {
            when {
                line.startsWith("event:") -> lastEvent = line.removePrefix("event:").trim().lowercase(Locale.US)
                line.startsWith("data:") -> lastData = line.removePrefix("data:").trim()
            }
        }

        if (lastEvent == "error") {
            val message = extractErrorMessage(lastData).ifBlank { "Hugging Face Space returned an error" }
            return GradioPollStatus.Failed(message, isSleeping = isSleepingResponse(500, message))
        }

        if (lastEvent == "complete" && lastData.isNotBlank()) {
            val extractedUrl = extractFirstFileOrUrl(lastData)
            return if (!extractedUrl.isNullOrBlank()) {
                GradioPollStatus.Succeeded(extractedUrl, lastData)
            } else {
                GradioPollStatus.Failed("Cloud Space returned no output image")
            }
        }

        if (lastEvent == "generating" || lastEvent == "process_starts" || lastEvent == "heartbeat") {
            return GradioPollStatus.Processing("Processing frame on Hugging Face GPU...")
        }

        if (lastData.isNotBlank() && lastData != "null") {
            val maybeObj = runCatching { parserJson.parseToJsonElement(lastData) as? JsonObject }.getOrNull()
            if (maybeObj != null) {
                val msg = (maybeObj["msg"] as? JsonPrimitive)?.contentOrNull?.lowercase(Locale.US).orEmpty()
                if (msg == "process_completed") {
                    val successFlag = (maybeObj["success"] as? JsonPrimitive)?.booleanOrNull
                    val outObj = maybeObj["output"] as? JsonObject
                    if (successFlag == false) {
                        val err = (outObj?.get("error") as? JsonPrimitive)?.contentOrNull
                            ?: "Hugging Face processing error"
                        return GradioPollStatus.Failed(err)
                    }
                    val outDataEl = outObj?.get("data")
                    val url = extractFromJsonElement(outDataEl)
                    if (!url.isNullOrBlank()) {
                        return GradioPollStatus.Succeeded(url, outDataEl?.toString().orEmpty())
                    }
                    return GradioPollStatus.Failed("Cloud Space finished without downloadable image")
                }
                if (msg == "estimation" || msg == "queue_full") {
                    val rank = (maybeObj["rank"] as? JsonPrimitive)?.intOrNull ?: -1
                    val detail = if (rank >= 0) "Queued (position ${rank + 1})" else "Queued on Hugging Face"
                    return GradioPollStatus.Queued(detail)
                }
                if (msg == "process_starts" || msg == "process_generating") {
                    return GradioPollStatus.Processing("Processing on Hugging Face Space...")
                }
            }
        }

        return if (lastEvent.contains("process")) {
            GradioPollStatus.Processing("Processing on Hugging Face...")
        } else {
            GradioPollStatus.Queued("Queued on Hugging Face Space...")
        }
    }

    private fun extractErrorMessage(raw: String): String {
        if (raw.isBlank() || raw == "null") return ""
        return runCatching {
            val obj = parserJson.parseToJsonElement(raw) as? JsonObject ?: return@runCatching raw.trim('"')
            val msg = (obj["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                .ifBlank { (obj["detail"] as? JsonPrimitive)?.contentOrNull.orEmpty() }
                .ifBlank { (obj["error"] as? JsonPrimitive)?.contentOrNull.orEmpty() }
            msg
        }.getOrElse { raw.trim('"') }
    }

    internal fun extractFirstFileOrUrl(jsonText: String): String? {
        if (jsonText.isBlank()) return null
        val element = runCatching { parserJson.parseToJsonElement(jsonText) }.getOrNull() ?: return null
        return extractFromJsonElement(element)
    }

    private fun extractFromJsonElement(element: JsonElement?): String? {
        return when (element) {
            is JsonPrimitive -> {
                if (!element.isString) return null
                element.content.trim().takeIf {
                    it.startsWith("https://", ignoreCase = true) ||
                        it.startsWith("data:image/", ignoreCase = true) ||
                        it.startsWith("/") ||
                        it.contains(".png", ignoreCase = true) ||
                        it.contains(".jpg", ignoreCase = true) ||
                        it.contains(".jpeg", ignoreCase = true) ||
                        it.contains(".webp", ignoreCase = true) ||
                        it.contains(".mp4", ignoreCase = true)
                }
            }
            is JsonObject -> {
                val urlStr = (element["url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                if (urlStr != null) return urlStr
                val pathStr = (element["path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                if (pathStr != null) return pathStr
                extractFromJsonElement(element["image"])
                    ?: extractFromJsonElement(element["video"])
                    ?: extractFromJsonElement(element["value"])
            }
            is JsonArray -> {
                for (child in element) {
                    val found = extractFromJsonElement(child)
                    if (!found.isNullOrBlank()) return found
                }
                null
            }
            null, is JsonNull -> null
        }
    }
}

class HuggingFaceCloudClient(private val context: Context) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .build()

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Verifies the user's Hugging Face token against /api/whoami-v2 and probes the configured Space.
     * Never logs or exposes the token.
     */
    suspend fun testConnection(spaceId: String, rawToken: String): Result<String> {
        val token = rawToken.trim()
        if (token.isEmpty()) {
            return Result.failure(IllegalStateException("Add Hugging Face Token to unlock Cloud AI"))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IOException("No active internet connection"))
        }
        val spaceUrl = huggingface_config.resolveSpaceBaseUrl(spaceId).getOrElse {
            return Result.failure(it)
        }

        return runCatching {
            val whoAmIReq = Request.Builder()
                .url("${huggingface_config.HF_API_BASE_URL}/api/whoami-v2")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val username = client.newCall(whoAmIReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    throw IllegalStateException("Token rejected by Hugging Face (HTTP ${resp.code}). Check token permissions.")
                }
                if (!resp.isSuccessful) {
                    throw IOException("Hugging Face auth check failed (HTTP ${resp.code})")
                }
                val obj = runCatching { JSONObject(body) }.getOrNull()
                obj?.optString("name")?.takeIf { it.isNotBlank() } ?: "Authenticated"
            }

            val hubStage = fetchHubRuntimeStage(spaceId, token)
            val spaceProbeReq = Request.Builder()
                .url("$spaceUrl/gradio_api/info")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val spaceState = client.newCall(spaceProbeReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                when {
                    hubStage == "SLEEPING" || GradioApiMathAndParser.isSleepingResponse(resp.code, body) ->
                        "Space is sleeping (will auto-wake on run)"
                    resp.isSuccessful && (hubStage == "RUNNING" || hubStage == "UNKNOWN") -> "Space ready"
                    hubStage != "UNKNOWN" -> "Space status: $hubStage"
                    else -> "Space status HTTP ${resp.code}"
                }
            }
            "Connected as $username • $spaceState"
        }
    }

    /**
     * Frame-by-frame Hugging Face Cloud enhancement:
     * 1. Wakes up target Space up to 120s (polls every 5s, live 1s countdown "Waking up Space... Xs / 120s"),
     *    never uploading until Space runtime == RUNNING.
     * 2. Sends extracted JPG frames ONE BY ONE via /gradio_api/upload + /gradio_api/call/predict.
     * 3. Automatically tries 2nd fallback Space (qingyunyang/Real-ESRGAN) before reporting Cloud Error
     *    & letting caller fall back to On-Device.
     */
    suspend fun runCloudFramesEnhancement(
        inputFrames: List<ExtractedCloudFrame>,
        appSettings: EnhancerAppSettings,
        enhanceSettings: EnhanceSettings,
        token: String,
        outputDir: File,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<CloudFramesEnhanceResult> {
        if (inputFrames.isEmpty()) {
            return Result.failure(IllegalStateException(GradioApiMathAndParser.formatCloudError("No frames extracted")))
        }
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("Add Hugging Face Token to unlock Cloud AI"))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IOException(GradioApiMathAndParser.formatCloudError("No internet connection")))
        }

        val primarySpaceSlug = when (appSettings.cloudModel) {
            CloudModelChoice.AUTO -> appSettings.spaceId.ifBlank { huggingface_config.SPACE_ID }
            CloudModelChoice.REAL_ESRGAN_4X -> huggingface_config.MODEL_UPSCALE
            CloudModelChoice.GFPGAN -> huggingface_config.MODEL_FACE
        }

        val candidateSpaces = buildList {
            add(primarySpaceSlug)
            if (!primarySpaceSlug.equals(huggingface_config.FALLBACK_UPSCALE_SPACE, ignoreCase = true) &&
                appSettings.cloudModel != CloudModelChoice.GFPGAN
            ) {
                add(huggingface_config.FALLBACK_UPSCALE_SPACE)
            }
        }

        var lastExactError: String? = null
        val scaleFactor = enhanceSettings.resolution.realEsrganScale

        for ((spaceIdx, spaceSlug) in candidateSpaces.withIndex()) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))

            if (spaceIdx > 0) {
                onStatus(
                    EnhanceQueueStatus.WAKING_SPACE,
                    0,
                    "${lastExactError ?: "Primary Space failed"} — trying fallback Space $spaceSlug...",
                )
            }

            val spaceDir = File(outputDir, "space_$spaceIdx").apply { mkdirs() }
            val attemptResult = runSpaceOverFrames(
                spaceSlug = spaceSlug,
                inputFrames = inputFrames,
                scaleFactor = scaleFactor,
                faceRecovery = enhanceSettings.faceRecovery,
                token = token,
                destDir = spaceDir,
                isCancelled = isCancelled,
                onStatus = onStatus,
            )

            if (attemptResult.isSuccess) {
                var enhancedFrames = attemptResult.getOrThrow()
                var usedFace = false
                val modelsUsed = mutableListOf(spaceSlug)

                // Optional Face Recovery pass via GFPGAN Space when enabled
                if (enhanceSettings.faceRecovery &&
                    !spaceSlug.equals(huggingface_config.MODEL_FACE, ignoreCase = true)
                ) {
                    val faceDir = File(outputDir, "gfpgan").apply { mkdirs() }
                    val faceAttempt = runSpaceOverFrames(
                        spaceSlug = huggingface_config.MODEL_FACE,
                        inputFrames = enhancedFrames,
                        scaleFactor = 2,
                        faceRecovery = true,
                        token = token,
                        destDir = faceDir,
                        isCancelled = isCancelled,
                        onStatus = { st, pct, detail ->
                            val mapped = if (st == EnhanceQueueStatus.PROCESSING_CLOUD) {
                                EnhanceQueueStatus.FACE_RECOVERY
                            } else st
                            onStatus(mapped, pct, "GFPGAN: $detail")
                        },
                    )
                    if (faceAttempt.isSuccess && faceAttempt.getOrThrow().size == enhancedFrames.size) {
                        enhancedFrames = faceAttempt.getOrThrow()
                        usedFace = true
                        modelsUsed.add(huggingface_config.MODEL_FACE)
                    }
                }

                return Result.success(
                    CloudFramesEnhanceResult(
                        enhancedFrames = enhancedFrames,
                        modelUsed = modelsUsed.joinToString(" + "),
                        usedFaceSpace = usedFace,
                    )
                )
            }

            val rawReason = attemptResult.exceptionOrNull()?.message ?: "Space $spaceSlug failed"
            lastExactError = GradioApiMathAndParser.formatCloudError(rawReason)
        }

        // Optional Hugging Face Inference API image upscaling backup if both Spaces failed
        val hfInfDir = File(outputDir, "hf_inference").apply { mkdirs() }
        val inferenceAttempt = runHuggingFaceInferenceBackup(
            inputFrames = inputFrames,
            token = token,
            destDir = hfInfDir,
            isCancelled = isCancelled,
            onStatus = onStatus,
        )
        if (inferenceAttempt.isSuccess) {
            return Result.success(
                CloudFramesEnhanceResult(
                    enhancedFrames = inferenceAttempt.getOrThrow(),
                    modelUsed = "Hugging Face Inference SR",
                    usedFaceSpace = false,
                )
            )
        }

        val finalError = lastExactError
            ?: GradioApiMathAndParser.formatCloudError(
                inferenceAttempt.exceptionOrNull()?.message ?: "All Hugging Face Spaces failed"
            )
        return Result.failure(IllegalStateException(finalError))
    }

    private suspend fun runSpaceOverFrames(
        spaceSlug: String,
        inputFrames: List<ExtractedCloudFrame>,
        scaleFactor: Int,
        faceRecovery: Boolean,
        token: String,
        destDir: File,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<List<ExtractedCloudFrame>> {
        val spaceBaseUrl = huggingface_config.resolveSpaceBaseUrl(spaceSlug).getOrElse {
            return Result.failure(IllegalStateException(GradioApiMathAndParser.formatCloudError(it.message)))
        }

        // 1. Mandatory Wake-up Phase: poll every 5s up to 120s until Space runtime == RUNNING
        val endpointPlan = wakeAndAwaitSpaceRunning(
            spaceSlug = spaceSlug,
            spaceBaseUrl = spaceBaseUrl,
            token = token,
            isCancelled = isCancelled,
            onStatus = onStatus,
        ).getOrElse {
            return Result.failure(IllegalStateException(GradioApiMathAndParser.formatCloudError(it.message)))
        }

        // 2. Process JPG frames ONE BY ONE
        val total = inputFrames.size
        val outputFrames = mutableListOf<ExtractedCloudFrame>()

        for ((idx, frame) in inputFrames.withIndex()) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
            val frameNum = idx + 1
            val outFile = File(destDir, String.format(Locale.US, "enh_%04d.png", frameNum))

            val singleRes = enhanceSingleImageFrame(
                spaceBaseUrl = spaceBaseUrl,
                endpointPlan = endpointPlan,
                frameFile = frame.file,
                destFile = outFile,
                scaleFactor = scaleFactor,
                faceRecovery = faceRecovery,
                token = token,
                frameIndex = frameNum,
                totalFrames = total,
                isCancelled = isCancelled,
                onStatus = onStatus,
            )

            if (singleRes.isFailure) {
                val errMsg = singleRes.exceptionOrNull()?.message ?: "Frame $frameNum enhancement failed"
                return Result.failure(IllegalStateException(GradioApiMathAndParser.formatCloudError(errMsg)))
            }

            outputFrames.add(
                ExtractedCloudFrame(
                    index = frame.index,
                    timestampMs = frame.timestampMs,
                    file = singleRes.getOrThrow(),
                )
            )
        }

        return Result.success(outputFrames)
    }

    /**
     * Wakes the Hugging Face Space and polls runtime status every 5s up to 120s.
     * Emits real 1s countdown status "Waking up Space... Xs / 120s".
     * Only returns Success when Space runtime == RUNNING and /gradio_api/info responds cleanly.
     */
    private suspend fun wakeAndAwaitSpaceRunning(
        spaceSlug: String,
        spaceBaseUrl: String,
        token: String,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<GradioEndpointPlan?> {
        // Emit immediate 0s countdown, then trigger Hugging Face container wake-up
        onStatus(
            EnhanceQueueStatus.WAKING_SPACE,
            0,
            "Waking up Space... 0s / 120s",
        )
        triggerSpaceWakeVisit(spaceBaseUrl, token)

        val startMs = System.currentTimeMillis()
        var lastStage = "UNKNOWN"
        var lastProbeMs = -huggingface_config.WAKE_POLL_INTERVAL_MS

        while (true) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
            val elapsedMs = System.currentTimeMillis() - startMs
            val elapsedSec = (elapsedMs / 1000L).toInt().coerceIn(0, 120)

            if (elapsedMs >= lastProbeMs + huggingface_config.WAKE_POLL_INTERVAL_MS) {
                lastProbeMs = elapsedMs

                val hubStage = fetchHubRuntimeStage(spaceSlug, token)
                if (hubStage != "UNKNOWN") lastStage = hubStage

                if (hubStage == "RUNTIME_ERROR" || hubStage == "BUILD_ERROR" || hubStage == "CONFIG_ERROR") {
                    return Result.failure(
                        IllegalStateException("Space $spaceSlug reported $hubStage on Hugging Face")
                    )
                }

                val infoProbe = fetchGradioInfoIfReady(spaceBaseUrl, token)
                val gradioReady = infoProbe.isSuccess
                val runtimeRunning = (hubStage == "RUNNING" || hubStage == "UNKNOWN")

                if (gradioReady && runtimeRunning) {
                    val infoJson = infoProbe.getOrNull().orEmpty()
                    val plan = GradioApiMathAndParser.parseGradioEndpointPlan(infoJson)
                    return Result.success(plan)
                }

                // Re-ping wake endpoint gently if Space is still sleeping/paused
                if (hubStage == "SLEEPING" || hubStage == "PAUSED") {
                    triggerSpaceWakeVisit(spaceBaseUrl, token)
                }
            }

            if (elapsedMs >= huggingface_config.WAKE_MAX_WAIT_MS) {
                return Result.failure(
                    IllegalStateException(
                        "Space $spaceSlug stayed in state $lastStage after 120s wake timeout"
                    )
                )
            }

            onStatus(
                EnhanceQueueStatus.WAKING_SPACE,
                0,
                "Waking up Space... ${elapsedSec}s / 120s",
            )
            delayCancellable(1_000L, isCancelled)
        }
    }

    private fun triggerSpaceWakeVisit(spaceBaseUrl: String, token: String) {
        runCatching {
            val req = Request.Builder()
                .url("$spaceBaseUrl/")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().close()
        }
    }

    private fun fetchHubRuntimeStage(spaceSlugOrUrl: String, token: String): String {
        val slug = GradioApiMathAndParser.extractSpaceSlug(spaceSlugOrUrl) ?: return "UNKNOWN"
        return runCatching {
            val req = Request.Builder()
                .url("${huggingface_config.HF_API_BASE_URL}/api/spaces/$slug")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching "UNKNOWN"
                val body = resp.body?.string().orEmpty()
                GradioApiMathAndParser.parseHubSpaceStage(body)
            }
        }.getOrElse { "UNKNOWN" }
    }

    private fun fetchGradioInfoIfReady(spaceBaseUrl: String, token: String): Result<String> {
        val infoUrls = listOf("$spaceBaseUrl/gradio_api/info", "$spaceBaseUrl/info")
        for (url in infoUrls) {
            val outcome = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (GradioApiMathAndParser.isSleepingResponse(resp.code, body)) {
                        throw SpaceSleepingException("Space is sleeping")
                    }
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code}")
                    }
                    if (!body.trimStart().startsWith("{")) {
                        throw IOException("Non-JSON response while waking")
                    }
                    body
                }
            }
            if (outcome.isSuccess) return outcome
        }
        return Result.failure(IOException("Gradio API not ready yet"))
    }

    private suspend fun enhanceSingleImageFrame(
        spaceBaseUrl: String,
        endpointPlan: GradioEndpointPlan?,
        frameFile: File,
        destFile: File,
        scaleFactor: Int,
        faceRecovery: Boolean,
        token: String,
        frameIndex: Int,
        totalFrames: Int,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<File> {
        val baseFramePct = (((frameIndex - 1).toFloat() / totalFrames.coerceAtLeast(1).toFloat()) * 80f).toInt()
        val spanFramePct = (80f / totalFrames.coerceAtLeast(1).toFloat()).coerceAtLeast(1f)

        // Step A: Upload single JPG frame
        onStatus(
            EnhanceQueueStatus.UPLOADING,
            baseFramePct.coerceIn(1, 82),
            "Uploading frame $frameIndex / $totalFrames...",
        )
        val uploadedPath = runCatching {
            uploadMultipartFile(
                spaceBaseUrl = spaceBaseUrl,
                token = token,
                file = frameFile,
                mimeType = "image/jpeg",
            ) { upPct ->
                val overall = (baseFramePct + (upPct / 100f) * (spanFramePct * 0.25f)).toInt()
                onStatus(
                    EnhanceQueueStatus.UPLOADING,
                    overall.coerceIn(1, 82),
                    "Frame $frameIndex / $totalFrames: Uploading $upPct%",
                )
            }
        }.getOrElse { err ->
            return Result.failure(err)
        }

        // Step B: Submit /gradio_api/call/predict (or detected endpoint)
        val (endpointName, eventId) = runCatching {
            submitGradioImageCall(
                spaceBaseUrl = spaceBaseUrl,
                token = token,
                uploadedServerPath = uploadedPath,
                fileName = frameFile.name,
                endpointPlan = endpointPlan,
                scaleFactor = scaleFactor,
                faceRecovery = faceRecovery,
            )
        }.getOrElse { err ->
            return Result.failure(err)
        }

        // Step C: Poll event stream until SUCCEEDED or FAILED
        val pollStartMs = System.currentTimeMillis()
        var resolvedOutputRef: String? = null
        while (resolvedOutputRef == null) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
            if (System.currentTimeMillis() - pollStartMs > huggingface_config.MAX_QUEUE_WAIT_MS) {
                return Result.failure(IOException("Hugging Face Space timed out on frame $frameIndex / $totalFrames"))
            }

            val pollResult = pollOnce(spaceBaseUrl, token, endpointName, eventId)
            when (pollResult) {
                is GradioPollStatus.Queued -> {
                    onStatus(
                        EnhanceQueueStatus.QUEUED_CLOUD,
                        (baseFramePct + (spanFramePct * 0.35f)).toInt().coerceIn(1, 84),
                        "Frame $frameIndex / $totalFrames: ${pollResult.detail}",
                    )
                }
                is GradioPollStatus.Processing -> {
                    onStatus(
                        EnhanceQueueStatus.PROCESSING_CLOUD,
                        (baseFramePct + (spanFramePct * 0.6f)).toInt().coerceIn(1, 84),
                        "Frame $frameIndex / $totalFrames: Upscaling on GPU...",
                    )
                }
                is GradioPollStatus.Succeeded -> {
                    resolvedOutputRef = pollResult.outputPathOrUrl
                    break
                }
                is GradioPollStatus.Failed -> {
                    return Result.failure(IllegalStateException(pollResult.reason))
                }
            }
            delayCancellable(huggingface_config.POLL_INTERVAL_MS, isCancelled)
        }

        val rawOutput = resolvedOutputRef
            ?: return Result.failure(IllegalStateException("No enhanced image returned for frame $frameIndex"))

        // Step D: Save enhanced image (supports inline data:image/...;base64 or HTTPS URL)
        onStatus(
            EnhanceQueueStatus.DOWNLOADING,
            (baseFramePct + (spanFramePct * 0.85f)).toInt().coerceIn(1, 85),
            "Frame $frameIndex / $totalFrames: Downloading...",
        )
        if (rawOutput.startsWith("data:image/", ignoreCase = true)) {
            return decodeBase64DataImage(rawOutput, destFile)
        }
        val downloadUrl = resolveGradioOutputUrl(spaceBaseUrl, rawOutput)
        return downloadWithProgress(downloadUrl, token, destFile, isCancelled) { dlPct ->
            val overall = (baseFramePct + spanFramePct * (0.8f + (dlPct / 100f) * 0.2f)).toInt()
            onStatus(
                EnhanceQueueStatus.DOWNLOADING,
                overall.coerceIn(1, 85),
                "Frame $frameIndex / $totalFrames: Downloading $dlPct%",
            )
        }
    }

    private fun decodeBase64DataImage(dataUri: String, destFile: File): Result<File> {
        return runCatching {
            val commaIdx = dataUri.indexOf(',')
            val b64 = if (commaIdx >= 0) dataUri.substring(commaIdx + 1) else dataUri
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            FileOutputStream(destFile).use { out ->
                out.write(bytes)
                out.flush()
            }
            destFile
        }
    }

    /**
     * Secondary Hugging Face Router Inference API backup for image super-resolution
     * if both Gradio Spaces fail.
     */
    private fun runHuggingFaceInferenceBackup(
        inputFrames: List<ExtractedCloudFrame>,
        token: String,
        destDir: File,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<List<ExtractedCloudFrame>> {
        val outputFrames = mutableListOf<ExtractedCloudFrame>()
        val total = inputFrames.size
        for ((idx, frame) in inputFrames.withIndex()) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
            val frameNum = idx + 1
            onStatus(
                EnhanceQueueStatus.PROCESSING_CLOUD,
                ((frameNum * 80) / total.coerceAtLeast(1)).coerceIn(5, 84),
                "HF Inference SR backup: frame $frameNum / $total...",
            )
            val bytes = frame.file.readBytes()
            val req = Request.Builder()
                .url(huggingface_config.HF_INFERENCE_SR_URL)
                .header("Authorization", "Bearer $token")
                .post(bytes.toRequestBody("image/jpeg".toMediaType()))
                .build()
            val outFile = File(destDir, String.format(Locale.US, "inf_%04d.png", frameNum))
            val res = runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        throw IOException("HF Inference HTTP ${resp.code}: ${errBody.take(140)}")
                    }
                    val bodyBytes = resp.body?.bytes()
                        ?: throw IOException("HF Inference returned empty bytes")
                    if (bodyBytes.size < 256) throw IOException("HF Inference returned invalid image")
                    FileOutputStream(outFile).use { it.write(bodyBytes) }
                    outFile
                }
            }
            if (res.isFailure) {
                return Result.failure(res.exceptionOrNull()!!)
            }
            outputFrames.add(
                ExtractedCloudFrame(index = frame.index, timestampMs = frame.timestampMs, file = outFile)
            )
        }
        return Result.success(outputFrames)
    }

    private suspend fun delayCancellable(totalMs: Long, isCancelled: () -> Boolean) {
        var elapsed = 0L
        while (elapsed < totalMs) {
            if (isCancelled()) throw IllegalStateException("Cancelled")
            val step = minOf(250L, totalMs - elapsed)
            delay(step)
            elapsed += step
        }
    }

    private fun uploadMultipartFile(
        spaceBaseUrl: String,
        token: String,
        file: File,
        mimeType: String,
        onPercent: (Int) -> Unit,
    ): String {
        val endpoints = listOf("$spaceBaseUrl/gradio_api/upload", "$spaceBaseUrl/upload")
        var lastError: Throwable? = null

        for (uploadUrl in endpoints) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "files",
                    file.name,
                    CountingFileRequestBody(file, mimeType, onPercent),
                )
                .build()

            val request = Request.Builder()
                .url(uploadUrl)
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()

            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (GradioApiMathAndParser.isSleepingResponse(resp.code, text)) {
                    throw SpaceSleepingException("Space went back to sleep during upload")
                }
                if (resp.code == 404) {
                    lastError = IOException("Upload endpoint not found ($uploadUrl)")
                    return@use
                }
                if (!resp.isSuccessful) {
                    throw IOException("Upload HTTP ${resp.code}: ${text.take(200)}")
                }
                val arr = runCatching { JSONArray(text) }.getOrNull()
                val firstPath = arr?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Upload returned unexpected payload: ${text.take(140)}")
                return firstPath
            }
        }
        throw (lastError ?: IOException("Upload endpoint unavailable"))
    }

    private fun submitGradioImageCall(
        spaceBaseUrl: String,
        token: String,
        uploadedServerPath: String,
        fileName: String,
        endpointPlan: GradioEndpointPlan?,
        scaleFactor: Int,
        faceRecovery: Boolean,
    ): Pair<String, String> {
        val fileData = JSONObject().apply {
            put("path", uploadedServerPath)
            put("url", "$spaceBaseUrl/gradio_api/file=$uploadedServerPath")
            put("orig_name", fileName)
            put("mime_type", "image/jpeg")
            put("meta", JSONObject().apply { put("_type", "gradio.FileData") })
        }

        val dataArray = JSONArray()
        if (endpointPlan != null && endpointPlan.params.isNotEmpty()) {
            var placedImage = false
            for (p in endpointPlan.params) {
                val lowerName = p.name.lowercase(Locale.US)
                val lowerComp = p.component.lowercase(Locale.US)
                val isImageParam = !placedImage && (
                    lowerComp == "image" || lowerComp == "file" || lowerComp == "uploadbutton" ||
                        lowerName.contains("img") || lowerName.contains("image") || lowerName == "input"
                    )
                if (isImageParam) {
                    dataArray.put(fileData)
                    placedImage = true
                } else if (lowerName.contains("scale") || lowerName.contains("factor")) {
                    if (p.isStringDefault) {
                        dataArray.put("${scaleFactor}x")
                    } else {
                        dataArray.put(scaleFactor)
                    }
                } else if (lowerName.contains("face")) {
                    dataArray.put(faceRecovery)
                } else if (p.hasDefault) {
                    when {
                        p.defaultBool != null && !p.isStringDefault -> dataArray.put(p.defaultBool)
                        p.defaultNumber != null && !p.isStringDefault -> {
                            val d = p.defaultNumber
                            if (d % 1.0 == 0.0) dataArray.put(d.toInt()) else dataArray.put(d)
                        }
                        p.defaultValueText != null -> dataArray.put(p.defaultValueText)
                        else -> dataArray.put(JSONObject.NULL)
                    }
                } else {
                    dataArray.put(scaleFactor)
                }
            }
            if (!placedImage) {
                // Prepend if schema didn't explicitly tag an Image param
                val shifted = JSONArray().apply {
                    put(fileData)
                    for (i in 0 until dataArray.length()) put(dataArray.get(i))
                }
                while (dataArray.length() > 0) dataArray.remove(0)
                for (i in 0 until shifted.length()) dataArray.put(shifted.get(i))
            }
        } else {
            dataArray.put(fileData)
            dataArray.put(scaleFactor)
        }

        val payloadObj = JSONObject().apply { put("data", dataArray) }

        val preferred = buildList {
            if (endpointPlan != null) add(endpointPlan.endpointName)
            add("predict")
            add("inference")
            add("infer")
            add("upscale")
            add("run")
        }.distinct()

        var lastError: Throwable? = null

        for (endpoint in preferred) {
            val urls = listOf(
                "$spaceBaseUrl/gradio_api/call/$endpoint",
                "$spaceBaseUrl/call/$endpoint",
            )
            for (url in urls) {
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .post(payloadObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(request).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (GradioApiMathAndParser.isSleepingResponse(resp.code, text)) {
                        throw SpaceSleepingException("Space is sleeping or restarting")
                    }
                    if (resp.code == 404 || resp.code == 405) {
                        lastError = IOException("Endpoint /$endpoint returned HTTP ${resp.code}")
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code} on /$endpoint: ${text.take(200)}")
                    }
                    val obj = runCatching { JSONObject(text) }.getOrNull()
                    val eventId = obj?.optString("event_id")?.takeIf { it.isNotBlank() }
                        ?: throw IOException("Missing event_id from /$endpoint: ${text.take(140)}")
                    return endpoint to eventId
                }
            }
        }
        throw (lastError ?: IOException("No callable predict endpoint found on Space"))
    }

    private fun pollOnce(
        spaceBaseUrl: String,
        token: String,
        endpointName: String,
        eventId: String,
    ): GradioPollStatus {
        val urls = listOf(
            "$spaceBaseUrl/gradio_api/call/$endpointName/$eventId",
            "$spaceBaseUrl/call/$endpointName/$eventId",
        )
        for (url in urls) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "text/event-stream")
                .get()
                .build()

            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (GradioApiMathAndParser.isSleepingResponse(resp.code, text)) {
                    return GradioPollStatus.Failed("Space is sleeping", isSleeping = true)
                }
                if (resp.code == 404) {
                    return@use
                }
                if (!resp.isSuccessful) {
                    return GradioPollStatus.Failed("HTTP ${resp.code} polling result: ${text.take(160)}")
                }
                return GradioApiMathAndParser.parseSseResponse(text)
            }
        }
        return GradioPollStatus.Failed("Polling event $eventId not found on Space")
    }

    private fun resolveGradioOutputUrl(spaceBaseUrl: String, rawRef: String): String {
        val trimmed = rawRef.trim()
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("/gradio_api/file=") || trimmed.startsWith("/file=") ->
                "$spaceBaseUrl$trimmed"
            trimmed.startsWith("/") ->
                "$spaceBaseUrl/gradio_api/file=$trimmed"
            else -> "$spaceBaseUrl/gradio_api/file=$trimmed"
        }
    }

    private fun downloadWithProgress(
        rawUrl: String,
        token: String,
        destFile: File,
        isCancelled: () -> Boolean,
        onPercent: (Int) -> Unit,
    ): Result<File> {
        val safeUrl = huggingface_config.validateHuggingFaceFileUrl(rawUrl).getOrElse {
            return Result.failure(it)
        }
        val request = Request.Builder()
            .url(safeUrl)
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        return runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty().take(160)
                    throw IOException("Download HTTP ${resp.code}: $errText")
                }
                val body = resp.body ?: throw IOException("Empty download response")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                val buffer = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        while (true) {
                            if (isCancelled()) throw IllegalStateException("Cancelled")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                onPercent(GradioApiMathAndParser.computeTransferPercent(downloadedBytes, totalBytes))
                            }
                        }
                        output.flush()
                    }
                }
            }
            onPercent(100)
            destFile
        }
    }

    private class SpaceSleepingException(message: String) : IOException(message)

    private class CountingFileRequestBody(
        private val file: File,
        private val contentType: String,
        private val onProgressPercent: (Int) -> Unit,
    ) : RequestBody() {
        override fun contentType() = contentType.toMediaType()
        override fun contentLength(): Long = file.length()

        override fun writeTo(sink: BufferedSink) {
            val total = file.length().coerceAtLeast(1L)
            var uploaded = 0L
            var lastReportedPct = -1
            file.source().use { source ->
                var read: Long
                val buf = okio.Buffer()
                while (source.read(buf, 16 * 1024L).also { read = it } != -1L) {
                    sink.write(buf, read)
                    uploaded += read
                    val pct = GradioApiMathAndParser.computeTransferPercent(uploaded, total)
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        onProgressPercent(pct)
                    }
                }
            }
        }
    }
}
