package com.example.domain.video

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.math.abs

@Serializable
enum class DynamicEffectMode(val label: String) {
    COMPOSITE("Composite Recipe"),
    CUSTOM_GLSL("Custom GPU Shader"),
}

@Serializable
data class CompositeLayerTemplate(
    val shaderKey: String,
    val name: String = "",
    val intensity: Float = 0.7f,
    val p1: Float = 0.5f,
    val p2: Float = 0.5f,
    val p3: Float = 0.5f,
    val p4: Float = 0.5f,
)

/**
 * Policy-safe, data-driven runtime effect extension registered by LUNA's AI XML interpreter.
 * Uses validated GLES 2.0 fragment shaders or declarative composite recipes of built-in effects
 * — never loads executable `.dex`, `.jar`, `.so`, or `.apk` code.
 */
@Serializable
data class DynamicEffectExtension(
    val id: String,
    val name: String,
    val description: String = "",
    val matchedXmlIds: List<String> = emptyList(),
    val mode: DynamicEffectMode = DynamicEffectMode.COMPOSITE,
    val glslBody: String = "",
    val fallbackShaderKey: String = "dreamland",
    val compositeLayers: List<CompositeLayerTemplate> = emptyList(),
    val ccAdjustments: Map<String, Float> = emptyMap(),
    val defaultIntensity: Float = 0.75f,
    val defaultP1: Float = 0.5f,
    val defaultP2: Float = 0.5f,
    val defaultP3: Float = 0.5f,
    val defaultP4: Float = 0.5f,
    val createdByModel: String = "openrouter/free",
    val createdAtMs: Long = 0L,
    val validationNote: String? = null,
) {
    fun shaderKey(): String = "$EXT_PREFIX$id"

    fun contentHash(): String = "${mode.name}|${glslBody.hashCode()}|${fallbackShaderKey}|${compositeLayers.hashCode()}"

    companion object {
        const val EXT_PREFIX = "ext:"

        fun sanitizeId(raw: String): String {
            val cleaned = raw.lowercase(Locale.US)
                .removePrefix(EXT_PREFIX)
                .replace(Regex("[^a-z0-9_]+"), "_")
                .trim('_')
                .take(40)
            return cleaned.ifBlank { "custom_fx_${System.currentTimeMillis() % 100_000}" }
        }
    }
}

/**
 * Strictly validates AI-generated GLSL ES 2.0 fragment shader snippets before compilation or storage.
 * Enforces bounded iteration counts, forbids preprocessor directives and unbounded loops, and
 * embeds approved snippets inside a fixed sandboxed GLES 2.0 template.
 */
object GlslShaderValidator {

    const val MAX_BODY_CHARS = 4_000
    private const val MAX_FOR_LOOPS = 2
    private const val MAX_LOOP_ITERATIONS = 24
    private const val MAX_TEXTURE_CALLS = 20

    private val FORBIDDEN_PATTERNS = listOf(
        Regex("#") to "Preprocessor directives (#) are not allowed",
        Regex("\\bwhile\\b") to "'while' loops are forbidden (use bounded 'for' loops)",
        Regex("\\bdo\\b") to "'do-while' loops are forbidden",
        Regex("\\bgoto\\b") to "'goto' is forbidden",
        Regex("\\basm\\b") to "'asm' is forbidden",
        Regex("\\bstruct\\b") to "'struct' declarations are forbidden inside snippets",
        Regex("\\bunion\\b") to "'union' is forbidden",
        Regex("\\benum\\b") to "'enum' is forbidden",
        Regex("\\bsampler3D\\b") to "sampler3D is not supported",
        Regex("\\bsamplerCube\\b") to "samplerCube is not supported",
        Regex("\\bsamplerExternalOES\\b") to "External samplers are not supported",
        Regex("\\buniform\\b") to "Do not declare uniforms (use provided uIntensity, uTimeSec, uP1..uP4)",
        Regex("\\battribute\\b") to "Do not declare attributes",
        Regex("\\bvarying\\b") to "Do not declare varyings",
        Regex("\\bprecision\\b") to "Do not declare precision qualifiers",
        Regex("\\bdiscard\\b") to "'discard' is forbidden in LUNA effect passes",
        Regex("\\breturn\\b") to "'return' is forbidden in snippet body",
        Regex("\\bgl_FragColor\\b") to "Assign 'color' (vec3) and 'alpha' (float) instead of gl_FragColor",
        Regex("__") to "Reserved double-underscore identifiers are not allowed",
    )

