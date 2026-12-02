package com.example.domain.enhancer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
import java.util.concurrent.TimeUnit

sealed class GradioPollStatus {
    data class Queued(val detail: String) : GradioPollStatus()
    data class Processing(val detail: String) : GradioPollStatus()
    data class Succeeded(val outputPathOrUrl: String, val rawJson: String = "") : GradioPollStatus()
    data class Failed(val reason: String, val isSleeping: Boolean = false) : GradioPollStatus()
}

data class CloudEnhanceResult(
    val downloadedFile: File,
    val modelUsed: String,
    val usedFaceSpace: Boolean,
    val usedRifeSpace: Boolean,
)

object GradioApiMathAndParser {

    private val parserJson = Json { ignoreUnknownKeys = true }

    fun computeTransferPercent(transferredBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0L) return 0
        return ((transferredBytes.coerceAtLeast(0L) * 100.0) / totalBytes.toDouble())
            .toInt()
            .coerceIn(0, 100)
    }

    fun isSleepingResponse(httpCode: Int, responseBody: String): Boolean {
        if (httpCode == 503) return true
        val lower = responseBody.lowercase()
        return lower.contains("space is sleeping") ||
            lower.contains("space is paused") ||
            (lower.contains("building") && lower.contains("space")) ||
            (lower.contains("restarting") && lower.contains("space"))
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
                line.startsWith("event:") -> lastEvent = line.removePrefix("event:").trim().lowercase()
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
                GradioPollStatus.Failed("Cloud Space returned no output file")
            }
        }

        if (lastEvent == "generating" || lastEvent == "process_starts" || lastEvent == "heartbeat") {
            return GradioPollStatus.Processing("Processing on Hugging Face GPU...")
        }

        if (lastData.isNotBlank() && lastData != "null") {
            val maybeObj = runCatching { parserJson.parseToJsonElement(lastData) as? JsonObject }.getOrNull()
            if (maybeObj != null) {
                val msg = (maybeObj["msg"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
                if (msg == "process_completed") {
                    val outDataEl = (maybeObj["output"] as? JsonObject)?.get("data")
                    val url = extractFromJsonElement(outDataEl)
                    if (!url.isNullOrBlank()) {
                        return GradioPollStatus.Succeeded(url, outDataEl?.toString().orEmpty())
                    }
                    return GradioPollStatus.Failed("Cloud Space finished without downloadable video")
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
            msg.ifBlank { (obj["error"] as? JsonPrimitive)?.contentOrNull.orEmpty() }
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
                        it.startsWith("/") ||
                        it.contains(".mp4", ignoreCase = true) ||
                        it.contains(".png", ignoreCase = true) ||
                        it.contains(".jpg", ignoreCase = true)
                }
            }
            is JsonObject -> {
                val urlStr = (element["url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                if (urlStr != null) return urlStr
                val pathStr = (element["path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                if (pathStr != null) return pathStr
                extractFromJsonElement(element["video"])
                    ?: extractFromJsonElement(element["value"])
            }
            is JsonArray -> {
                for (child in element) {
                    val found = extractFromJsonElement(child)
                    if (!found.isNullOrBlank()) return found
                }
                null
            }
            null -> null
        }
    }
}

class HuggingFaceCloudClient(private val context: Context) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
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

            val spaceProbeReq = Request.Builder()
                .url("$spaceUrl/gradio_api/info")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val spaceState = client.newCall(spaceProbeReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                when {
                    GradioApiMathAndParser.isSleepingResponse(resp.code, body) ->
                        "Space is sleeping (will auto-wake on run)"
                    resp.isSuccessful -> "Space ready"
                    else -> "Space status HTTP ${resp.code}"
                }
            }
            "Connected as $username • $spaceState"
        }
    }

    /**
     * Executes the real Hugging Face Gradio pipeline:
     * 1. Upload MP4 chunk -> /gradio_api/upload (with real byte % progress)
     * 2. Submit predict -> /gradio_api/call/predict (or GFPGAN / RIFE secondary stages if enabled)
     * 3. Poll every 3s -> /gradio_api/call/predict/<event_id> (5-min max wait, 503 auto-wake 30s x 2)
     * 4. Stream download result -> real byte % progress
     */
    suspend fun runCloudEnhancement(
        inputFile: File,
        appSettings: EnhancerAppSettings,
        enhanceSettings: EnhanceSettings,
        token: String,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<CloudEnhanceResult> {
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("Add Hugging Face Token to unlock Cloud AI"))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IOException("No internet connection"))
        }

        val primarySpaceSlug = when (appSettings.cloudModel) {
            CloudModelChoice.AUTO -> appSettings.spaceId.ifBlank { huggingface_config.SPACE_ID }
            CloudModelChoice.REAL_ESRGAN_4X -> huggingface_config.MODEL_UPSCALE
            CloudModelChoice.GFPGAN -> huggingface_config.MODEL_FACE
        }

        val workDir = File(context.cacheDir, "hf_cloud_${System.currentTimeMillis()}").apply { mkdirs() }
        var currentFile = inputFile
        val modelsUsed = mutableListOf<String>()
        var usedFace = false
        var usedRife = false

        try {
            // Stage 1: Primary Upscale / Selected Space
            val primaryOut = File(workDir, "stage1_upscaled.mp4")
            val scaleFactor = enhanceSettings.resolution.realEsrganScale
            runSingleSpacePipeline(
                spaceSlugOrUrl = primarySpaceSlug,
                inputFile = currentFile,
                destFile = primaryOut,
                token = token,
                extraArgs = buildPrimaryArgs(primarySpaceSlug, scaleFactor),
                isCancelled = isCancelled,
                onStatus = onStatus,
            ).getOrThrow()
            currentFile = primaryOut
            modelsUsed.add(primarySpaceSlug)

            // Stage 2: Optional Face Recovery via GFPGAN (gracefully skipped if Space doesn't accept clip or finds no face)
            if (enhanceSettings.faceRecovery && appSettings.cloudModel != CloudModelChoice.GFPGAN) {
                if (isCancelled()) throw IllegalStateException("Cancelled")
                val faceOut = File(workDir, "stage2_face.mp4")
                val faceAttempt = runSingleSpacePipeline(
                    spaceSlugOrUrl = huggingface_config.MODEL_FACE,
                    inputFile = currentFile,
                    destFile = faceOut,
                    token = token,
                    extraArgs = listOf("v1.4", 2),
                    isCancelled = isCancelled,
                    onStatus = { st, pct, detail ->
                        val mappedSt = if (st == EnhanceQueueStatus.PROCESSING_CLOUD) EnhanceQueueStatus.FACE_RECOVERY else st
                        onStatus(mappedSt, pct, "GFPGAN: $detail")
                    },
                )
                if (faceAttempt.isSuccess && faceOut.exists() && faceOut.length() > 4096L) {
                    currentFile = faceOut
                    usedFace = true
                    modelsUsed.add(huggingface_config.MODEL_FACE)
                }
            }

            // Stage 3: Optional Frame Interpolation via RIFE (gracefully falls back to on-device frame timing)
            val targetFps = enhanceSettings.interpolation.targetFps
            if (targetFps != null && targetFps > 30) {
                if (isCancelled()) throw IllegalStateException("Cancelled")
                val rifeOut = File(workDir, "stage3_rife.mp4")
                val multiplier = if (targetFps >= 120) 4 else 2
                val rifeAttempt = runSingleSpacePipeline(
                    spaceSlugOrUrl = huggingface_config.MODEL_RIFE,
                    inputFile = currentFile,
                    destFile = rifeOut,
                    token = token,
                    extraArgs = listOf(multiplier),
                    isCancelled = isCancelled,
                    onStatus = { st, pct, detail ->
                        val mappedSt = if (st == EnhanceQueueStatus.PROCESSING_CLOUD) EnhanceQueueStatus.INTERPOLATING else st
                        onStatus(mappedSt, pct, "RIFE: $detail")
                    },
                )
                if (rifeAttempt.isSuccess && rifeOut.exists() && rifeOut.length() > 4096L) {
                    currentFile = rifeOut
                    usedRife = true
                    modelsUsed.add(huggingface_config.MODEL_RIFE)
                }
            }

            val finalCopy = File(context.cacheDir, "hf_ready_${System.currentTimeMillis()}.mp4")
            currentFile.copyTo(finalCopy, overwrite = true)

            return Result.success(
                CloudEnhanceResult(
                    downloadedFile = finalCopy,
                    modelUsed = modelsUsed.joinToString(" + "),
                    usedFaceSpace = usedFace,
                    usedRifeSpace = usedRife,
                )
            )
        } catch (t: Throwable) {
            return Result.failure(t)
        } finally {
            // Privacy guarantee: clear intermediate cloud transfer chunks immediately
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun buildPrimaryArgs(spaceSlug: String, scale: Int): List<Any> {
        val lower = spaceSlug.lowercase()
        return when {
            lower.contains("gfpgan") -> listOf("v1.4", scale)
            lower.contains("real-esrgan") || lower.contains("esrgan") -> listOf(scale)
            else -> listOf(scale)
        }
    }

    private suspend fun runSingleSpacePipeline(
        spaceSlugOrUrl: String,
        inputFile: File,
        destFile: File,
        token: String,
        extraArgs: List<Any>,
        isCancelled: () -> Boolean,
        onStatus: (status: EnhanceQueueStatus, percent: Int, detail: String) -> Unit,
    ): Result<File> {
        val spaceBaseUrl = huggingface_config.resolveSpaceBaseUrl(spaceSlugOrUrl).getOrElse {
            return Result.failure(it)
        }

        // 1. Upload with real byte progress & 503 auto-wake
        val uploadedPath = executeWithSleepRetry(
            isCancelled = isCancelled,
            onWaking = { attempt ->
                onStatus(
                    EnhanceQueueStatus.WAKING_SPACE,
                    0,
                    "Waking up Hugging Face Space... please wait 30s (attempt $attempt/${huggingface_config.SLEEP_MAX_RETRIES})",
                )
            },
        ) {
            if (isCancelled()) throw IllegalStateException("Cancelled")
            onStatus(EnhanceQueueStatus.UPLOADING, 0, "Uploading to Hugging Face... 0%")
            uploadMultipartFile(spaceBaseUrl, token, inputFile) { pct ->
                onStatus(EnhanceQueueStatus.UPLOADING, pct, "Uploading to Hugging Face... $pct%")
            }
        }.getOrElse { return Result.failure(it) }

        // 2. Call /gradio_api/call/<endpoint>
        val (endpointName, eventId) = executeWithSleepRetry(
            isCancelled = isCancelled,
            onWaking = { attempt ->
                onStatus(
                    EnhanceQueueStatus.WAKING_SPACE,
                    0,
                    "Waking up Hugging Face Space... please wait 30s (attempt $attempt/${huggingface_config.SLEEP_MAX_RETRIES})",
                )
            },
        ) {
            if (isCancelled()) throw IllegalStateException("Cancelled")
            submitGradioCall(spaceBaseUrl, token, uploadedPath, extraArgs)
        }.getOrElse { return Result.failure(it) }

        // 3. Poll every 3 seconds (5 min max wait)
        val pollStartMs = System.currentTimeMillis()
        var sleepRetriesUsed = 0
        var resolvedOutputRef: String? = null

        while (resolvedOutputRef == null) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
            if (System.currentTimeMillis() - pollStartMs > huggingface_config.MAX_QUEUE_WAIT_MS) {
                return Result.failure(IOException("Hugging Face queue exceeded 5 minutes"))
            }

            val pollResult = pollOnce(spaceBaseUrl, token, endpointName, eventId)
            when (pollResult) {
                is GradioPollStatus.Queued -> {
                    onStatus(EnhanceQueueStatus.QUEUED_CLOUD, 10, pollResult.detail)
                }
                is GradioPollStatus.Processing -> {
                    onStatus(EnhanceQueueStatus.PROCESSING_CLOUD, 50, pollResult.detail)
                }
                is GradioPollStatus.Succeeded -> {
                    resolvedOutputRef = resolveGradioOutputUrl(spaceBaseUrl, pollResult.outputPathOrUrl)
                    break
                }
                is GradioPollStatus.Failed -> {
                    if (pollResult.isSleeping && sleepRetriesUsed < huggingface_config.SLEEP_MAX_RETRIES) {
                        sleepRetriesUsed++
                        onStatus(
                            EnhanceQueueStatus.WAKING_SPACE,
                            0,
                            "Waking up Hugging Face Space... please wait 30s",
                        )
                        delayCancellable(huggingface_config.SLEEP_WAIT_MS, isCancelled)
                        continue
                    }
                    return Result.failure(IllegalStateException(pollResult.reason))
                }
            }
            delayCancellable(huggingface_config.POLL_INTERVAL_MS, isCancelled)
        }

        val downloadTargetUrl = resolvedOutputRef
            ?: return Result.failure(IllegalStateException("Hugging Face Space returned no output URL"))

        // 4. Download with real byte progress
        onStatus(EnhanceQueueStatus.DOWNLOADING, 0, "Downloading AI output... 0%")
        downloadWithProgress(downloadTargetUrl, token, destFile, isCancelled) { pct ->
            onStatus(EnhanceQueueStatus.DOWNLOADING, pct, "Downloading AI output... $pct%")
        }.getOrElse { return Result.failure(it) }

        return Result.success(destFile)
    }

    private suspend fun <T> executeWithSleepRetry(
        isCancelled: () -> Boolean,
        onWaking: (Int) -> Unit,
        block: () -> T,
    ): Result<T> {
        var attempt = 0
        while (true) {
            if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
            val outcome = runCatching { block() }
            if (outcome.isSuccess) return outcome
            val ex = outcome.exceptionOrNull()
            val isSleep = (ex as? SpaceSleepingException) != null
            if (isSleep && attempt < huggingface_config.SLEEP_MAX_RETRIES) {
                attempt++
                onWaking(attempt)
                delayCancellable(huggingface_config.SLEEP_WAIT_MS, isCancelled)
                continue
            }
            return outcome
        }
    }

    private suspend fun delayCancellable(totalMs: Long, isCancelled: () -> Boolean) {
        var elapsed = 0L
        while (elapsed < totalMs) {
            if (isCancelled()) throw IllegalStateException("Cancelled")
            val step = minOf(500L, totalMs - elapsed)
            delay(step)
            elapsed += step
        }
    }

    private fun uploadMultipartFile(
        spaceBaseUrl: String,
        token: String,
        file: File,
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
                    CountingFileRequestBody(file, "video/mp4", onPercent),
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
                    throw SpaceSleepingException("Waking up Hugging Face Space... please wait 30s")
                }
                if (resp.code == 404) {
                    lastError = IOException("Upload endpoint not found ($uploadUrl)")
                    return@use
                }
                if (!resp.isSuccessful) {
                    throw IOException("Upload failed (HTTP ${resp.code}): ${text.take(180)}")
                }
                val arr = runCatching { JSONArray(text) }.getOrNull()
                val firstPath = arr?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Upload returned unexpected payload")
                return firstPath
            }
        }
        throw (lastError ?: IOException("Upload endpoint unavailable"))
    }

    private fun submitGradioCall(
        spaceBaseUrl: String,
        token: String,
        uploadedServerPath: String,
        extraArgs: List<Any>,
    ): Pair<String, String> {
        val fileData = JSONObject().apply {
            put("path", uploadedServerPath)
            put("meta", JSONObject().apply { put("_type", "gradio.FileData") })
        }
        val payloadObj = JSONObject().apply {
            put(
                "data",
                JSONArray().apply {
                    put(fileData)
                    extraArgs.forEach { put(it) }
                },
            )
        }

        val candidateEndpoints = listOf("predict", "infer", "run")
        var lastError: Throwable? = null

        for (endpoint in candidateEndpoints) {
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
                        throw SpaceSleepingException("Waking up Hugging Face Space... please wait 30s")
                    }
                    if (resp.code == 404 || resp.code == 405) {
                        lastError = IOException("Endpoint $endpoint unavailable (HTTP ${resp.code})")
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        throw IOException("Cloud job submission failed (HTTP ${resp.code}): ${text.take(180)}")
                    }
                    val obj = runCatching { JSONObject(text) }.getOrNull()
                    val eventId = obj?.optString("event_id")?.takeIf { it.isNotBlank() }
                        ?: throw IOException("Missing event_id from Hugging Face Space")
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
                    return GradioPollStatus.Failed("Polling failed (HTTP ${resp.code})")
                }
                return GradioApiMathAndParser.parseSseResponse(text)
            }
        }
        return GradioPollStatus.Failed("Polling event not found on Hugging Face Space")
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
                    throw IOException("Download failed (HTTP ${resp.code})")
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
