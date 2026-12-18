package com.example.domain.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

@Serializable
data class OpenRouterModelInfo(
    val id: String,
    val name: String,
    val provider: String,
    val contextLength: Int = 32_768,
    val description: String = "",
    val isRecommended: Boolean = false,
    val isFree: Boolean = true,
) {
    fun shortLabel(): String {
        if (id == OpenRouterModels.AUTO_FREE_ID) return "openrouter/free"
        return name.substringAfter(": ").substringBefore(" (free)").trim().ifBlank { id }
    }

    fun formattedContext(): String = when {
        contextLength >= 1_000_000 -> "${contextLength / 1_000_000}M ctx"
        contextLength >= 1_000 -> "${contextLength / 1_000}K ctx"
        contextLength > 0 -> "$contextLength ctx"
        else -> "Free"
    }
}

object OpenRouterModels {

    const val AUTO_FREE_ID = "openrouter/free"

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Curated list of OpenRouter free models starting with the `openrouter/free` auto-router.
     * Users can also refresh the live `:free` catalog directly from OpenRouter's public `/models` endpoint.
     */
    val curatedFreeModels: List<OpenRouterModelInfo> = listOf(
        OpenRouterModelInfo(
            id = AUTO_FREE_ID,
            name = "OpenRouter Free (Auto-Router)",
            provider = "OpenRouter",
            contextLength = 200_000,
            description = "Automatically picks the best available free model with high uptime.",
            isRecommended = true,
        ),
        OpenRouterModelInfo(
            id = "google/gemma-3-27b-it:free",
            name = "Gemma 3 27B Instruct",
            provider = "Google",
            contextLength = 131_072,
            description = "Strong structured JSON & shader generation with 128K context.",
            isRecommended = true,
        ),
        OpenRouterModelInfo(
            id = "google/gemma-3-12b-it:free",
            name = "Gemma 3 12B Instruct",
            provider = "Google",
            contextLength = 32_768,
            description = "Fast, lightweight model for quick XML preset reading.",
        ),
        OpenRouterModelInfo(
            id = "meta-llama/llama-3.3-70b-instruct:free",
            name = "Llama 3.3 70B Instruct",
            provider = "Meta",
            contextLength = 131_072,
            description = "Balanced reasoning for complex Alight Motion effect mapping.",
            isRecommended = true,
        ),
        OpenRouterModelInfo(
            id = "meta-llama/llama-3.2-3b-instruct:free",
            name = "Llama 3.2 3B Instruct",
            provider = "Meta",
            contextLength = 131_072,
            description = "Ultra-fast responses for simple preset commands.",
        ),
        OpenRouterModelInfo(
            id = "qwen/qwen3-coder:free",
            name = "Qwen3 Coder",
            provider = "Qwen",
            contextLength = 262_144,
            description = "Code & GLSL shader specialist with huge 262K XML context.",
            isRecommended = true,
        ),
        OpenRouterModelInfo(
            id = "qwen/qwen3-next-80b-a3b-instruct:free",
            name = "Qwen3 Next 80B A3B",
            provider = "Qwen",
            contextLength = 262_144,
            description = "High-capacity MoE model suited for large multi-layer XML files.",
        ),
        OpenRouterModelInfo(
            id = "qwen/qwen3-4b:free",
            name = "Qwen3 4B",
            provider = "Qwen",
            contextLength = 40_960,
            description = "Compact and fast general instruction model.",
        ),
        OpenRouterModelInfo(
            id = "deepseek/deepseek-r1-0528:free",
            name = "DeepSeek R1 0528",
            provider = "DeepSeek",
            contextLength = 163_840,
            description = "Deep reasoning for interpreting intricate keyframed XML presets.",
            isRecommended = true,
        ),
        OpenRouterModelInfo(
            id = "mistralai/mistral-small-3.1-24b-instruct:free",
            name = "Mistral Small 3.1 24B",
            provider = "Mistral",
            contextLength = 128_000,
            description = "Crisp JSON formatting and fast turnaround.",
        ),
        OpenRouterModelInfo(
            id = "nousresearch/hermes-3-llama-3.1-405b:free",
            name = "Hermes 3 405B",
            provider = "Nous",
            contextLength = 131_072,
            description = "Large open-weights model with strong instruction following.",
        ),
        OpenRouterModelInfo(
            id = "openai/gpt-oss-120b:free",
            name = "GPT-OSS 120B",
            provider = "OpenAI OSS",
            contextLength = 131_072,
            description = "Open-weight reasoning model for code and structured presets.",
        ),
        OpenRouterModelInfo(
            id = "openai/gpt-oss-20b:free",
            name = "GPT-OSS 20B",
            provider = "OpenAI OSS",
            contextLength = 131_072,
            description = "Low-latency open-weight model.",
        ),
        OpenRouterModelInfo(
            id = "nvidia/nemotron-nano-9b-v2:free",
            name = "Nemotron Nano 9B v2",
            provider = "NVIDIA",
            contextLength = 128_000,
            description = "Fast reasoning model for shader and editing tasks.",
        ),
        OpenRouterModelInfo(
            id = "nvidia/nemotron-3-nano-30b-a3b:free",
            name = "Nemotron 3 Nano 30B A3B",
            provider = "NVIDIA",
            contextLength = 256_000,
            description = "256K context MoE ideal for very long Alight Motion XMLs.",
        ),
        OpenRouterModelInfo(
            id = "z-ai/glm-4.5-air:free",
            name = "GLM 4.5 Air",
            provider = "Z.ai",
            contextLength = 131_072,
            description = "Efficient free model for creative XML interpretation.",
        ),
        OpenRouterModelInfo(
            id = "arcee-ai/trinity-mini:free",
            name = "Trinity Mini",
            provider = "Arcee AI",
            contextLength = 131_072,
            description = "Compact model tuned for structured tool calls.",
        ),
        OpenRouterModelInfo(
            id = "upstage/solar-pro-3:free",
            name = "Solar Pro 3",
            provider = "Upstage",
            contextLength = 128_000,
            description = "High-efficiency general and coding model.",
        ),
    )