    private val FOR_HEADER_REGEX = Regex("\\bfor\\s*\\(([^;]*);([^;]*);([^)]*)\\)")
    private val INIT_CONST_REGEX = Regex("""^\s*(?:int|float)\s+([a-zA-Z_][a-zA-Z0-9_]*)\s*=\s*(-?\d+(?:\.\d+)?)\s*$""")
    private val COND_CONST_REGEX = Regex("""^\s*([a-zA-Z_][a-zA-Z0-9_]*)\s*(<=|<|>=|>)\s*(-?\d+(?:\.\d+)?)\s*$""")
    private val STEP_CONST_REGEX = Regex("""^\s*(?:\+\+\s*([a-zA-Z_][a-zA-Z0-9_]*)|--\s*([a-zA-Z_][a-zA-Z0-9_]*)|([a-zA-Z_][a-zA-Z0-9_]*)\s*(?:\+\+|--|[+\-]=\s*(\d+(?:\.\d+)?)))\s*$""")
    private val ASSIGN_OUTPUT_REGEX = Regex("""\b(color|sUv|alpha)(?:\.[rgbaxyzwstpq]{1,4})?\s*[+\-*/]?=""")
    private val TEX_CALL_REGEX = Regex("""\b(?:texture2D|sampleTex)\s*\(""")
    private val MAIN_WRAPPER_REGEX = Regex("""^\s*void\s+main\s*\(\s*(?:void)?\s*\)\s*\{([\s\S]*)\}\s*$""")

    fun validateBody(rawBody: String): Result<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("GLSL snippet is empty"))
        }
        if (trimmed.contains('\u0000')) {
            return Result.failure(IllegalArgumentException("GLSL snippet contains null byte"))
        }
        if (trimmed.length > MAX_BODY_CHARS) {
            return Result.failure(IllegalArgumentException("GLSL snippet exceeds $MAX_BODY_CHARS characters"))
        }

        // Unwrap accidental `void main() { ... }` wrapper cleanly
        val unwrapped = MAIN_WRAPPER_REGEX.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.trim() ?: trimmed
        if (unwrapped.isEmpty()) {
            return Result.failure(IllegalArgumentException("GLSL snippet body is empty"))
        }

        val stripped = stripComments(unwrapped)
        for ((pattern, reason) in FORBIDDEN_PATTERNS) {
            if (pattern.containsMatchIn(stripped)) {
                return Result.failure(IllegalArgumentException(reason))
            }
        }
        if (Regex("\\bvoid\\s+main\\b").containsMatchIn(stripped)) {
            return Result.failure(IllegalArgumentException("Nested main() is not allowed"))
        }
        if (!hasBalancedDelimiters(stripped)) {
            return Result.failure(IllegalArgumentException("Unbalanced braces or parentheses in GLSL snippet"))
        }

        // Validate every `for` loop is strictly bounded by literal constants
        val totalForKeywords = Regex("\\bfor\\b").findAll(stripped).count()
        val parsedForMatches = FOR_HEADER_REGEX.findAll(stripped).toList()
        if (totalForKeywords != parsedForMatches.size) {
            return Result.failure(IllegalArgumentException("Malformed 'for' loop header"))
        }
        if (parsedForMatches.size > MAX_FOR_LOOPS) {
            return Result.failure(IllegalArgumentException("At most $MAX_FOR_LOOPS 'for' loops are allowed"))
        }
        for (m in parsedForMatches) {
            val init = INIT_CONST_REGEX.matchEntire(m.groupValues[1])
                ?: return Result.failure(IllegalArgumentException("Loop initializer must use a literal constant"))
            val cond = COND_CONST_REGEX.matchEntire(m.groupValues[2])
                ?: return Result.failure(IllegalArgumentException("Loop condition must compare against a literal constant"))
            val step = STEP_CONST_REGEX.matchEntire(m.groupValues[3])
                ?: return Result.failure(IllegalArgumentException("Loop step must increment/decrement by a constant"))

            val varName = init.groupValues[1]
            val startVal = init.groupValues[2].toDoubleOrNull()
                ?: return Result.failure(IllegalArgumentException("Invalid loop start"))
            val condVar = cond.groupValues[1]
            val op = cond.groupValues[2]
            val endVal = cond.groupValues[3].toDoubleOrNull()
                ?: return Result.failure(IllegalArgumentException("Invalid loop bound"))
            val stepVar = step.groupValues[1].ifEmpty { step.groupValues[2].ifEmpty { step.groupValues[3] } }
            val stepDelta = step.groupValues[4].toDoubleOrNull() ?: 1.0
            val isDecrement = m.groupValues[3].contains("--") || m.groupValues[3].contains("-=")

            if (condVar != varName || stepVar != varName) {
                return Result.failure(IllegalArgumentException("Loop variable must match across init/cond/step"))
            }
            if (stepDelta <= 0.0) {
                return Result.failure(IllegalArgumentException("Loop step must be non-zero"))
            }
            if (abs(startVal) > MAX_LOOP_ITERATIONS || abs(endVal) > MAX_LOOP_ITERATIONS) {
                return Result.failure(IllegalArgumentException("Loop bounds must stay within -$MAX_LOOP_ITERATIONS..$MAX_LOOP_ITERATIONS"))
            }
            val validDirection = when (op) {
                "<", "<=" -> !isDecrement && endVal >= startVal
                ">", ">=" -> isDecrement && startVal >= endVal
                else -> false
            }
            if (!validDirection) {
                return Result.failure(IllegalArgumentException("Loop direction must converge toward its bound"))
            }
            val span = abs(endVal - startVal) + if (op.endsWith("=")) 1.0 else 0.0
            val iterations = kotlin.math.ceil(span / stepDelta).toInt()
            if (iterations > MAX_LOOP_ITERATIONS) {
                return Result.failure(IllegalArgumentException("Loop exceeds maximum $MAX_LOOP_ITERATIONS iterations"))
            }
        }

        val texCalls = TEX_CALL_REGEX.findAll(stripped).count()
        if (texCalls > MAX_TEXTURE_CALLS) {
            return Result.failure(IllegalArgumentException("Too many texture samples ($texCalls > $MAX_TEXTURE_CALLS)"))
        }

        if (!ASSIGN_OUTPUT_REGEX.containsMatchIn(stripped)) {
            return Result.failure(IllegalArgumentException("GLSL snippet must modify 'color', 'sUv', or 'alpha'"))
        }

        return Result.success(unwrapped)
    }

    fun buildFragmentShader(validatedBody: String): String = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uTexelSize;
