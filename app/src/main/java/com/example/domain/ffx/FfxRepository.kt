package com.example.domain.ffx

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Holds the 28 built-in My Pack presets plus user-imported FFX presets
 * persisted locally in app-private storage (no broad permissions required).
 */
class FfxRepository private constructor(private val appContext: Context?) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _savedImported = MutableStateFlow<List<FfxPreset>>(emptyList())
    val savedImported: StateFlow<List<FfxPreset>> = _savedImported.asStateFlow()

    private val _allPresets = MutableStateFlow<List<FfxPreset>>(LunaFfxMyPack.presets)
    val allPresets: StateFlow<List<FfxPreset>> = _allPresets.asStateFlow()

    private val storageFile: File?
        get() = appContext?.let { File(it.filesDir, FILE_NAME) }

    init {
        loadFromDisk()
    }

    fun saveImportedPreset(preset: FfxPreset) {
        val normalized = preset.copy(source = FfxPresetSource.IMPORTED)
        val updated = (_savedImported.value.filterNot { it.id == normalized.id } + normalized)
            .sortedByDescending { it.id }
        _savedImported.value = updated
        publish()
        persistToDisk(updated)
    }

    fun updatePreset(preset: FfxPreset) {
        if (preset.source == FfxPresetSource.IMPORTED) {
            val updated = _savedImported.value.map { if (it.id == preset.id) preset else it }
            _savedImported.value = updated
            persistToDisk(updated)
        }
        val current = _allPresets.value.map { if (it.id == preset.id) preset else it }
        _allPresets.value = current
    }

    fun deleteImportedPreset(presetId: String) {
        val updated = _savedImported.value.filterNot { it.id == presetId }
        _savedImported.value = updated
        publish()
        persistToDisk(updated)
    }

    fun findById(id: String): FfxPreset? = _allPresets.value.firstOrNull { it.id == id }

    private fun publish() {
        _allPresets.value = LunaFfxMyPack.presets + _savedImported.value
    }

    private fun loadFromDisk() {
        val file = storageFile ?: return
        if (!file.exists()) return
        try {
            val raw = file.readText(Charsets.UTF_8)
            val decoded = json.decodeFromString(ListSerializer(FfxPreset.serializer()), raw)
            _savedImported.value = decoded
            publish()
        } catch (_: Exception) {
            _savedImported.value = emptyList()
            publish()
        }
    }

    private fun persistToDisk(list: List<FfxPreset>) {
        val file = storageFile ?: return
        try {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(ListSerializer(FfxPreset.serializer()), list), Charsets.UTF_8)
            tmp.renameTo(file)
        } catch (_: Exception) {
            // Best-effort local persistence
        }
    }

    companion object {
        private const val FILE_NAME = "luna_saved_ffx_presets.json"

        @Volatile
        private var instance: FfxRepository? = null

        fun getInstance(context: Context): FfxRepository {
            return instance ?: synchronized(this) {
                instance ?: FfxRepository(context.applicationContext).also { instance = it }
            }
        }

        fun createInMemory(): FfxRepository = FfxRepository(null)
    }
}