    fun findById(
        modelId: String,
        catalog: List<OpenRouterModelInfo> = curatedFreeModels,
    ): OpenRouterModelInfo? = catalog.firstOrNull { it.id.equals(modelId.trim(), ignoreCase = true) }

    fun displayLabelFor(
        modelId: String,
        catalog: List<OpenRouterModelInfo> = curatedFreeModels,
    ): String {
        val cleaned = modelId.trim().ifBlank { AUTO_FREE_ID }
        return findById(cleaned, catalog)?.shortLabel() ?: cleaned.substringAfter('/').ifBlank { cleaned }
    }

    /**
     * Parses OpenRouter's `GET /api/v1/models` JSON payload and keeps only genuinely free models
     * (`openrouter/free`, `:free` suffix, or `pricing.prompt == 0 && pricing.completion == 0`),
     * always keeping `openrouter/free` pinned at index 0.
     */
    fun parseFreeModelsResponse(rawJson: String): List<OpenRouterModelInfo> {
        val parsed = runCatching {
            val root = jsonCodec.parseToJsonElement(rawJson).jsonObject
            val data = root["data"]?.jsonArray ?: return emptyList()
            data.mapNotNull { elem ->
                val obj = elem.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (id.isEmpty()) return@mapNotNull null

                val pricing = obj["pricing"]?.jsonObject
                val promptPrice = pricing?.get("prompt")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    ?: pricing?.get("prompt")?.jsonPrimitive?.doubleOrNull
                val completionPrice = pricing?.get("completion")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    ?: pricing?.get("completion")?.jsonPrimitive?.doubleOrNull

                val isZeroCost = (promptPrice != null && completionPrice != null &&
                    promptPrice == 0.0 && completionPrice == 0.0)
                val isFree = id == AUTO_FREE_ID || id.endsWith(":free", ignoreCase = true) || isZeroCost
                if (!isFree) return@mapNotNull null

                val curated = curatedFreeModels.firstOrNull { it.id.equals(id, ignoreCase = true) }
                val rawName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()
                val providerSlug = id.substringBefore('/', "openrouter")
                val provider = curated?.provider ?: providerSlug.replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
                }
                val ctxLen = obj["context_length"]?.jsonPrimitive?.intOrNull
                    ?: curated?.contextLength
                    ?: 32_768
                val desc = obj["description"]?.jsonPrimitive?.contentOrNull
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    ?.take(140)
                    ?.ifBlank { null }
                    ?: curated?.description
                    ?: "Free model on OpenRouter."

                OpenRouterModelInfo(
                    id = id,
                    name = rawName?.ifBlank { null } ?: curated?.name ?: id,
                    provider = provider,
                    contextLength = ctxLen,
                    description = desc,
                    isRecommended = id == AUTO_FREE_ID || (curated?.isRecommended == true),
                    isFree = true,
                )
            }
        }.getOrElse { emptyList() }

        val byId = linkedMapOf<String, OpenRouterModelInfo>()
        // Always ensure openrouter/free is first
        byId[AUTO_FREE_ID] = parsed.firstOrNull { it.id == AUTO_FREE_ID }
            ?.copy(isRecommended = true)
            ?: curatedFreeModels.first()

        // Recommended live models next, then remaining live sorted by context length desc
        parsed.filter { it.id != AUTO_FREE_ID }
            .sortedWith(
                compareByDescending<OpenRouterModelInfo> { it.isRecommended }
                    .thenByDescending { it.contextLength }
                    .thenBy { it.name.lowercase(Locale.US) }
            )
            .forEach { byId.putIfAbsent(it.id, it) }

        return byId.values.toList()
    }
}