uniform float uTimeSec;
uniform float uIntensity;
uniform float uP1;
uniform float uP2;
uniform float uP3;
uniform float uP4;
varying vec2 vTexSamplingCoord;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise2d(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

mat2 rot2(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

vec4 sampleTex(vec2 p) {
    return texture2D(uTexSampler, clamp(p, 0.001, 0.999));
}

void main() {
    vec2 uv = vTexSamplingCoord;
    vec2 sUv = uv;
    float fxI = clamp(uIntensity, 0.0, 1.0);
    vec4 base = sampleTex(sUv);
    vec3 color = base.rgb;
    float alpha = base.a;
    if (fxI > 0.005) {
        $validatedBody
    }
    float safeAlpha = clamp(alpha, 0.0, 1.0);
    gl_FragColor = vec4(clamp(color, 0.0, 1.0) * safeAlpha, safeAlpha);
}
""".trimIndent()

    private fun stripComments(src: String): String =
        src.replace(Regex("/\\*[\\s\\S]*?\\*/"), " ")
            .replace(Regex("//[^\\n]*"), " ")

    private fun hasBalancedDelimiters(src: String): Boolean {
        var braces = 0
        var parens = 0
        var brackets = 0
        for (ch in src) {
            when (ch) {
                '{' -> braces++
                '}' -> { braces--; if (braces < 0) return false }
                '(' -> parens++
                ')' -> { parens--; if (parens < 0) return false }
                '[' -> brackets++
                ']' -> { brackets--; if (brackets < 0) return false }
            }
        }
        return braces == 0 && parens == 0 && brackets == 0
    }
}

/**
 * Local JSON-backed registry of AI-installed LUNA Runtime Effect Extensions.
 * Stored strictly inside `context.filesDir/luna_dynamic_effects.json`.
 */
object LunaDynamicEffectRegistry {

    private const val TAG = "LunaDynamicEffects"
    private const val FILE_NAME = "luna_dynamic_effects.json"
    private const val MAX_EXTENSIONS = 64

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    @Volatile
    private var storageFile: File? = null

    @Volatile
    private var initialized = false

    private val _extensions = MutableStateFlow<List<DynamicEffectExtension>>(emptyList())
    val extensions: StateFlow<List<DynamicEffectExtension>> = _extensions.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            storageFile = file
            _extensions.value = loadFromDisk(file)
            initialized = true
        }
    }

    fun registerExtension(ext: DynamicEffectExtension): DynamicEffectExtension {
        val normalized = normalizeExtension(ext)
        synchronized(this) {
            val updated = (listOf(normalized) + _extensions.value.filterNot { it.id == normalized.id })
                .take(MAX_EXTENSIONS)
            _extensions.value = updated
            saveToDisk(updated)
        }
        return normalized
    }

    fun registerAll(list: List<DynamicEffectExtension>): List<DynamicEffectExtension> {
        if (list.isEmpty()) return emptyList()
        val normalizedList = list.map { normalizeExtension(it) }
        synchronized(this) {
            val map = linkedMapOf<String, DynamicEffectExtension>()
            normalizedList.forEach { map[it.id] = it }
            _extensions.value.forEach { map.putIfAbsent(it.id, it) }
            val updated = map.values.take(MAX_EXTENSIONS)
            _extensions.value = updated
            saveToDisk(updated)
        }
        return normalizedList
    }

    fun removeExtension(id: String) {
        val cleanId = DynamicEffectExtension.sanitizeId(id)
        synchronized(this) {
            val updated = _extensions.value.filterNot { it.id == cleanId || it.id == id }
            _extensions.value = updated
            saveToDisk(updated)
        }
    }

    fun findByShaderKey(shaderKey: String): DynamicEffectExtension? {
        val clean = shaderKey.trim()
        if (!clean.startsWith(DynamicEffectExtension.EXT_PREFIX)) return null
        val id = clean.removePrefix(DynamicEffectExtension.EXT_PREFIX)
        return _extensions.value.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    fun findByXmlEffectId(rawEffectId: String): DynamicEffectExtension? {
        val needle = rawEffectId.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return null
        return _extensions.value.firstOrNull { ext ->
            ext.matchedXmlIds.any { xmlId ->
                val norm = xmlId.trim().lowercase(Locale.US)
                norm.isNotEmpty() && (needle == norm || needle.contains(norm) || norm.contains(needle))
            } || ext.id.equals(needle, ignoreCase = true) || ext.name.equals(needle, ignoreCase = true)
        }
    }

    fun normalizeExtension(ext: DynamicEffectExtension): DynamicEffectExtension {
        val safeId = DynamicEffectExtension.sanitizeId(ext.id.ifBlank { ext.name })
        val safeName = ext.name.trim().ifBlank { safeId.replace('_', ' ') }.take(48)
        val safeMatched = ext.matchedXmlIds
            .map { it.trim().take(120) }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(12)
        val safeFallback = ext.fallbackShaderKey.trim().ifBlank { "dreamland" }
        val base = ext.copy(
            id = safeId,
            name = safeName,
            description = ext.description.trim().take(200),
            matchedXmlIds = safeMatched,
            fallbackShaderKey = safeFallback,
            defaultIntensity = ext.defaultIntensity.coerceIn(0.05f, 1.0f),
            defaultP1 = ext.defaultP1.coerceIn(0f, 1f),
            defaultP2 = ext.defaultP2.coerceIn(0f, 1f),
            defaultP3 = ext.defaultP3.coerceIn(0f, 1f),
            defaultP4 = ext.defaultP4.coerceIn(0f, 1f),
            createdAtMs = if (ext.createdAtMs > 0L) ext.createdAtMs else System.currentTimeMillis(),
        )
        if (base.mode == DynamicEffectMode.CUSTOM_GLSL) {
            val check = GlslShaderValidator.validateBody(base.glslBody)
            return if (check.isSuccess) {
                base.copy(glslBody = check.getOrThrow(), validationNote = null)
            } else {
                val reason = check.exceptionOrNull()?.message ?: "Shader validation failed"
                val fallbackComposite = base.compositeLayers.ifEmpty {
                    listOf(
                        CompositeLayerTemplate(
                            shaderKey = safeFallback,
                            name = safeName,
                            intensity = base.defaultIntensity,
                            p1 = base.defaultP1,
                            p2 = base.defaultP2,
                        )
                    )
                }
                base.copy(
                    mode = DynamicEffectMode.COMPOSITE,
                    glslBody = "",
                    compositeLayers = fallbackComposite,
                    validationNote = "Downgraded to composite fallback ($reason)",
                )
            }
        }
        return base
    }

    internal fun resetForTest() {
        synchronized(this) {
            storageFile = null
            initialized = false
            _extensions.value = emptyList()
        }
    }

    private fun loadFromDisk(file: File): List<DynamicEffectExtension> {
        if (!file.exists()) return emptyList()
        return runCatching {
            jsonCodec.decodeFromString<List<DynamicEffectExtension>>(file.readText())
                .map { normalizeExtension(it) }
        }.getOrElse { err ->
            runCatching { Log.w(TAG, "Failed loading dynamic extensions: ${err.message}") }
            emptyList()
        }
    }

    private fun saveToDisk(list: List<DynamicEffectExtension>) {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(jsonCodec.encodeToString(list))
        }.onFailure { err ->
            runCatching { Log.w(TAG, "Failed saving dynamic extensions: ${err.message}") }
        }
    }
}
