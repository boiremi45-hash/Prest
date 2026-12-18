package com.example.domain.enhancer

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and persists the Hugging Face API token using Android Keystore (AES-256-GCM)
 * backed by SharedPreferences, alongside non-secret LUNA Enhancer settings and
 * enhanced project history. Never logs or returns raw tokens to UI telemetry.
 */
class SecureTokenStore(context: Context) {

    private val appContext = context.applicationContext
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val securePrefs = appContext.getSharedPreferences(PREF_SECURE_NAME, Context.MODE_PRIVATE)
    private val settingsPrefs = appContext.getSharedPreferences(PREF_SETTINGS_NAME, Context.MODE_PRIVATE)
    private val projectsFile = File(appContext.filesDir, "luna_enhancer_projects.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    private val _maskedToken = MutableStateFlow("")
    val maskedToken: StateFlow<String> = _maskedToken.asStateFlow()

    private val _hasToken = MutableStateFlow(securePrefs.contains(KEY_TOKEN_CIPHERTEXT))
    val hasToken: StateFlow<Boolean> = _hasToken.asStateFlow()

    private val _maskedGeminiKey = MutableStateFlow("")
    val maskedGeminiKey: StateFlow<String> = _maskedGeminiKey.asStateFlow()

    private val _hasGeminiKey = MutableStateFlow(securePrefs.contains(KEY_GEMINI_CIPHERTEXT))
    val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

    private val _settings = MutableStateFlow(loadAppSettings())
    val settings: StateFlow<EnhancerAppSettings> = _settings.asStateFlow()

    private val _projects = MutableStateFlow<List<EnhancedProjectRecord>>(emptyList())
    val projects: StateFlow<List<EnhancedProjectRecord>> = _projects.asStateFlow()

    init {
        ioScope.launch {
            val rawTok = getRawToken()
            _maskedToken.value = huggingface_config.maskToken(rawTok)
            _hasToken.value = !rawTok.isNullOrBlank()
            val rawGem = getRawGeminiKey()
            _maskedGeminiKey.value = maskApiKey(rawGem)
            _hasGeminiKey.value = !rawGem.isNullOrBlank()
            _projects.value = loadProjectsFromDisk()
        }
    }

    fun saveToken(rawToken: String): Result<String> {
        val cleaned = rawToken.trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Token cannot be empty"))
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            securePrefs.edit()
                .putString(KEY_TOKEN_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_TOKEN_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            val masked = huggingface_config.maskToken(cleaned)
            _maskedToken.value = masked
            _hasToken.value = true
            masked
        }
    }

    fun getRawToken(): String? {
        val cipherB64 = securePrefs.getString(KEY_TOKEN_CIPHERTEXT, null) ?: return null
        val ivB64 = securePrefs.getString(KEY_TOKEN_IV, null) ?: return null
        return decryptCipherText(cipherB64, ivB64)
    }

    fun deleteToken() {
        securePrefs.edit()
            .remove(KEY_TOKEN_CIPHERTEXT)
            .remove(KEY_TOKEN_IV)
            .apply()
        _maskedToken.value = ""
        _hasToken.value = false
    }

    fun saveGeminiKey(rawKey: String): Result<String> {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Gemini API key cannot be empty"))
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            securePrefs.edit()
                .putString(KEY_GEMINI_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_GEMINI_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            val masked = maskApiKey(cleaned)
            _maskedGeminiKey.value = masked
            _hasGeminiKey.value = true
            masked
        }
    }

    fun getRawGeminiKey(): String? {
        val cipherB64 = securePrefs.getString(KEY_GEMINI_CIPHERTEXT, null) ?: return null
        val ivB64 = securePrefs.getString(KEY_GEMINI_IV, null) ?: return null
        return decryptCipherText(cipherB64, ivB64)
    }

    fun deleteGeminiKey() {
        securePrefs.edit()
            .remove(KEY_GEMINI_CIPHERTEXT)
            .remove(KEY_GEMINI_IV)
            .apply()
        _maskedGeminiKey.value = ""
        _hasGeminiKey.value = false
    }

    private fun decryptCipherText(cipherB64: String, ivB64: String): String? {
        return runCatching {
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
            val key = getOrCreateAesKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun updateSettings(transform: (EnhancerAppSettings) -> EnhancerAppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        settingsPrefs.edit()
            .putString(KEY_MODE, updated.mode.name)
            .putString(KEY_SPACE_ID, updated.spaceId.trim().ifBlank { huggingface_config.SPACE_ID })
            .putString(KEY_CLOUD_MODEL, updated.cloudModel.name)
            .putBoolean(KEY_CHRISTMAS_THEME, updated.christmasThemeEnabled)
            .putBoolean(KEY_ANIMATED_BG, updated.animatedBackgroundEnabled)
            .putBoolean(KEY_REDUCE_MOTION, updated.reduceMotionEnabled)
            .putBoolean(KEY_SHOW_OPENING_ANIMATION, updated.showOpeningAnimation)
            .putString(KEY_OPENROUTER_MODEL, updated.selectedOpenRouterModelId.trim().ifBlank { "openrouter/free" })
            .putBoolean(KEY_AUTO_PRERENDER, updated.autoPreRenderEnabled)
            .putBoolean(KEY_PRERENDER_ALL_CLIPS, updated.preRenderAllClipsEnabled)
            .commit()
    }

    fun addProjectRecord(record: EnhancedProjectRecord) {
        synchronized(this) {
            val updated = (listOf(record) + _projects.value.filterNot { it.id == record.id }).take(100)
            _projects.value = updated
            saveProjectsToDisk(updated)
        }
    }

    fun deleteProjectRecord(projectId: String) {
        synchronized(this) {
            val target = _projects.value.firstOrNull { it.id == projectId }
            val updated = _projects.value.filterNot { it.id == projectId }
            _projects.value = updated
            saveProjectsToDisk(updated)
            target?.thumbnailPath?.let { path -> runCatching { File(path).delete() } }
            target?.enhancedUriString?.takeIf { it.startsWith("file://") }?.let { fileUri ->
                runCatching {
                    val path = android.net.Uri.parse(fileUri).path
                    if (path != null && path.contains("luna_enhancer")) {
                        File(path).delete()
                    }
                }
            }
        }
    }

    fun clearAllProjects() {
        synchronized(this) {
            _projects.value.forEach { record ->
                record.thumbnailPath?.let { runCatching { File(it).delete() } }
            }
            _projects.value = emptyList()
            runCatching { projectsFile.delete() }
        }
    }

    private fun loadMaskedToken(): String = huggingface_config.maskToken(getRawToken())

    private fun loadAppSettings(): EnhancerAppSettings {
        val mode = settingsPrefs.getString(KEY_MODE, null)?.let { raw ->
            runCatching { EnhancerComputeMode.valueOf(raw) }.getOrNull()
        } ?: EnhancerComputeMode.ON_DEVICE
        val space = settingsPrefs.getString(KEY_SPACE_ID, huggingface_config.SPACE_ID)
            ?.trim()?.ifBlank { huggingface_config.SPACE_ID } ?: huggingface_config.SPACE_ID
        val cloudModel = settingsPrefs.getString(KEY_CLOUD_MODEL, null)?.let { raw ->
            runCatching { CloudModelChoice.valueOf(raw) }.getOrNull()
        } ?: CloudModelChoice.AUTO
        val christmasTheme = settingsPrefs.getBoolean(KEY_CHRISTMAS_THEME, true)
        val animatedBg = settingsPrefs.getBoolean(KEY_ANIMATED_BG, true)
        val reduceMotion = settingsPrefs.getBoolean(KEY_REDUCE_MOTION, false)
        val showOpening = settingsPrefs.getBoolean(KEY_SHOW_OPENING_ANIMATION, true)
        val openRouterModel = settingsPrefs.getString(KEY_OPENROUTER_MODEL, "openrouter/free")
            ?.trim()?.ifBlank { "openrouter/free" } ?: "openrouter/free"
        val autoPreRender = settingsPrefs.getBoolean(KEY_AUTO_PRERENDER, false)
        val preRenderAllClips = settingsPrefs.getBoolean(KEY_PRERENDER_ALL_CLIPS, false)
        return EnhancerAppSettings(
            mode = mode,
            spaceId = space,
            cloudModel = cloudModel,
            christmasThemeEnabled = christmasTheme,
            animatedBackgroundEnabled = animatedBg,
            reduceMotionEnabled = reduceMotion,
            showOpeningAnimation = showOpening,
            selectedOpenRouterModelId = openRouterModel,
            autoPreRenderEnabled = autoPreRender,
            preRenderAllClipsEnabled = preRenderAllClips,
        )
    }

    private fun loadProjectsFromDisk(): List<EnhancedProjectRecord> {
        if (!projectsFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<EnhancedProjectRecord>>(projectsFile.readText())
        }.getOrElse { emptyList() }
    }

    private fun saveProjectsToDisk(list: List<EnhancedProjectRecord>) {
        runCatching {
            projectsFile.parentFile?.mkdirs()
            projectsFile.writeText(json.encodeToString(list))
        }
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "luna_hf_token_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128

        private const val PREF_SECURE_NAME = "luna_enhancer_secure_prefs"
        private const val PREF_SETTINGS_NAME = "luna_enhancer_prefs"
        private const val KEY_TOKEN_CIPHERTEXT = "hf_token_cipher"
        private const val KEY_TOKEN_IV = "hf_token_iv"
        private const val KEY_GEMINI_CIPHERTEXT = "gemini_api_key_cipher"
        private const val KEY_GEMINI_IV = "gemini_api_key_iv"
        private const val KEY_MODE = "enhancer_mode"
        private const val KEY_SPACE_ID = "enhancer_space_id"
        private const val KEY_CLOUD_MODEL = "enhancer_cloud_model"
        private const val KEY_CHRISTMAS_THEME = "home_christmas_theme_enabled"
        private const val KEY_ANIMATED_BG = "home_animated_background_enabled"
        private const val KEY_REDUCE_MOTION = "home_reduce_motion_enabled"
        private const val KEY_SHOW_OPENING_ANIMATION = "app_show_opening_animation"
        private const val KEY_OPENROUTER_MODEL = "ai_openrouter_selected_model"
        private const val KEY_AUTO_PRERENDER = "editor_auto_prerender_enabled"
        private const val KEY_PRERENDER_ALL_CLIPS = "editor_prerender_all_clips"

        const val GEMINI_API_KEYS_URL = "https://aistudio.google.com/apikey"

        fun maskApiKey(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            if (trimmed.length <= 8) return "****"
            return "${trimmed.take(4)}****${trimmed.takeLast(4)}"
        }
    }
}
