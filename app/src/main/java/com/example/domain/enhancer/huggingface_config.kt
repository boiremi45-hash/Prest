package com.example.domain.enhancer

import java.net.URI
import java.util.Locale

/**
 * Hugging Face Space & Model configuration for LUNA Enhancer Cloud AI.
 * API_TOKEN is empty by default — users enter their own token in
 * Settings > LUNA Enhancer > Hugging Face Token, stored encrypted via Keystore.
 */
@Suppress("ClassName", "ObjectPropertyName")
object huggingface_config {
    const val SPACE_ID: String = "akhaliq/Real-ESRGAN"
    const val MODEL_UPSCALE: String = "akhaliq/Real-ESRGAN"
    const val FALLBACK_UPSCALE_SPACE: String = "qingyunyang/Real-ESRGAN"
    const val MODEL_FACE: String = "akhaliq/GFPGAN"
    const val MODEL_RIFE: String = "hzwer/RIFE"
    const val API_TOKEN: String = ""

    const val HF_API_BASE_URL: String = "https://huggingface.co"
    const val HF_TOKENS_URL: String = "https://huggingface.co/settings/tokens"
    const val HF_INFERENCE_SR_URL: String =
        "https://router.huggingface.co/hf-inference/models/caidas/swin2SR-classical-sr-x2-64"

    const val MAX_CLOUD_DURATION_MS: Long = 60_000L
    const val MAX_CLOUD_DIMENSION: Int = 3840
    const val POLL_INTERVAL_MS: Long = 3_000L
    const val MAX_QUEUE_WAIT_MS: Long = 300_000L
    const val WAKE_POLL_INTERVAL_MS: Long = 5_000L
    const val WAKE_MAX_WAIT_MS: Long = 120_000L
    const val SLEEP_WAIT_MS: Long = 30_000L
    const val SLEEP_MAX_RETRIES: Int = 2
    const val MAX_SHORT_CLIP_FRAMES: Int = 48
    const val SHORT_CLIP_THRESHOLD_MS: Long = 2_500L
    const val LONG_CLIP_SAMPLE_INTERVAL_MS: Long = 500L

    private val SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
    private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /**
     * Converts a Hugging Face Space slug (e.g. "akhaliq/Real-ESRGAN") or verified
     * HTTPS Hugging Face Space URL into its canonical Gradio base URL.
     * Rejects non-HTTPS, IP literals, userinfo, and non-Hugging-Face hosts.
     */
    fun resolveSpaceBaseUrl(rawSpaceInput: String): Result<String> {
        val trimmed = rawSpaceInput.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Hugging Face Space cannot be empty"))
        }

        if (SLUG_REGEX.matches(trimmed) && !trimmed.startsWith("http", ignoreCase = true)) {
            val parts = trimmed.split('/')
            val owner = parts[0].lowercase(Locale.US).replace('_', '-')
            val space = parts[1].lowercase(Locale.US).replace('_', '-').replace('.', '-')
            if (owner.isBlank() || space.isBlank()) {
                return Result.failure(IllegalArgumentException("Invalid Space format. Use owner/space."))
            }
            return Result.success("https://$owner-$space.hf.space")
        }

        return runCatching {
            val uri = URI(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                throw IllegalArgumentException("Only HTTPS Hugging Face URLs are supported")
            }
            if (!uri.userInfo.isNullOrEmpty()) {
                throw IllegalArgumentException("Invalid Space URL credentials")
            }
            val host = uri.host?.lowercase(Locale.US)
                ?: throw IllegalArgumentException("Invalid Space URL host")
            if (IPV4_REGEX.matches(host) || host.contains(':') || host == "localhost") {
                throw IllegalArgumentException("Private or IP hosts are not allowed")
            }
            val isAllowedHost = host.endsWith(".hf.space") ||
                host == "huggingface.co" ||
                host.endsWith(".huggingface.co")
            if (!isAllowedHost) {
                throw IllegalArgumentException("Only Hugging Face domains (.hf.space / huggingface.co) are allowed")
            }
            if (host == "huggingface.co" || host == "www.huggingface.co") {
                val pathSegments = uri.path.trim('/').split('/').filter { it.isNotBlank() }
                val slug = if (pathSegments.size >= 3 && pathSegments[0] == "spaces") {
                    "${pathSegments[1]}/${pathSegments[2]}"
                } else if (pathSegments.size >= 2) {
                    "${pathSegments[0]}/${pathSegments[1]}"
                } else {
                    throw IllegalArgumentException("Use owner/space or https://huggingface.co/spaces/owner/space")
                }
                return@runCatching resolveSpaceBaseUrl(slug).getOrThrow()
            }
            "https://$host"
        }
    }

    /**
     * Validates a download/file URL returned by a Hugging Face Gradio Space.
     * Prevents SSRF by requiring HTTPS and a Hugging Face host.
     */
    fun validateHuggingFaceFileUrl(urlString: String): Result<String> {
        return runCatching {
            val uri = URI(urlString.trim())
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                throw IllegalArgumentException("Rejected non-HTTPS cloud result URL")
            }
            if (!uri.userInfo.isNullOrEmpty()) {
                throw IllegalArgumentException("Rejected URL containing userinfo")
            }
            val host = uri.host?.lowercase(Locale.US)
                ?: throw IllegalArgumentException("Missing host on cloud result URL")
            if (IPV4_REGEX.matches(host) || host.contains(':') || host == "localhost") {
                throw IllegalArgumentException("Rejected non-public host")
            }
            val allowed = host.endsWith(".hf.space") ||
                host == "huggingface.co" ||
                host.endsWith(".huggingface.co")
            if (!allowed) {
                throw IllegalArgumentException("Untrusted download host: $host")
            }
            uri.toString()
        }
    }

    /**
     * Masks an API token for safe UI display (e.g., "hf_****1234").
     * Never exposes the middle or full token.
     */
    fun maskToken(token: String?): String {
        val cleaned = token?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        val prefix = if (cleaned.startsWith("hf_")) "hf_" else ""
        val suffix = if (cleaned.length >= 4) cleaned.takeLast(4) else "****"
        return if (cleaned.length <= 6) {
            "${prefix}****"
        } else {
            "${prefix}****$suffix"
        }
    }
}
