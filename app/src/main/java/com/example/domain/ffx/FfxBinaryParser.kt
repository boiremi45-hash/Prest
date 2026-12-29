package com.example.domain.ffx

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.abs

/**
 * Pure-Kotlin binary RIFX/FaFX preset reader.
 * Reads effect order, parameter names/values (cdat big-endian IEEE-754 doubles),
 * and keyframe records (ldat 48-byte structs) directly as data with zero code loading.
 */
object FfxBinaryParser {

    const val UNREADABLE_MESSAGE =
        "I could not read this FFX. Try exporting from After Effects 2020+."

    private const val MAX_ENTRY_BYTES = 12 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 64

    fun parseBytes(bytes: ByteArray, fileName: String): FfxParseResult {
        if (bytes.size < 24 || bytes.size > MAX_ENTRY_BYTES) {
            return FfxParseResult.Error(UNREADABLE_MESSAGE)
        }
        val magic = String(bytes, 0, 4, Charsets.ISO_8859_1)
        if (magic != "RIFX") {
            return FfxParseResult.Error(UNREADABLE_MESSAGE)
        }
        val form = String(bytes, 8, 4, Charsets.ISO_8859_1)
        if (form != "FaFX" && form != "FXTC" && form != "Egg!") {
            return FfxParseResult.Error(UNREADABLE_MESSAGE)
        }

        val rifxSize = readUInt32BE(bytes, 4).toLong()
        val endBound = minOf(bytes.size.toLong(), 8L + rifxSize).toInt()
        if (endBound <= 12) {
            return FfxParseResult.Error(UNREADABLE_MESSAGE)
        }

        val displayNames = mutableListOf<String>()
        val rawEffects = mutableListOf<RawEffect>()
        val defCache = mutableMapOf<String, List<Pair<String, Int>>>()

        parseChunks(bytes, 12, endBound) { tag, ps, pe ->
            if (tag == "LIST" && pe - ps >= 4 && readTag(bytes, ps) == "besc") {
                parseChunks(bytes, ps + 4, pe) { t2, p2s, p2e ->
                    when (t2) {
                        "tdsn" -> {
                            val nm = readUtf8Chunk(bytes, p2s, p2e).trim()
                            if (nm.isNotBlank()) displayNames.add(nm)
                        }
                        "LIST" -> {
                            if (p2e - p2s >= 4 && readTag(bytes, p2s) == "sspc") {
                                val parsed = parseSspc(bytes, p2s + 4, p2e, defCache)
                                val display = displayNames.getOrNull(rawEffects.size) ?: parsed.fnam
                                rawEffects.add(parsed.copy(displayName = display))
                            }
                        }
                    }
                }
            }
        }

        if (rawEffects.isEmpty()) {
            // Fallback: scan printable tdmn strings for real effect identifiers
            val fallbackNames = scanFallbackEffectNames(bytes, endBound)
            if (fallbackNames.isEmpty()) {
                return FfxParseResult.Error(UNREADABLE_MESSAGE)
            }
            fallbackNames.forEach { fn ->
                rawEffects.add(RawEffect(displayName = fn, fnam = fn, params = emptyList()))
            }
        }

        val effectNodes = mutableListOf<FfxEffectNode>()
        var totalKeyframes = 0
        var hasTwixtor = false
        var hasShake = false
        var hasColorPlugin = false
        var hasScaleOrOpacityTransition = false
        var hasCircleOrExposureTransition = false
        var hasTransformKeyframes = false
        val warnings = mutableListOf<String>()

        rawEffects.forEach { raw ->
            val node = mapRawEffectToLuna(raw)
            effectNodes.add(node)
            totalKeyframes += node.parameters.sumOf { it.keyframes.size }
            if (node.isApproximated && node.approximationNote.isNotBlank()) {
                warnings.add("Approximated: ${raw.displayName} → ${node.mappedLunaEngine}")
            }
            val lower = "${raw.displayName} ${raw.fnam}".lowercase(Locale.US)
            when {
                lower.contains("twixtor") || lower.contains("naiox") -> hasTwixtor = true
                lower.contains("shake") || lower.contains("twitch") -> hasShake = true
                lower.contains("look") || lower.contains("curve") || lower.contains("sharpen") ||
                    lower.contains("glow") || lower.contains("hue") || lower.contains("unsharp") ||
                    lower.contains("filmdamage") || lower.contains("mathops") || lower.contains("gradient") ||
                    lower.contains("brightness") -> hasColorPlugin = true
                lower.contains("circle") || lower.contains("transition") || lower.contains("wipe") -> {
                    hasCircleOrExposureTransition = true
                }
                lower.contains("transform") && node.parameters.any { it.keyframes.isNotEmpty() } -> {
                    hasTransformKeyframes = true
                }
                lower.contains("exposure") && node.parameters.any { it.keyframes.isNotEmpty() } -> {
                    hasScaleOrOpacityTransition = true
                }
            }
        }

        val fileLower = fileName.lowercase(Locale.US)
        val hasReverseHint = fileLower.contains("reverse") || hasTwixtor
        val detectedType = when {
            hasTwixtor || (hasTransformKeyframes && !hasColorPlugin) ||
                (hasReverseHint && !fileLower.contains("cc")) -> FfxPresetType.REVERSE
            hasCircleOrExposureTransition || (fileLower.contains("transition") && !hasTwixtor) ||
                (hasScaleOrOpacityTransition && !hasShake && !hasColorPlugin) -> FfxPresetType.TRANSITION
            hasShake && !hasColorPlugin && !hasTwixtor -> FfxPresetType.SHAKE
            hasColorPlugin -> FfxPresetType.CC
            hasShake -> FfxPresetType.SHAKE
            else -> FfxPresetType.CC
        }

        val foundList = rawEffects.map { it.displayName }.distinct().take(6).joinToString(", ")
        val reasoning = "I found: $foundList. So this is a ${detectedType.badge} preset."

        val cleanName = fileName
            .substringAfterLast('/')
            .removeSuffix(".ffx")
            .removeSuffix(".FFX")
            .replace("%20", " ")
            .trim()
            .ifBlank { "Imported FFX" }

        val palette = when (detectedType) {
            FfxPresetType.REVERSE -> Triple(0xFF1F2A44L, 0xFF7B61FFL, 0xFF33E8C8L)
            FfxPresetType.CC -> Triple(0xFF282E3AL, 0xFF33E8C8L, 0xFFF2C94CL)
            FfxPresetType.SHAKE -> Triple(0xFF2B2138L, 0xFFFF6B6BL, 0xFFFFB86CL)
            FfxPresetType.TRANSITION -> Triple(0xFF1C2D3AL, 0xFF4F8FFFL, 0xFF33E8C8L)
        }

        val preset = FfxPreset(
            id = "imported_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            fileName = fileName.substringAfterLast('/'),
            type = detectedType,
            source = FfxPresetSource.IMPORTED,
            reasoning = reasoning,
            summary = "${effectNodes.size} effects • $totalKeyframes keyframes",
            effects = effectNodes,
            fitToClip = detectedType == FfxPresetType.REVERSE,
            enableReverse = detectedType == FfxPresetType.REVERSE && hasTwixtor,
            enableFrameBlend = detectedType == FfxPresetType.REVERSE,
            isEnabled = true,
            color = deriveColorFromEffects(effectNodes, detectedType),
            beforeTintArgb = palette.first,
            afterTintArgb = palette.second,
            afterAccentArgb = palette.third,
            originalSizeBytes = bytes.size,
            parsedKeyframeCount = totalKeyframes,
        )

        return FfxParseResult.Success(preset = preset, warnings = warnings.distinct())
    }

