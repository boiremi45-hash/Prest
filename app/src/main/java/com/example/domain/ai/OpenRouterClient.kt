package com.example.domain.ai

import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class OpenRouterCompletion(
    val content: String,
    val modelUsed: String,
    val fellBackToAutoFree: Boolean = false,
)

/**
 * HTTPS client for OpenRouter's free models (`openrouter/free` and `:free` endpoints).
 *
 * Security notes:
 * - API key is injected strictly from `BuildConfig.OPENROUTER_API_KEY` (via AI Studio Secrets panel / `.env`).
 * - Never logs the API key, Authorization header, or raw user credentials.
 * - Uses hardcoded allowlisted HTTPS OpenRouter URLs only.
 */
object OpenRouterClient {

    private const val TAG = "OpenRouterClient"
    private const val BASE_URL = "https://openrouter.ai/api/v1"
    private const val CHAT_COMPLETIONS_URL = "$BASE_URL/chat/completions"
    private const val MODELS_URL = "$BASE_URL/models"
    private const val PLACEHOLDER_KEY = "MY_OPENROUTER_API_KEY"
    private const val REFERER_HEADER = "https://luna.video.studio"
    private const val TITLE_HEADER = "LUNA Video Studio"
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024 // 2 MB cap

    const val MISSING_KEY_MESSAGE =
        "OpenRouter API key is not configured. Add OPENROUTER_API_KEY in the Secrets panel in AI Studio (free keys are available at openrouter.ai)."

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val _availableModels = MutableStateFlow(OpenRouterModels.curatedFreeModels)
    val availableModels: StateFlow<List<OpenRouterModelInfo>> = _availableModels.asStateFlow()

    @Volatile
    private var lastModelsFetchMs: Long = 0L

    fun isConfiguredKey(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length < 8) return false
        if (trimmed.equals(PLACEHOLDER_KEY, ignoreCase = true)) return false
        if (trimmed.equals("null", ignoreCase = true)) return false
        if (trimmed.startsWith("MY_", ignoreCase = true) && trimmed.endsWith("_KEY", ignoreCase = true)) {
            return false
        }
        return true
    }

    fun resolveConfiguredApiKey(): String? {
        val raw = runCatching { BuildConfig.OPENROUTER_API_KEY }.getOrNull()
        return raw?.trim()?.takeIf { isConfiguredKey(it) }
    }

    fun isConfigured(): Boolean = resolveConfiguredApiKey() != null

    /**
     * Fetches the live catalog of free OpenRouter models (public endpoint, works even before a key is set).
     */
    suspend fun fetchFreeModels(forceRefresh: Boolean = false): Result<List<OpenRouterModelInfo>> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh && lastModelsFetchMs > 0L && now - lastModelsFetchMs < 5 * 60_000L) {
                return@withContext Result.success(_availableModels.value)
            }
            runCatching {
                val reqBuilder = Request.Builder()
                    .url(MODELS_URL)
                    .header("Accept", "application/json")
                    .header("HTTP-Referer", REFERER_HEADER)
                    .header("X-Title", TITLE_HEADER)
                    .get()
                resolveConfiguredApiKey()?.let { key ->
                    reqBuilder.header("Authorization", "Bearer $key")
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("OpenRouter models HTTP ${resp.code}")
                    }
                    val body = resp.body?.string().orEmpty()
                    if (body.length > MAX_RESPONSE_BYTES * 6) {
                        // Still parse if valid, or fall back safely
                        logWarn("Large models catalog received (${body.length} chars)")
                    }
                    val freeList = OpenRouterModels.parseFreeModelsResponse(body)
                    if (freeList.isEmpty()) {
                        throw IllegalStateException("No free models returned by OpenRouter")
                    }
                    _availableModels.value = freeList
                    lastModelsFetchMs = now
                    freeList
                }
            }.onFailure { err ->
                logWarn("Failed refreshing OpenRouter free models: ${err.message}")
            }
        }

    suspend fun chatCompletion(
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        expectJson: Boolean = false,
        temperature: Float = 0.25f,
        maxTokens: Int = 2048,
        apiKeyOverride: String? = null,
    ): Result<OpenRouterCompletion> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyOverride?.trim()?.takeIf { isConfiguredKey(it) }
            ?: resolveConfiguredApiKey()
            ?: return@withContext Result.failure(IllegalStateException(MISSING_KEY_MESSAGE))

        val requestedModel = modelId.trim().ifBlank { OpenRouterModels.AUTO_FREE_ID }
        val primaryAttempt = executeSingleCompletion(
            apiKey = apiKey,
            modelId = requestedModel,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            expectJson = expectJson,
            temperature = temperature,
            maxTokens = maxTokens,
        )
        if (primaryAttempt.result.isSuccess) {
            return@withContext primaryAttempt.result
        }

        // If a specific :free model is rate-limited, removed, or unavailable, retry with openrouter/free
        val shouldFallback = requestedModel != OpenRouterModels.AUTO_FREE_ID &&
            primaryAttempt.httpCode in setOf(400, 404, 408, 429, 500, 502, 503, 504)
        if (shouldFallback) {
            logWarn("Model '$requestedModel' returned HTTP ${primaryAttempt.httpCode}; retrying with ${OpenRouterModels.AUTO_FREE_ID}")
            val fallbackAttempt = executeSingleCompletion(
                apiKey = apiKey,
                modelId = OpenRouterModels.AUTO_FREE_ID,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                expectJson = false, // auto-router spans providers with varying response_format support
                temperature = temperature,
                maxTokens = maxTokens,
            )
            if (fallbackAttempt.result.isSuccess) {
                val ok = fallbackAttempt.result.getOrThrow()
                return@withContext Result.success(ok.copy(fellBackToAutoFree = true))
            }
        } else if (expectJson && primaryAttempt.httpCode == 400) {
            // Some free providers reject response_format: json_object — retry once without it
            val retryPlain = executeSingleCompletion(
                apiKey = apiKey,
                modelId = requestedModel,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                expectJson = false,
                temperature = temperature,
                maxTokens = maxTokens,
            )
            if (retryPlain.result.isSuccess) {
                return@withContext retryPlain.result
            }
        }

        primaryAttempt.result
    }

    suspend fun testConnection(modelId: String): Result<String> {
        val target = modelId.trim().ifBlank { OpenRouterModels.AUTO_FREE_ID }
        return chatCompletion(
            modelId = target,
            systemPrompt = "Reply with OK only.",
            userPrompt = "Ping",
            expectJson = false,
            temperature = 0f,
            maxTokens = 16,
        ).map { res ->
            if (res.fellBackToAutoFree) {
                "Connected via ${res.modelUsed} (auto fallback from $target)"
            } else {
                "Connected • Model: ${res.modelUsed}"
            }
        }
    }

    private data class AttemptResult(
        val httpCode: Int?,
        val result: Result<OpenRouterCompletion>,
    )

    private fun executeSingleCompletion(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        expectJson: Boolean,
        temperature: Float,
        maxTokens: Int,
    ): AttemptResult {
        var statusCode: Int? = null
        val res = runCatching {
            val payloadMap = linkedMapOf(
                "model" to JsonPrimitive(modelId),
                "temperature" to JsonPrimitive(temperature.coerceIn(0f, 1.5f)),
                "max_tokens" to JsonPrimitive(maxTokens.coerceIn(16, 4096)),
                "messages" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "role" to JsonPrimitive("system"),
                                "content" to JsonPrimitive(systemPrompt),
                            )
                        ),
                        JsonObject(
                            mapOf(
                                "role" to JsonPrimitive("user"),
                                "content" to JsonPrimitive(userPrompt),
                            )
                        ),
                    )
                ),
            )
            if (expectJson) {
                payloadMap["response_format"] = JsonObject(mapOf("type" to JsonPrimitive("json_object")))
            }
            val bodyJson = JsonObject(payloadMap).toString()
            val req = Request.Builder()
                .url(CHAT_COMPLETIONS_URL)
                .header("Authorization", "Bearer $apiKey")
                .header("HTTP-Referer", REFERER_HEADER)
                .header("X-Title", TITLE_HEADER)
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                statusCode = resp.code
                val raw = resp.body?.string().orEmpty().take(MAX_RESPONSE_BYTES)
                if (!resp.isSuccessful) {
                    val detail = extractErrorMessage(raw)
                    throw IllegalStateException(
                        when (resp.code) {
                            401 -> "OpenRouter rejected OPENROUTER_API_KEY (401). Check your key in AI Studio Secrets."
                            402 -> "OpenRouter returned 402 (credits required). Switch to openrouter/free or a :free model."
                            429 -> "Free model rate limit reached (429). Try another :free model or openrouter/free."
                            else -> "OpenRouter error HTTP ${resp.code}${if (detail.isNotBlank()) ": $detail" else ""}"
                        }
                    )
                }
                parseCompletionBody(raw, fallbackModelId = modelId)
            }
        }
        return AttemptResult(statusCode, res)
    }

    internal fun parseCompletionBody(raw: String, fallbackModelId: String): OpenRouterCompletion {
        val root = jsonCodec.parseToJsonElement(raw).jsonObject
        val modelUsed = root["model"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() } ?: fallbackModelId
        val firstChoice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw IllegalStateException("OpenRouter returned no choices.")
        val message = firstChoice["message"]?.jsonObject
            ?: throw IllegalStateException("OpenRouter returned empty message.")
        val contentElem = message["content"]
        val contentText = when {
            contentElem is JsonPrimitive -> contentElem.contentOrNull.orEmpty()
            contentElem is JsonArray -> contentElem.mapNotNull { part ->
                part.jsonObject["text"]?.jsonPrimitive?.contentOrNull
            }.joinToString("\n")
            else -> ""
        }.trim()
        if (contentText.isEmpty()) {
            throw IllegalStateException("OpenRouter returned blank content.")
        }
        return OpenRouterCompletion(content = contentText, modelUsed = modelUsed)
    }

    private fun extractErrorMessage(raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching {
            val root = jsonCodec.parseToJsonElement(raw).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?.trim()?.take(180).orEmpty()
        }.getOrDefault("")
    }

    private fun logWarn(msg: String) {
        runCatching { Log.w(TAG, msg) }
    }
}