    /**
     * Parses a ZIP archive containing one or more `.ffx` files.
     * Guarded against Zip Slip path traversal and oversized entries.
     */
    fun parseZipBytes(zipBytes: ByteArray): FfxParseResult {
        val presets = mutableListOf<FfxPreset>()
        val failures = mutableListOf<Pair<String, String>>()
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var entryCount = 0
                while (entryCount < MAX_ZIP_ENTRIES) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name ?: continue
                    if (entry.isDirectory || rawName.startsWith("__MACOSX/")) {
                        zis.closeEntry()
                        continue
                    }
                    // Zip Slip guard: strip directory traversal components completely
                    val safeName = rawName.replace('\\', '/').substringAfterLast('/').trim()
                    if (safeName.isBlank() || safeName.contains("..") || !safeName.lowercase(Locale.US).endsWith(".ffx")) {
                        zis.closeEntry()
                        continue
                    }
                    entryCount++
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    var overflow = false
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_ENTRY_BYTES) {
                            overflow = true
                            break
                        }
                        out.write(buf, 0, n)
                    }
                    zis.closeEntry()
                    if (overflow) {
                        failures.add(safeName to UNREADABLE_MESSAGE)
                        continue
                    }
                    when (val res = parseBytes(out.toByteArray(), safeName)) {
                        is FfxParseResult.Success -> presets.add(res.preset)
                        is FfxParseResult.Error -> failures.add(safeName to res.message)
                        is FfxParseResult.BatchSuccess -> presets.addAll(res.presets)
                    }
                }
            }
        } catch (_: Exception) {
            return FfxParseResult.Error(UNREADABLE_MESSAGE)
        }
        return if (presets.isEmpty()) {
            FfxParseResult.Error(UNREADABLE_MESSAGE)
        } else {
            FfxParseResult.BatchSuccess(presets = presets, failedFiles = failures)
        }
    }

    private data class RawParam(
        val name: String,
        val matchName: String,
        val doubleValues: List<Double>,
        val keyframes: List<FfxKeyframe>,
    )

    private data class RawEffect(
        val displayName: String,
        val fnam: String,
        val params: List<RawParam>,
    )

    private fun parseSspc(
        bytes: ByteArray,
        start: Int,
        end: Int,
        defCache: MutableMap<String, List<Pair<String, Int>>>,
    ): RawEffect {
        var fnam = ""
        val defs = mutableListOf<Pair<String, Int>>()
        val tdgpEntries = mutableListOf<Triple<String, List<Double>, List<FfxKeyframe>>>()

        parseChunks(bytes, start, end) { tag, ps, pe ->
            when (tag) {
                "fnam" -> fnam = readUtf8Chunk(bytes, ps, pe).trim()
                "LIST" -> {
                    if (pe - ps >= 4) {
                        when (readTag(bytes, ps)) {
                            "parT" -> {
                                parseChunks(bytes, ps + 4, pe) { t2, p2s, p2e ->
                                    if (t2 == "pard" && p2e - p2s >= 48) {
                                        val pType = readUInt32BE(bytes, p2s + 12)
                                        val pName = readCString(bytes, p2s + 16, minOf(p2e, p2s + 48)).trim()
                                        defs.add(pName to pType)
                                    }
                                }
                            }
                            "tdgp" -> {
                                var curMn = ""
                                parseChunks(bytes, ps + 4, pe) { t2, p2s, p2e ->
                                    if (t2 == "tdmn") {
                                        curMn = readCString(bytes, p2s, p2e).trim()
                                    } else if (t2 == "LIST" && p2e - p2s >= 4 && readTag(bytes, p2s) == "tdbs") {
                                        val doubles = mutableListOf<Double>()
                                        val kfs = mutableListOf<FfxKeyframe>()
                                        parseChunks(bytes, p2s + 4, p2e) { t3, p3s, p3e ->
                                            if (t3 == "cdat") {
                                                val len = p3e - p3s
                                                if (len >= 8 && len % 8 == 0) {
                                                    val count = minOf(len / 8, 4)
                                                    for (k in 0 until count) {
                                                        val v = readDoubleBE(bytes, p3s + k * 8)
                                                        if (v.isFinite() && abs(v) < 1e9) {
                                                            doubles.add(v)
                                                        }
                                                    }
                                                }
                                            } else if (t3 == "LIST" && p3e - p3s >= 4 && readTag(bytes, p3s) == "list") {
                                                parseChunks(bytes, p3s + 4, p3e) { t4, p4s, p4e ->
                                                    if (t4 == "ldat") {
                                                        kfs.addAll(decodeLdatKeyframes(bytes, p4s, p4e))
                                                    }
                                                }
                                            }
                                        }
                                        tdgpEntries.add(Triple(curMn, doubles, kfs))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val resolvedDefs = if (defs.isNotEmpty()) {
            if (fnam.isNotBlank()) defCache[fnam] = defs
            defs
        } else {
            defCache[fnam].orEmpty()
        }

        val params = tdgpEntries.mapIndexed { idx, (mn, doubles, kfs) ->
            val label = resolvedDefs.getOrNull(idx)?.first?.takeIf { it.isNotBlank() } ?: mn
            RawParam(name = label, matchName = mn, doubleValues = doubles, keyframes = kfs)
        }
        return RawEffect(displayName = fnam.ifBlank { "Effect" }, fnam = fnam.ifBlank { "Effect" }, params = params)
    }

    private fun decodeLdatKeyframes(bytes: ByteArray, start: Int, end: Int): List<FfxKeyframe> {
        val len = end - start
        if (len < 48 || len % 48 != 0) return emptyList()
        val raw = mutableListOf<Pair<Long, Float>>()
        val interps = mutableListOf<String>()
        val count = minOf(len / 48, 32)
        for (i in 0 until count) {
            val base = start + i * 48
            val tick = readUInt32BE(bytes, base).toLong() and 0xFFFFFFFFL
            // Guard unsigned wrap on negative start tick
            val signedTick = if (tick > 0x80000000L) tick - 0x100000000L else tick
            val value = readDoubleBE(bytes, base + 8)
            val interpByte = bytes[base + 4].toInt() and 0xFF
            val interp = when (interpByte) {
                0x00 -> "linear"
                0x02 -> "bezier"
                else -> "bezier"
            }
            if (value.isFinite() && abs(value) < 1e7) {
                raw.add(signedTick to value.toFloat())
                interps.add(interp)
            }
        }
        if (raw.isEmpty()) return emptyList()
        val minT = raw.minOf { it.first }
        val maxT = raw.maxOf { it.first }
        val span = (maxT - minT).coerceAtLeast(1L).toFloat()
        return raw.mapIndexed { idx, (t, v) ->
            FfxKeyframe(
                timeNorm = if (raw.size == 1) 0f else ((t - minT).toFloat() / span).coerceIn(0f, 1f),
                value = v,
                interpolation = interps[idx],
            )
        }
    }

    private fun mapRawEffectToLuna(raw: RawEffect): FfxEffectNode {
        val lower = "${raw.displayName} ${raw.fnam}".lowercase(Locale.US)

        fun find(vararg names: String): RawParam? = raw.params.firstOrNull { p ->
            val pn = p.name.lowercase(Locale.US)
            names.any { pn == it.lowercase(Locale.US) || pn.contains(it.lowercase(Locale.US)) }
        }

        fun floatVal(p: RawParam?, fallback: Float): Float =
            p?.keyframes?.firstOrNull()?.value ?: p?.doubleValues?.firstOrNull()?.toFloat() ?: fallback

        return when {
            lower.contains("s_sharpen") -> {
                val pList = listOf(
                    param("sharpen_amp", "Sharpen Amp", floatVal(find("Sharpen Amp"), 1.0f), 0f, 4f, 0.05f, kfs = find("Sharpen Amp")?.keyframes.orEmpty()),
                    param("edge_threshold", "Edge Threshold", floatVal(find("Edge Threshold"), 0.15f), 0f, 1f, 0.01f),
                    param("small_detail_size", "Small Detail Size", floatVal(find("Small Detail Size"), 2.4f), 0.5f, 8f, 0.1f),
                    param("sharpen_luma", "Sharpen Luma", floatVal(find("Sharpen Luma"), 0.5f), 0f, 2f, 0.05f),
                    param("sharpen_chroma", "Sharpen Chroma", floatVal(find("Sharpen Chroma"), 1.0f), 0f, 2f, 0.05f),
                    param("sharpen_red", "Sharpen Red", floatVal(find("Sharpen Red"), 1.0f), 0f, 2f, 0.05f),
                    param("sharpen_green", "Sharpen Green", floatVal(find("Sharpen Green"), 1.0f), 0f, 2f, 0.05f),
                    param("sharpen_blue", "Sharpen Blue", floatVal(find("Sharpen Blue"), 1.0f), 0f, 2f, 0.05f),
                    param("scale_tiny", "Scale Tiny Details", floatVal(find("Scale Tiny Details"), 3.0f), 0f, 4f, 0.05f),
                    param("scale_small", "Scale Small Details", floatVal(find("Scale Small Details"), 1.5f), 0f, 4f, 0.05f),
                    param("scale_medium", "Scale Medium Details", floatVal(find("Scale Medium Details"), 1.0f), 0f, 4f, 0.05f),
                    param("scale_large", "Scale Large Details", floatVal(find("Scale Large Details"), 2.0f), 0f, 4f, 0.05f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.SHARPEN,
                    parameters = pList,
                )
            }

            lower.contains("s_blurmocurves") -> {
                val cxy = find("Center XY")
                val cx = cxy?.doubleValues?.getOrNull(0)?.toFloat()?.coerceIn(0f, 1f) ?: 0.5f
                val cy = cxy?.doubleValues?.getOrNull(1)?.toFloat()?.coerceIn(0f, 1f) ?: 0.5f
                val zDistP = find("Z Dist")
                val pList = listOf(
                    FfxParameter("center_xy", "Center XY", FfxParamType.POINT_XY, cx, cy, 0f, 1f, 0.01f),
                    param("z_dist", "Z Dist", floatVal(zDistP, 1.1f), 0.3f, 2.5f, 0.01f, kfs = zDistP?.keyframes.orEmpty()),
                    param("rotate", "Rotate", floatVal(find("Rotate"), 0f), -45f, 45f, 0.5f, "°"),
                    param("shift_x", "Shift X", floatVal(find("Shift X"), 0f), -0.5f, 0.5f, 0.01f),
                    param("shift_y", "Shift Y", floatVal(find("Shift Y"), 0f), -0.5f, 0.5f, 0.01f),
                    param("shutter_duration", "Shutter Duration", floatVal(find("Shutter Duration"), 1.0f), 0f, 2f, 0.05f),
                    param("shutter_shift", "Shutter Shift", floatVal(find("Shutter Shift"), 0f), -1f, 1f, 0.05f),
                    param("exposure_bias", "Exposure Bias", floatVal(find("Exposure Bias"), 0.5f), 0f, 1f, 0.02f),
                    param("brightness", "Brightness", floatVal(find("Brightness"), 1.0f), 0.2f, 2.0f, 0.02f),
                    FfxParameter("wrap_x", "Wrap X", FfxParamType.ENUM, floatVal(find("Wrap X"), 3f).coerceIn(1f, 3f), min = 1f, max = 3f, step = 1f, enumLabels = listOf("No", "Tile", "Reflect")),
                    FfxParameter("wrap_y", "Wrap Y", FfxParamType.ENUM, floatVal(find("Wrap Y"), 3f).coerceIn(1f, 3f), min = 1f, max = 3f, step = 1f, enumLabels = listOf("No", "Tile", "Reflect")),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.BLUR_MO_CURVES,
                    parameters = pList,
                )
            }

            lower.contains("twixtor") || lower.contains("naiox") -> {
                val spdP = find("Speed %")
                val pList = listOf(
                    param("speed_percent", "Speed %", floatVal(spdP, 100f), -600f, 600f, 5f, "%", spdP?.keyframes.orEmpty()),
                    FfxParameter("time_remap_mode", "Time Remap Mode", FfxParamType.ENUM, 1f, min = 0f, max = 1f, step = 1f, enumLabels = listOf("Frame Num", "Speed %")),
                    FfxParameter("frame_interp", "Frame Interp", FfxParamType.ENUM, 2f, min = 0f, max = 2f, step = 1f, enumLabels = listOf("Nearest", "Blend", "Motion Weighted Blend")),
                    FfxParameter("motion_vectors", "Motion Vectors", FfxParamType.ENUM, 2f, min = 0f, max = 2f, step = 1f, enumLabels = listOf("Low", "High", "Best")),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.TWIXTOR,
                    isApproximated = true,
                    approximationNote = "Twixtor Pro → LUNA Reverse + Speed Ramp + Frame Blend",
                    parameters = pList,
                )
            }

            lower.contains("s_shake") -> {
                val ampP = find("Amplitude")
                val pList = listOf(
                    param("amplitude", "Amplitude", floatVal(ampP, 0.4f), 0f, 4f, 0.05f, kfs = ampP?.keyframes.orEmpty()),
                    param("frequency", "Frequency", floatVal(find("Frequency"), 6f), 0.5f, 20f, 0.5f, "Hz"),
                    param("x_shake", "X Shake", floatVal(find("X Rand Amp"), 55f), 0f, 150f, 1f),
                    param("y_shake", "Y Shake", floatVal(find("Y Rand Amp"), 40f), 0f, 150f, 1f),
                    param("z_shake", "Z Shake", floatVal(find("Z Rand Amp"), 0f), 0f, 1f, 0.02f),
                    param("tilt_shake", "Tilt Shake", floatVal(find("Tilt Rand Amp"), 1.5f), 0f, 15f, 0.25f, "°"),
                    FfxParameter("motion_blur", "Motion Blur", FfxParamType.BOOL, floatVal(find("Motion Blur"), 1f).coerceIn(0f, 1f), min = 0f, max = 1f, step = 1f),
                    param("mo_blur_length", "Mo Blur Length", floatVal(find("Mo Blur Length"), 1f), 0f, 2f, 0.05f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.SHAKE,
                    parameters = pList,
                )
            }

            lower.contains("s_flicker") -> {
                val pList = listOf(
                    param("amplitude", "Amplitude", floatVal(find("Amplitude"), 0.25f), 0f, 1.5f, 0.02f),
                    param("rand_luma_amp", "Rand Luma Amp", floatVal(find("Rand Luma Amp"), 0.5f), 0f, 1.5f, 0.02f),
                    param("rand_freq", "Rand Freq", floatVal(find("Rand Freq"), 30f), 1f, 60f, 1f, "Hz"),
                    param("wave_freq", "Wave Freq", floatVal(find("Wave Freq"), 5f), 0f, 30f, 0.5f, "Hz"),
                    param("brightness", "Brightness", floatVal(find("Brightness"), 1f), 0.5f, 1.6f, 0.02f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.FLICKER,
                    parameters = pList,
                )
            }

            lower.contains("twitch") -> {
                val amtP = find("Amount")
                val pList = listOf(
                    param("amount", "Amount", floatVal(amtP, 60f), 0f, 200f, 2f, kfs = amtP?.keyframes.orEmpty()),
                    param("speed", "Speed", floatVal(find("speed"), 25f), 1f, 60f, 1f),
                    param("slide_amount", "Slide Amount", floatVal(find("Slide Amount"), 50f), 0f, 150f, 2f),
                    param("light_amount", "Light Amount", floatVal(find("Light Amount"), 35f), 0f, 150f, 2f),
                    param("color_amount", "Color Amount", floatVal(find("Color Amount"), 25f), 0f, 150f, 2f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.TWITCH,
                    isApproximated = true,
                    approximationNote = "Twitch → LUNA Shake + RGB Split + Exposure Flash",
                    parameters = pList,
                )
            }

            lower.contains("look") || lower.contains("curves") || lower.contains("hue") ||
                lower.contains("exposure") || lower.contains("brightness") || lower.contains("unsharp") ||
                lower.contains("mathops") || lower.contains("gradient") -> {
                val str = floatVal(find("Strength"), 75f)
                val exp = floatVal(find("Exposure"), 0f)
                val br = floatVal(find("Brightness"), 0f)
                val ct = floatVal(find("Contrast"), 0f)
                val sat = floatVal(find("Master Saturation"), 0f)
                val amt = floatVal(find("Amount"), 0f)
                val pList = buildList {
                    if (lower.contains("look")) add(param("strength", "Strength", str, 0f, 100f, 1f, "%"))
                    if (lower.contains("exposure")) add(param("exposure", "Exposure", exp, -2f, 3f, 0.05f, kfs = find("Exposure")?.keyframes.orEmpty()))
                    if (lower.contains("brightness")) add(param("brightness", "Brightness", br, -50f, 50f, 1f))
                    if (lower.contains("brightness") || lower.contains("contrast")) add(param("contrast", "Contrast", ct, -50f, 80f, 1f))
                    if (lower.contains("hue")) add(param("saturation", "Master Saturation", sat, -100f, 100f, 1f))
                    if (lower.contains("unsharp")) add(param("amount", "Unsharp Amount", amt.coerceAtLeast(15f), 0f, 100f, 1f, "%"))
                    if (isEmpty()) add(param("strength", "Intensity", str.coerceAtLeast(50f), 0f, 100f, 1f, "%"))
                }
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.COLOUR,
                    isApproximated = lower.contains("look") || lower.contains("mathops"),
                    approximationNote = if (lower.contains("look")) "${raw.displayName} → LUNA Curves + Colour Grade" else "",
                    parameters = pList,
                )
            }

            lower.contains("glow") -> {
                val pList = listOf(
                    param("exposure", "Glow Intensity", floatVal(find("Exposure"), 0.5f), 0f, 2f, 0.05f),
                    param("radius", "Glow Radius", floatVal(find("Radius"), 80f), 0f, 300f, 5f),
                    param("opacity", "Opacity", floatVal(find("Opacity"), 60f), 0f, 100f, 1f, "%"),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.GLOW,
                    isApproximated = lower.contains("deep") || lower.contains("fast film"),
                    approximationNote = "${raw.displayName} → LUNA Bloom Glow",
                    parameters = pList,
                )
            }

            lower.contains("filmdamage") -> {
                val pList = listOf(
                    param("grain_amp", "Grain Amp", floatVal(find("Grain Amp Red"), 0.35f).coerceIn(0f, 1.5f), 0f, 1.5f, 0.05f),
                    param("vignette", "Vignette Darkness", floatVal(find("Vignette Darkness"), 0.1f), 0f, 1f, 0.02f),
                    param("flicker", "Flicker", floatVal(find("Flicker"), 0.1f), 0f, 1f, 0.02f),
                    param("saturation", "Saturation", floatVal(find("Saturation"), 1f), 0f, 1.6f, 0.02f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.FILM_DAMAGE,
                    isApproximated = true,
                    approximationNote = "S_FilmDamage → LUNA Film Grain + Vignette",
                    parameters = pList,
                )
            }

            lower.contains("shatter") -> {
                val pList = listOf(
                    param("strength", "Shatter Strength", floatVal(find("Strength"), 5f), 0f, 12f, 0.25f),
                    param("opacity", "Opacity", floatVal(find("Opacity"), 1f), 0f, 1f, 0.05f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.SHATTER,
                    isApproximated = true,
                    approximationNote = "Shatter → LUNA Radial Zoom Split + Shake",
                    parameters = pList,
                )
            }

            lower.contains("circle") || lower.contains("transition") -> {
                val radP = find("Radius")
                val opP = find("Opacity")
                val pList = listOf(
                    param("radius", "Radius", floatVal(radP, 250f), 0f, 600f, 10f, kfs = radP?.keyframes.orEmpty()),
                    param("opacity", "Opacity", floatVal(opP, 100f), 0f, 100f, 2f, "%", opP?.keyframes.orEmpty()),
                    param("blur", "Transition Blur", 0.35f, 0f, 1f, 0.05f),
                )
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.TRANSITION,
                    isApproximated = true,
                    approximationNote = "${raw.displayName} → LUNA Iris + Blur Crossfade",
                    parameters = pList,
                )
            }

            else -> {
                // Unknown effect: NEVER hide or drop! Generate dynamic generic sliders from real parsed params.
                val dynamicParams = raw.params
                    .filter { p ->
                        val n = p.name.lowercase(Locale.US)
                        n.isNotBlank() &&
                            !n.contains("mocha") &&
                            !n.contains("mask") &&
                            !n.contains("preset") &&
                            !n.contains("about") &&
                            !n.contains("help") &&
                            (p.doubleValues.isNotEmpty() || p.keyframes.isNotEmpty())
                    }
                    .take(10)
                    .mapIndexed { i, p ->
                        val v = floatVal(p, 0f)
                        val hi = when {
                            abs(v) > 50f -> abs(v) * 2f
                            abs(v) > 5f -> maxOf(100f, abs(v) * 2f)
                            else -> maxOf(2f, abs(v) * 3f)
                        }
                        val lo = if (v < 0f) -hi else 0f
                        param("p_$i", p.name.take(28), v, lo, hi, if (hi > 20f) 1f else 0.05f, kfs = p.keyframes)
                    }
                    .ifEmpty {
                        listOf(param("intensity", "Intensity", 0.5f, 0f, 1f, 0.05f))
                    }
                FfxEffectNode(
                    originalEffectName = raw.displayName,
                    displayName = raw.displayName,
                    mappedLunaEngine = FfxEngines.GENERIC,
                    isApproximated = true,
                    approximationNote = "${raw.displayName} → Generic Effect (Dynamic Controls)",
                    parameters = dynamicParams,
                )
            }
        }
    }

    private fun deriveColorFromEffects(nodes: List<FfxEffectNode>, type: FfxPresetType): FfxColorConfig {
        if (type != FfxPresetType.CC && type != FfxPresetType.TRANSITION) return FfxColorConfig()
        var exp = 0f
        var ct = 0f
        var sat = 0f
        var vig = 0f
        var grain = 0f
        nodes.forEach { n ->
            when (n.mappedLunaEngine) {
                FfxEngines.COLOUR -> {
                    exp += (n.paramValue("exposure", 0f) * 0.28f)
                    ct += (n.paramValue("contrast", 0f) / 100f) * 0.45f
                    sat += (n.paramValue("saturation", 0f) / 100f) * 0.4f
                }
                FfxEngines.FILM_DAMAGE -> {
                    grain = maxOf(grain, (n.paramValue("grain_amp", 0.2f) * 0.35f).coerceIn(0f, 0.6f))
                    vig = maxOf(vig, n.paramValue("vignette", 0.1f).coerceIn(0f, 0.6f))
                }
            }
        }
        return FfxColorConfig(
            exposure = exp.coerceIn(-0.8f, 0.8f),
            contrast = ct.coerceIn(-0.5f, 0.6f),
            saturation = sat.coerceIn(-0.5f, 0.6f),
            vignette = vig,
            grain = grain,
        )
    }

    private fun scanFallbackEffectNames(bytes: ByteArray, end: Int): List<String> {
        val out = mutableListOf<String>()
        var i = 12
        while (i + 8 < end) {
            if (bytes[i] == 't'.code.toByte() && bytes[i + 1] == 'd'.code.toByte() &&
                bytes[i + 2] == 'm'.code.toByte() && bytes[i + 3] == 'n'.code.toByte()
            ) {
                val len = readUInt32BE(bytes, i + 4)
                if (len in 2..80 && i + 8 + len <= end) {
                    val s = readCString(bytes, i + 8, i + 8 + len).trim()
                    if (s.isNotBlank() && !s.contains('-') && !s.startsWith("ADBE Effect") &&
                        !s.startsWith("ADBE Group") && !s.startsWith("ADBE End") &&
                        !s.startsWith("ADBE Force") && s !in out
                    ) {
                        out.add(s)
                    }
                }
            }
            i++
        }
        return out
    }

    private fun param(
        key: String,
        label: String,
        value: Float,
        min: Float,
        max: Float,
        step: Float,
        unit: String = "",
        kfs: List<FfxKeyframe> = emptyList(),
    ) = FfxParameter(
        key = key,
        label = label,
        type = FfxParamType.FLOAT,
        value = value,
        min = min,
        max = max,
        step = step,
        unit = unit,
        keyframes = kfs,
    )

    private inline fun parseChunks(
        bytes: ByteArray,
        start: Int,
        end: Int,
        visitor: (tag: String, payloadStart: Int, payloadEnd: Int) -> Unit,
    ) {
        var pos = start
        while (pos + 8 <= end) {
            val tag = readTag(bytes, pos)
            val size = readUInt32BE(bytes, pos + 4).toLong() and 0xFFFFFFFFL
            val ps = pos + 8
            val pe = ps + size
            if (pe > end || size < 0) break
            visitor(tag, ps, pe.toInt())
            val pad = if ((size and 1L) != 0L) 1 else 0
            val next = pe + pad
            if (next <= pos || next > end) break
            pos = next.toInt()
        }
    }

    private fun readTag(bytes: ByteArray, off: Int): String =
        String(bytes, off, 4, Charsets.ISO_8859_1)

    private fun readUInt32BE(bytes: ByteArray, off: Int): Int =
        ByteBuffer.wrap(bytes, off, 4).order(ByteOrder.BIG_ENDIAN).int

    private fun readDoubleBE(bytes: ByteArray, off: Int): Double =
        ByteBuffer.wrap(bytes, off, 8).order(ByteOrder.BIG_ENDIAN).double

    private fun readCString(bytes: ByteArray, start: Int, end: Int): String {
        var zero = start
        while (zero < end && bytes[zero] != 0.toByte()) zero++
        return String(bytes, start, (zero - start).coerceAtLeast(0), Charsets.ISO_8859_1)
    }

    private fun readUtf8Chunk(bytes: ByteArray, start: Int, end: Int): String {
        var i = start
        while (i + 8 <= end) {
            if (bytes[i] == 'U'.code.toByte() && bytes[i + 1] == 't'.code.toByte() &&
                bytes[i + 2] == 'f'.code.toByte() && bytes[i + 3] == '8'.code.toByte()
            ) {
                val len = readUInt32BE(bytes, i + 4)
                if (len in 1..(end - (i + 8))) {
                    return String(bytes, i + 8, len, Charsets.UTF_8).trimEnd('\u0000')
                }
            }
            i++
        }
        return readCString(bytes, start, end)
    }
}
