package com.example.domain.cc

import com.example.data.model.CcEffectKeyframe
import com.example.data.model.CcLayerEffectSpec
import com.example.data.model.CcLayerSpec
import com.example.data.model.CcPreset
import com.example.data.model.CurvePoint
import com.example.data.model.HslBandValue
import com.example.data.model.HslColorBand
import com.example.data.model.PresetCategory
import com.example.data.model.PresetKeyframeStretchHelper
import com.example.data.model.PresetNormalizedKeyframe
import com.example.data.model.RgbCurvesSpec
import com.example.domain.lut.CubeLutParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs

/**
 * Pure JVM + Android XML CC parser & serializer.
 * Supports:
 * - Multi-layer mobile motion XML presets (.xml, .cc, .xml.cc): preserves EVERY layer and EVERY
 *   effect + animated keyframe (Exposure, Brightness, Contrast, Saturation, Hue Shift, Temperature,
 *   Tint, Highlights, Shadows, Whites, Blacks, Gamma, Vibrance, Sharpen, Vignette, Glow, Blur,
 *   Grain, Chromatic Aberration, Gradient/Colorize, Curves, HSL, Shake/Transform, Speed).
 * - Unknown / unsupported effects are safely skipped and reported in [CcPreset.unsupportedEffects]
 *   without breaking any remaining layers or effects.
 * - LUNA native XML CC descriptors (`serializeToXmlCc` lossless round-trip).
 * - .cube 3D LUTs via [CubeLutParser].
 * - .zip bundles containing multiple .xml / .cc / .xml.cc / .cube / .json presets (with Zip-Slip protection).
 * - .json / .nv preset packs.
 */
object XmlCcParser {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Serializable
    private data class PortableCcPayload(
        val name: String = "Imported CC",
        val category: String = PresetCategory.COLOR_GRADE.label,
        val description: String = "",
        val folderName: String = "My CCs",
        val ccVersion: String = "LUNA XML CC v1",
        val tags: List<String> = emptyList(),
        val effectModules: List<String> = emptyList(),
        val brightness: Double = 0.0,
        val exposure: Double = 0.0,
        val contrast: Double = 0.0,
        val saturation: Double = 0.0,
        val hueShift: Double = 0.0,
        val temperature: Double = 0.0,
        val tint: Double = 0.0,
        val highlights: Double = 0.0,
        val shadows: Double = 0.0,
        val glowIntensity: Double = 0.0,
        val vignetteIntensity: Double = 0.0,
        val grainAmount: Double = 0.0,
        val blurRadius: Double = 0.0,
        val zoomPulse: Double = 0.0,
        val shakeIntensity: Double = 0.0,
        val speedMultiplier: Double = 1.0,
        val rotationDegrees: Double = 0.0,
        val letterboxRatio: Double = 0.0,
        val colorTintHex: String = "#000000",
        val curvesJson: String = "",
        val hslJson: String = "",
        val keyframesJson: String = "",
        val layersJson: String = "",
        val unsupportedEffects: List<String> = emptyList(),
        val lutSize: Int = 0,
        val lutData: String = "",
    )

    fun parseFromBytes(fileName: String, bytes: ByteArray): CcPreset {
        return parseMultipleFromBytes(fileName, bytes).firstOrNull()
            ?: CcPreset(
                name = cleanDisplayName(fileName),
                fileName = normalizeXmlFileName(fileName),
                category = PresetCategory.COLOR_GRADE.label,
                description = "Imported XML CC preset",
                sourceType = "imported_xml",
                presetFormat = "XML_CC",
                ccVersion = "LUNA XML CC v1",
                folderName = "My CCs",
                effectModules = listOf("Color Grade"),
                tags = listOf("XML CC"),
            ).clamped()
    }

    fun parseMultipleFromBytes(fileName: String, bytes: ByteArray): List<CcPreset> {
        val cleanName = fileName.trim().ifBlank { "imported_cc.xml" }
        val lower = cleanName.lowercase(Locale.US)

        if (lower.endsWith(".zip") || looksLikeZip(bytes)) {
            return parseZipBundle(bytes)
        }

        val utf8Text = bytes.toString(StandardCharsets.UTF_8).trimStart('\uFEFF').trim()

        if (lower.endsWith(".cube") || looksLikeCubeLut(utf8Text)) {
            return listOf(CubeLutParser.parseToPreset(cleanName, utf8Text).copy(folderName = "My CCs"))
        }

        if (lower.endsWith(".json") || lower.endsWith(".nv") || utf8Text.startsWith("{") || utf8Text.startsWith("[")) {
            val fromJson = parseJsonOrNvPresets(cleanName, utf8Text)
            if (fromJson.isNotEmpty()) return fromJson
        }

        if (lower.endsWith(".xml") ||
            lower.endsWith(".cc") ||
            lower.endsWith(".xml.cc") ||
            utf8Text.contains("<")
        ) {
            val xmlPresets = parseXmlDocuments(cleanName, utf8Text)
            if (xmlPresets.isNotEmpty()) return xmlPresets
        }

        return listOf(parseFallbackKeyValueCc(cleanName, utf8Text))
    }

    private fun parseZipBundle(bytes: ByteArray): List<CcPreset> {
        val results = mutableListOf<CcPreset>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && results.size < 64) {
                    val entryName = entry.name.orEmpty()
                    val isSafe = !entry.isDirectory &&
                        !entryName.contains("..") &&
                        !entryName.startsWith("/") &&
                        !entryName.startsWith("\\")
                    val extOk = entryName.lowercase(Locale.US).let { n ->
                        n.endsWith(".xml") ||
                            n.endsWith(".cc") ||
                            n.endsWith(".xml.cc") ||
                            n.endsWith(".cube") ||
                            n.endsWith(".json") ||
                            n.endsWith(".nv")
                    }
                    if (isSafe && extOk) {
                        val leaf = entryName.substringAfterLast('/').substringAfterLast('\\')
                        val entryBytes = zis.readBytes()
                        if (entryBytes.isNotEmpty()) {
                            results += parseMultipleFromBytes(leaf, entryBytes).map {
                                it.copy(folderName = "My CCs")
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return results
    }

    private fun parseXmlDocuments(fileName: String, xmlText: String): List<CcPreset> {
        val doc = parseDomSafely(xmlText) ?: return emptyList()
        val root = doc.documentElement ?: return emptyList()
        val rootTag = root.tagName.lowercase(Locale.US)

        if (rootTag == "cc_pack" || rootTag == "presets" || rootTag == "ccs") {
            val children = childElements(root).filter {
                val t = it.tagName.lowercase(Locale.US)
                t == "cc" || t == "preset" || t == "scene"
            }
            if (children.isNotEmpty()) {
                return children.mapIndexed { idx, elem ->
                    val subName = if (idx == 0) fileName else "${fileName.substringBeforeLast('.')}_${idx + 1}.xml"
                    parseXmlElementPreset(subName, elem, rawSnippet = xmlText.take(360))
                }
            }
        }

        return listOf(parseXmlElementPreset(fileName, root, rawSnippet = xmlText.take(360)))
    }

    private class LayerBuilder(
        val id: String,
        val name: String,
        val isEnabled: Boolean = true,
        val blendMode: String = "normal",
        val opacity: Float = 1f,
        val start01: Float = 0f,
        val end01: Float = 1f,
        val durationMsHint: Float = 0f,
    ) {
        val effects = mutableListOf<CcLayerEffectSpec>()
        val unsupported = linkedSetOf<String>()
        fun hasContent(): Boolean = effects.isNotEmpty() || unsupported.isNotEmpty()
        fun build(): CcLayerSpec = CcLayerSpec(
            id = id,
            name = name,
            isEnabled = isEnabled,
            blendMode = blendMode,
            opacity = opacity,
            start01 = start01,
            end01 = end01,
            effects = effects.toList(),
            unsupportedEffects = unsupported.toList(),
        )
    }

    private fun parseXmlElementPreset(
        fileName: String,
        root: Element,
        rawSnippet: String,
    ): CcPreset {
        val defaultName = cleanDisplayName(fileName)
        val isLunaNativeFormat = root.getAttribute("format").equals("luna_xml_cc_v1", ignoreCase = true)
        var name = attrAny(root, "name", "title", "presetName", "label")?.ifBlank { null }
            ?: childTextAny(root, "name", "title")?.ifBlank { null }
            ?: defaultName
        val category = attrAny(root, "category")?.ifBlank { null } ?: ""
        val description = attrAny(root, "description", "desc")?.ifBlank { null }
            ?: childTextAny(root, "description")?.ifBlank { null }
            ?: ""
        val ccVersion = attrAny(root, "ccVersion", "version")?.ifBlank { null } ?: "LUNA XML CC v1"
        var folderName = attrAny(root, "folder", "folderName")?.ifBlank { null } ?: "My CCs"
        if (folderName.equals("General", ignoreCase = true)) folderName = "My CCs"

        val sceneDurationMs = (readDoubleAttrOrChild(root, "totalTime", "duration", "endTime", "dur") ?: 0.0)
            .toFloat()
            .coerceAtLeast(0f)

        var brightness = readDoubleAttrOrChild(root, "brightness", "bright", "luma") ?: 0.0
        var exposure = readDoubleAttrOrChild(root, "exposure", "exp", "ev") ?: 0.0
        var contrast = readDoubleAttrOrChild(root, "contrast", "con") ?: 0.0
        var saturation = readDoubleAttrOrChild(root, "saturation", "sat") ?: 0.0
        var hueShift = readDoubleAttrOrChild(root, "hueShift", "hue", "hueshift") ?: 0.0
        var temperature = readDoubleAttrOrChild(root, "temperature", "temp", "warmth", "kelvin") ?: 0.0
        var tint = readDoubleAttrOrChild(root, "tint", "greenMagenta") ?: 0.0
        var highlights = readDoubleAttrOrChild(root, "highlights", "highlight") ?: 0.0
        var shadows = readDoubleAttrOrChild(root, "shadows", "shadow") ?: 0.0
        var glowIntensity = readDoubleAttrOrChild(root, "glowIntensity", "glow", "halation", "bloom") ?: 0.0
        var vignetteIntensity = readDoubleAttrOrChild(root, "vignetteIntensity", "vignette", "vig") ?: 0.0
        var grainAmount = readDoubleAttrOrChild(root, "grainAmount", "grain", "noise") ?: 0.0
        var blurRadius = readDoubleAttrOrChild(root, "blurRadius", "blur", "gaussianBlur", "strength") ?: 0.0
        var zoomPulse = readDoubleAttrOrChild(root, "zoomPulse", "zoom", "scalePulse") ?: 0.0
        var shakeIntensity = readDoubleAttrOrChild(root, "shakeIntensity", "shake", "shakeStrength", "amplitude") ?: 0.0
        var speedMultiplier = readDoubleAttrOrChild(root, "speedMultiplier", "speed") ?: 1.0
        var rotationDegrees = readDoubleAttrOrChild(root, "rotationDegrees", "rotation", "rotate", "angle") ?: 0.0
        val letterboxRatio = readDoubleAttrOrChild(root, "letterboxRatio", "letterbox", "cinemaBars") ?: 0.0
        val colorTintHex = attrAny(root, "colorTintHex", "tintColor", "color")?.takeIf { it.startsWith("#") } ?: "#000000"
        val lutSize = attrAny(root, "lutSize")?.toIntOrNull() ?: 0
        val lutData = attrAny(root, "lutData").orEmpty()

        if (root.hasAttribute("contrast") && !root.hasAttribute("ccVersion") && !isLunaNativeFormat) {
            val rawC = root.getAttribute("contrast").toDoubleOrNull()
            if (rawC != null && rawC > 0.99 && rawC <= 2.5) {
                contrast = (rawC - 1.0).coerceIn(-1.0, 1.0)
            }
        }
        if (root.hasAttribute("saturation") && !root.hasAttribute("ccVersion") && !isLunaNativeFormat) {
            val rawS = root.getAttribute("saturation").toDoubleOrNull()
            if (rawS != null && rawS in 0.5..2.5 && abs(rawS - 1.0) < 0.99) {
                saturation = ((rawS - 1.0) * 100.0).coerceIn(-100.0, 100.0)
            }
        }

        val modules = linkedSetOf<String>()
        val tags = linkedSetOf("XML CC")
        attrAny(root, "tags")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach { tags += it }
        attrAny(root, "effectModules")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.forEach { modules += it }

        var curves = CcPreset.decodeCurves(attrAny(root, "curvesJson").orEmpty())
            ?: CcPreset.decodeCurves(childTextAny(root, "curvesJson").orEmpty())
            ?: RgbCurvesSpec()
        var hsl: Map<HslColorBand, HslBandValue> = CcPreset.decodeHsl(attrAny(root, "hslJson").orEmpty())
            .ifEmpty { CcPreset.decodeHsl(childTextAny(root, "hslJson").orEmpty()) }
        val keyframes = mutableListOf<PresetNormalizedKeyframe>()
        val rawKfsJson = attrAny(root, "keyframesJson") ?: childTextAny(root, "keyframesJson")
        if (!rawKfsJson.isNullOrBlank()) {
            keyframes += PresetKeyframeStretchHelper.decode(rawKfsJson)
        }
        val storedLayers = CcPreset.decodeLayers(
            attrAny(root, "layersJson") ?: childTextAny(root, "layersJson").orEmpty(),
        )
        val storedUnsupported = (attrAny(root, "unsupportedEffects") ?: childTextAny(root, "unsupportedEffects"))
            ?.split("|")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        val posXKfs = mutableListOf<Pair<Float, Float>>()
        val posYKfs = mutableListOf<Pair<Float, Float>>()
        val scaleKfs = mutableListOf<Pair<Float, Float>>()
        val rotKfs = mutableListOf<Pair<Float, Float>>()
        var maxKfTimeMs = 0f

        val parsedLayers = mutableListOf<LayerBuilder>()
        val unsupportedAll = linkedSetOf<String>().apply { addAll(storedUnsupported) }

        fun recordKfTime(tRaw: Float) {
            if (tRaw > maxKfTimeMs) maxKfTimeMs = tRaw
        }

        fun ensureFallbackLayer(): LayerBuilder {
            return parsedLayers.firstOrNull() ?: LayerBuilder(
                id = "layer_0",
                name = name.ifBlank { "CC Layer 1" },
                durationMsHint = sceneDurationMs,
            ).also { parsedLayers += it }
        }

        fun newLayerFromElement(el: Element): LayerBuilder {
            val idx = parsedLayers.size
            val layerLabel = attrAny(el, "label", "name", "title")
                ?.trim()
                ?.ifBlank { null }
                ?: "CC Layer ${idx + 1}"
            val hidden = attrAny(el, "hidden", "isHidden")?.equals("true", true) == true
            val enabledAttr = attrAny(el, "enabled", "isEnabled")?.let { !it.equals("false", true) } ?: true
            val blending = attrAny(el, "blending", "blendMode", "blend")?.ifBlank { null } ?: "normal"
            val opacity = (attrAny(el, "opacity", "alpha")?.toFloatOrNull() ?: 1f).let {
                if (it > 1.5f) (it / 100f) else it
            }.coerceIn(0f, 1f)
            val startRaw = attrAny(el, "startTime", "start", "inPoint")?.toFloatOrNull() ?: 0f
            val endRaw = attrAny(el, "endTime", "end", "outPoint")?.toFloatOrNull() ?: sceneDurationMs
            val durHint = if (endRaw > startRaw) (endRaw - startRaw) else sceneDurationMs
            val (s01, e01) = if (sceneDurationMs > 10f && endRaw > startRaw && endRaw <= sceneDurationMs * 1.1f) {
                val s = (startRaw / sceneDurationMs).coerceIn(0f, 0.99f)
                val e = (endRaw / sceneDurationMs).coerceIn(s + 0.01f, 1f)
                s to e
            } else {
                0f to 1f
            }
            return LayerBuilder(
                id = "layer_$idx",
                name = layerLabel,
                isEnabled = !hidden && enabledAttr,
                blendMode = blending,
                opacity = opacity,
                start01 = s01,
                end01 = e01,
                durationMsHint = durHint,
            )
        }

        fun walkElement(el: Element, currentLayer: LayerBuilder?, contextEffectId: String = "") {
            val tag = el.tagName.lowercase(Locale.US)
            val curEffectId = attrAny(el, "id", "type", "name")?.lowercase(Locale.US) ?: contextEffectId

            when (tag) {
                "scene", "cc", "preset" -> {
                    val maybeTitle = attrAny(el, "title", "label", "name")
                    if (name == defaultName && !maybeTitle.isNullOrBlank()) {
                        name = maybeTitle
                    }
                    attrAny(el, "speed")?.toDoubleOrNull()?.let { speedMultiplier = it }
                    val topLayer = currentLayer ?: LayerBuilder(
                        id = "layer_${parsedLayers.size}",
                        name = maybeTitle?.ifBlank { null } ?: "CC Layer 1",
                        durationMsHint = sceneDurationMs,
                    )
                    val hadBefore = topLayer.hasContent()
                    for (child in childElements(el)) {
                        walkElement(child, topLayer, curEffectId)
                    }
                    if (!hadBefore && topLayer.hasContent() && !parsedLayers.contains(topLayer)) {
                        // Place root-level effects only if not already added inside nested layers
                        parsedLayers.add(0, topLayer)
                    }
                    return
                }

                "shape", "layer", "nullobj", "embedscene", "media", "node" -> {
                    // Only treat media/node/shape/layer/nullobj as a distinct adjustment layer
                    val layer = newLayerFromElement(el)
                    attrAny(el, "speed")?.toDoubleOrNull()?.let { speedMultiplier = it }
                    for (child in childElements(el)) {
                        walkElement(child, layer, curEffectId)
                    }
                    if (layer.hasContent()) {
                        parsedLayers += layer
                    }
                    return
                }

                "color", "coloradjust", "colorgrade", "color_grade", "grade", "colortune" -> {
                    modules += "Color Grade"
                    val scalars = linkedMapOf<String, Float>()
                    readDoubleAttrOrChild(el, "brightness", "bright")?.let {
                        val v = normalizeSignedUnit(it)
                        brightness += v
                        scalars["brightness"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "exposure", "exp", "ev")?.let {
                        exposure += it
                        scalars["exposure"] = it.toFloat()
                    }
                    readDoubleAttrOrChild(el, "contrast", "con")?.let {
                        val v = if (isLunaNativeFormat) it.coerceIn(-1.0, 1.0) else normalizeContrastDelta(it)
                        contrast += v
                        scalars["contrast"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "saturation", "sat")?.let {
                        val v = if (isLunaNativeFormat) it.coerceIn(-100.0, 100.0) else normalizeSaturationDelta(it, allowUnitFloat = false)
                        saturation += v
                        scalars["saturation"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "hue", "hueShift")?.let {
                        hueShift += it
                        scalars["hue_shift"] = it.toFloat()
                    }
                    readDoubleAttrOrChild(el, "temperature", "temp", "warmth")?.let {
                        val v = normalizeTempDelta(it)
                        temperature += v
                        scalars["temperature"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "tint", "greenMagenta")?.let {
                        val v = normalizeTempDelta(it)
                        tint += v
                        scalars["tint"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "highlights", "highlight")?.let {
                        val v = normalizeSignedUnit(it)
                        highlights += v
                        scalars["highlights"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "shadows", "shadow")?.let {
                        val v = normalizeSignedUnit(it)
                        shadows += v
                        scalars["shadows"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "whites", "white")?.let {
                        scalars["whites"] = normalizeSignedUnit(it).toFloat()
                    }
                    readDoubleAttrOrChild(el, "blacks", "black")?.let {
                        scalars["blacks"] = normalizeSignedUnit(it).toFloat()
                    }
                    readDoubleAttrOrChild(el, "gamma")?.let {
                        scalars["gamma"] = it.toFloat().coerceIn(0.25f, 3.0f)
                    }
                    readDoubleAttrOrChild(el, "vibrance", "vib")?.let {
                        scalars["vibrance"] = normalizeSignedUnit(it).toFloat()
                    }
                    if (scalars.isNotEmpty()) {
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = tag,
                            effectType = "color",
                            displayName = "Color Grade",
                            scalarValues = scalars,
                        )
                    }
                    return
                }

                "optics" -> {
                    val scalars = linkedMapOf<String, Float>()
                    readDoubleAttrOrChild(el, "glow")?.let {
                        val v = normalize01Value(it)
                        glowIntensity = maxOf(glowIntensity, v)
                        if (v > 0.001) scalars["glow"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "vignette")?.let {
                        val v = normalize01Value(it)
                        vignetteIntensity = maxOf(vignetteIntensity, v)
                        if (v > 0.001) scalars["vignette"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "grain")?.let {
                        val v = normalize01Value(it)
                        grainAmount = maxOf(grainAmount, v)
                        if (v > 0.001) scalars["grain"] = v.toFloat()
                    }
                    readDoubleAttrOrChild(el, "blur")?.let {
                        val v = normalizeBlurRadius(it)
                        blurRadius = maxOf(blurRadius, v)
                        if (v > 0.05) scalars["blur"] = v.toFloat()
                    }
                    if (scalars.isNotEmpty()) {
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = "optics",
                            effectType = "optics",
                            displayName = "Optics",
                            scalarValues = scalars,
                        )
                    }
                    return
                }

                "curves", "curve" -> {
                    modules += "Tone Curves"
                    val layerCurves = parseCurvesElement(el, RgbCurvesSpec())
                    curves = parseCurvesElement(el, curves)
                    if (!layerCurves.isIdentity()) {
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = "curves",
                            effectType = "curves",
                            displayName = "Tone Curves",
                            curves = layerCurves,
                        )
                    }
                    return
                }

                "rgb", "white", "master", "r", "red", "g", "green", "b", "blue" -> {
                    val pts = parseCurvePointsFromElement(el)
                    if (pts.size >= 2) {
                        modules += "Tone Curves"
                        curves = assignCurveChannel(curves, tag, pts)
                        val singleCurve = assignCurveChannel(RgbCurvesSpec(), tag, pts)
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = "curves_$tag",
                            effectType = "curves",
                            displayName = "Tone Curves",
                            curves = singleCurve,
                        )
                    }
                    return
                }

                "hsl" -> {
                    modules += "HSL Mix"
                    val parsedBandMap = parseHslElement(el, emptyMap())
                    hsl = hsl + parsedBandMap
                    if (parsedBandMap.isNotEmpty()) {
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = "hsl",
                            effectType = "hsl",
                            displayName = "HSL Mix",
                            hsl = parsedBandMap,
                        )
                    }
                    return
                }

                "band", "red_hsl", "orange", "yellow", "green_hsl", "cyan", "blue_hsl", "purple", "magenta" -> {
                    val oneBand = parseHslBandElement(el, emptyMap())
                    hsl = hsl + oneBand
                    if (oneBand.isNotEmpty()) {
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = "hsl_band",
                            effectType = "hsl",
                            displayName = "HSL Mix",
                            hsl = oneBand,
                        )
                    }
                    return
                }

                "blur", "gaussianblur" -> {
                    modules += "Optical Blur"
                    val r = readDoubleAttrOrChild(el, "radius", "strength", "amount", "value", "v") ?: 2.0
                    val norm = normalizeBlurRadius(r)
                    blurRadius = maxOf(blurRadius, norm)
                    (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                        effectId = "blur",
                        effectType = "blur",
                        displayName = "Optical Blur",
                        scalarValues = mapOf("blur" to norm.toFloat()),
                    )
                    return
                }

                "glow", "halation", "bloom" -> {
                    modules += "Glow"
                    val g = readDoubleAttrOrChild(el, "intensity", "strength", "amount", "value", "v") ?: 0.45
                    val norm = normalize01Value(g)
                    glowIntensity = maxOf(glowIntensity, norm)
                    (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                        effectId = "glow",
                        effectType = "glow",
                        displayName = "Glow",
                        scalarValues = mapOf("glow" to norm.toFloat()),
                    )
                    return
                }

                "vignette" -> {
                    modules += "Vignette"
                    val v = readDoubleAttrOrChild(el, "intensity", "strength", "amount", "value", "v") ?: 0.35
                    val norm = normalize01Value(v)
                    vignetteIntensity = maxOf(vignetteIntensity, norm)
                    (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                        effectId = "vignette",
                        effectType = "vignette",
                        displayName = "Vignette",
                        scalarValues = mapOf("vignette" to norm.toFloat()),
                    )
                    return
                }

                "grain", "filmgrain", "noise" -> {
                    modules += "Film Grain"
                    val g = readDoubleAttrOrChild(el, "amount", "intensity", "strength", "value", "v") ?: 0.3
                    val norm = normalize01Value(g)
                    grainAmount = maxOf(grainAmount, norm)
                    (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                        effectId = "grain",
                        effectType = "grain",
                        displayName = "Film Grain",
                        scalarValues = mapOf("grain" to norm.toFloat()),
                    )
                    return
                }

                "speed", "time" -> {
                    val s = readDoubleAttrOrChild(el, "multiplier", "speed", "value", "v")
                    if (s != null) speedMultiplier = s
                    return
                }

                "shake", "wiggle", "oscillate" -> {
                    modules += "Motion Shake"
                    val amt = readDoubleAttrOrChild(el, "strength", "intensity", "amount", "mag", "magnitude", "amplitude", "value", "v")
                    val normShake = if (amt != null) normalize01Value(amt) else 0.45
                    if (amt != null || shakeIntensity == 0.0) shakeIntensity = maxOf(shakeIntensity, normShake)
                    val rot = readDoubleAttrOrChild(el, "angle", "rotation", "rotate")
                    if (rot != null && rotationDegrees == 0.0) rotationDegrees = rot
                    val zoomP = readDoubleAttrOrChild(el, "zoomPulse")
                    if (zoomP != null) zoomPulse = maxOf(zoomPulse, normalize01Value(zoomP))
                    readDoubleAttrOrChild(el, "speed")?.let { speedMultiplier = it }

                    val shakeScalars = mutableMapOf<String, Float>()
                    if (amt != null || rot == null) shakeScalars["shake"] = normShake.toFloat()
                    rot?.let { shakeScalars["rotation"] = it.toFloat() }
                    if (shakeScalars.isNotEmpty()) {
                        (currentLayer ?: ensureFallbackLayer()).effects += CcLayerEffectSpec(
                            effectId = "shake",
                            effectType = "shake",
                            displayName = "Motion Shake",
                            scalarValues = shakeScalars,
                        )
                    }

                    childElements(el).filter { it.tagName.equals("kf", ignoreCase = true) }.forEach { kf ->
                        val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                        recordKfTime(t)
                        attrAny(kf, "x", "posX")?.toFloatOrNull()?.let { posXKfs += t to normalizeOffset(it) }
                        attrAny(kf, "y", "posY")?.toFloatOrNull()?.let { posYKfs += t to normalizeOffset(it) }
                        attrAny(kf, "scale", "s")?.toFloatOrNull()?.let { scaleKfs += t to normalizeScalePercent(it) }
                        attrAny(kf, "rot", "rotation", "r")?.toFloatOrNull()?.let { rotKfs += t to it }
                    }
                    return
                }

                "transform" -> {
                    attrAny(el, "posX", "x")?.toFloatOrNull()?.let { posXKfs += 0f to normalizeOffset(it) }
                    attrAny(el, "posY", "y")?.toFloatOrNull()?.let { posYKfs += 0f to normalizeOffset(it) }
                    attrAny(el, "scale", "zoom")?.toFloatOrNull()?.let { s ->
                        val pct = normalizeScalePercent(s)
                        scaleKfs += 0f to pct
                        if (pct > 103f) zoomPulse = maxOf(zoomPulse, ((pct - 100f) / 100.0).coerceIn(0.0, 1.0))
                    }
                    attrAny(el, "rotation", "rotate", "rot")?.toDoubleOrNull()?.let {
                        rotationDegrees = it
                        rotKfs += 0f to it.toFloat()
                    }
                    for (child in childElements(el)) {
                        val ct = child.tagName.lowercase(Locale.US)
                        when (ct) {
                            "location", "position", "offset" -> {
                                val vals = parseNumericPair(attrAny(child, "value", "v"))
                                val x = attrAny(child, "x")?.toFloatOrNull() ?: vals.getOrNull(0)
                                val y = attrAny(child, "y")?.toFloatOrNull() ?: vals.getOrNull(1)
                                x?.let { posXKfs += 0f to normalizeOffset(it) }
                                y?.let { posYKfs += 0f to normalizeOffset(it) }
                                childElements(child).filter { it.tagName.equals("kf", true) }.forEach { kf ->
                                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                                    recordKfTime(t)
                                    val kv = parseNumericPair(attrAny(kf, "v", "value"))
                                    (attrAny(kf, "x")?.toFloatOrNull() ?: kv.getOrNull(0))?.let { posXKfs += t to normalizeOffset(it) }
                                    (attrAny(kf, "y")?.toFloatOrNull() ?: kv.getOrNull(1))?.let { posYKfs += t to normalizeOffset(it) }
                                }
                            }
                            "scale" -> {
                                val v = parseNumericPair(attrAny(child, "value", "v")).firstOrNull()
                                v?.let { s ->
                                    val pct = normalizeScalePercent(s)
                                    scaleKfs += 0f to pct
                                    if (pct > 103f) zoomPulse = maxOf(zoomPulse, ((pct - 100f) / 100.0).coerceIn(0.0, 1.0))
                                }
                                childElements(child).filter { it.tagName.equals("kf", true) }.forEach { kf ->
                                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                                    recordKfTime(t)
                                    val sv = parseNumericPair(attrAny(kf, "v", "value")).firstOrNull() ?: return@forEach
                                    scaleKfs += t to normalizeScalePercent(sv)
                                }
                            }
                            "rotation" -> {
                                val r = attrAny(child, "value", "v")?.toDoubleOrNull()
                                r?.let { rotationDegrees = it; rotKfs += 0f to it.toFloat() }
                                childElements(child).filter { it.tagName.equals("kf", true) }.forEach { kf ->
                                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                                    recordKfTime(t)
                                    attrAny(kf, "v", "value")?.toFloatOrNull()?.let { rv -> rotKfs += t to rv }
                                }
                            }
                        }
                    }
                    return
                }

                "effect" -> {
                    val rawFxId = attrAny(el, "id", "type", "name").orEmpty()
                    val fxId = rawFxId.lowercase(Locale.US)
                    val targetLayer = currentLayer ?: ensureFallbackLayer()

                    // Pass-through composition markers: silently ignore without warning
                    if (fxId.contains("copybackground") ||
                        fxId.contains("copybg") ||
                        fxId.contains("passthrough")
                    ) {
                        return
                    }

                    val pretty = mapEffectIdToFriendlyName(fxId)
                    if (pretty != null) modules += pretty

                    if (fxId.contains("curve")) {
                        modules += "Tone Curves"
                        val layerCurves = parseCurvesFromEffectProps(el, RgbCurvesSpec())
                        curves = parseCurvesFromEffectProps(el, curves)
                        if (!layerCurves.isIdentity()) {
                            targetLayer.effects += CcLayerEffectSpec(
                                effectId = rawFxId.ifBlank { "curves" },
                                effectType = "curves",
                                displayName = "Tone Curves",
                                curves = layerCurves,
                            )
                        }
                        return
                    }
                    if (fxId.contains("hsl") || fxId.contains("selectivecolor")) {
                        modules += "HSL Mix"
                        val layerHsl = parseHslFromEffectProps(el, emptyMap())
                        hsl = hsl + layerHsl
                        if (layerHsl.isNotEmpty()) {
                            targetLayer.effects += CcLayerEffectSpec(
                                effectId = rawFxId.ifBlank { "hsl" },
                                effectType = "hsl",
                                displayName = "HSL Mix",
                                hsl = layerHsl,
                            )
                        }
                        return
                    }

                    val fxScalars = linkedMapOf<String, Float>()
                    val fxKeyframes = linkedMapOf<String, MutableList<CcEffectKeyframe>>()
                    val layerDurHint = targetLayer.durationMsHint.takeIf { it > 10f } ?: sceneDurationMs

                    fun addParam(
                        key: String,
                        scalarValue: Float?,
                        kfs: List<CcEffectKeyframe> = emptyList(),
                        summaryAdder: ((Double) -> Unit)? = null,
                    ) {
                        if (kfs.size >= 2) {
                            fxKeyframes.getOrPut(key) { mutableListOf() } += kfs
                            val rep = kfs[kfs.size / 2].value
                            fxScalars[key] = rep
                            summaryAdder?.invoke(rep.toDouble())
                        } else if (kfs.size == 1) {
                            val v = kfs.first().value
                            fxScalars[key] = v
                            summaryAdder?.invoke(v.toDouble())
                        } else if (scalarValue != null) {
                            fxScalars[key] = scalarValue
                            summaryAdder?.invoke(scalarValue.toDouble())
                        }
                    }

                    // Direct attributes on <effect>
                    attrAny(el, "brightness", "bright")?.toDoubleOrNull()?.let {
                        val v = normalizeSignedUnit(it)
                        addParam("brightness", v.toFloat()) { d -> brightness += d }
                    }
                    attrAny(el, "exposure", "exp", "ev")?.toDoubleOrNull()?.let {
                        addParam("exposure", it.toFloat()) { d -> exposure += d }
                    }
                    attrAny(el, "contrast", "con")?.toDoubleOrNull()?.let {
                        val v = normalizeContrastDelta(it)
                        addParam("contrast", v.toFloat()) { d -> contrast += d }
                    }
                    attrAny(el, "saturation", "sat")?.toDoubleOrNull()?.let {
                        val v = normalizeSaturationDelta(it, allowUnitFloat = true)
                        addParam("saturation", v.toFloat()) { d -> saturation += d }
                    }
                    attrAny(el, "vibrance", "vib")?.toDoubleOrNull()?.let {
                        val v = normalizeSignedUnit(it)
                        addParam("vibrance", v.toFloat()) { d -> saturation += d * 35.0 }
                    }
                    attrAny(el, "hue", "hueShift", "hueshift")?.toDoubleOrNull()?.let {
                        addParam("hue_shift", it.toFloat()) { d -> hueShift += d }
                    }
                    attrAny(el, "temperature", "temp")?.toDoubleOrNull()?.let {
                        val v = normalizeTempDelta(it)
                        addParam("temperature", v.toFloat()) { d -> temperature += d }
                    }
                    attrAny(el, "tint")?.toDoubleOrNull()?.let {
                        val v = normalizeTempDelta(it)
                        addParam("tint", v.toFloat()) { d -> tint += d }
                    }
                    attrAny(el, "highlights", "highlight")?.toDoubleOrNull()?.let {
                        val v = normalizeSignedUnit(it)
                        addParam("highlights", v.toFloat()) { d -> highlights += d }
                    }
                    attrAny(el, "shadows", "shadow")?.toDoubleOrNull()?.let {
                        val v = normalizeSignedUnit(it)
                        addParam("shadows", v.toFloat()) { d -> shadows += d }
                    }
                    attrAny(el, "whites", "white")?.toDoubleOrNull()?.let {
                        addParam("whites", normalizeSignedUnit(it).toFloat())
                    }
                    attrAny(el, "blacks", "black")?.toDoubleOrNull()?.let {
                        addParam("blacks", normalizeSignedUnit(it).toFloat())
                    }
                    attrAny(el, "gamma")?.toDoubleOrNull()?.let {
                        addParam("gamma", it.toFloat().coerceIn(0.25f, 3.0f))
                    }
                    attrAny(el, "sharpen")?.toDoubleOrNull()?.let {
                        addParam("sharpen", normalize01Value(it).toFloat())
                    }

                    // Walk nested <property> nodes inside <effect>, preserving EVERY <kf>
                    for (child in childElements(el)) {
                        if (child.tagName.equals("property", true)) {
                            parsePropertyIntoEffect(
                                prop = child,
                                contextFxId = fxId,
                                layerDurationMsHint = layerDurHint,
                                addParam = { key, scalarVal, kfList ->
                                    when (key) {
                                        "brightness" -> addParam(key, scalarVal, kfList) { d -> brightness += d }
                                        "exposure" -> addParam(key, scalarVal, kfList) { d -> exposure += d }
                                        "contrast" -> addParam(key, scalarVal, kfList) { d -> contrast += d }
                                        "saturation" -> addParam(key, scalarVal, kfList) { d -> saturation += d }
                                        "hue_shift" -> addParam(key, scalarVal, kfList) { d -> hueShift += d }
                                        "temperature" -> addParam(key, scalarVal, kfList) { d -> temperature += d }
                                        "tint" -> addParam(key, scalarVal, kfList) { d -> tint += d }
                                        "highlights" -> addParam(key, scalarVal, kfList) { d -> highlights += d }
                                        "shadows" -> addParam(key, scalarVal, kfList) { d -> shadows += d }
                                        "blur" -> addParam(key, scalarVal, kfList) { d -> blurRadius = maxOf(blurRadius, d) }
                                        "glow" -> addParam(key, scalarVal, kfList) { d -> glowIntensity = maxOf(glowIntensity, d) }
                                        "vignette" -> addParam(key, scalarVal, kfList) { d -> vignetteIntensity = maxOf(vignetteIntensity, d) }
                                        "grain" -> addParam(key, scalarVal, kfList) { d -> grainAmount = maxOf(grainAmount, d) }
                                        "shake" -> addParam(key, scalarVal, kfList) { d -> shakeIntensity = maxOf(shakeIntensity, d) }
                                        else -> addParam(key, scalarVal, kfList, null)
                                    }
                                },
                                onSpeed = { speedMultiplier = it },
                                onPosXKf = { t, v -> recordKfTime(t); posXKfs += t to v },
                                onPosYKf = { t, v -> recordKfTime(t); posYKfs += t to v },
                                onScaleKf = { t, v -> recordKfTime(t); scaleKfs += t to v },
                                onRotKf = { t, v -> recordKfTime(t); rotKfs += t to v },
                            )
                        } else {
                            walkElement(child, targetLayer, fxId)
                        }
                    }

                    // Fallback / colorize / chromatic / gradient defaults when attributes sit on <effect>
                    if ((fxId.contains("glow") || fxId.contains("bloom") || fxId.contains("halation")) &&
                        !fxScalars.containsKey("glow")
                    ) {
                        val direct = attrAny(el, "intensity", "alpha", "radius", "strength")?.toDoubleOrNull()
                        val g = normalize01Value(direct ?: 0.50)
                        addParam("glow", g.toFloat()) { d -> glowIntensity = maxOf(glowIntensity, d) }
                    }
                    if (fxId.contains("blur") && !fxScalars.containsKey("blur")) {
                        val direct = attrAny(el, "strength", "radius", "amount")?.toDoubleOrNull()
                        val b = normalizeBlurRadius(direct ?: 0.25)
                        addParam("blur", b.toFloat()) { d -> blurRadius = maxOf(blurRadius, d) }
                    }
                    if (fxId.contains("vignette") && !fxScalars.containsKey("vignette")) {
                        val direct = attrAny(el, "size", "strength", "intensity", "amount")?.toDoubleOrNull()
                        val v = normalize01Value(direct ?: 0.4)
                        addParam("vignette", v.toFloat()) { d -> vignetteIntensity = maxOf(vignetteIntensity, d) }
                    }
                    if ((fxId.contains("grain") || fxId.contains("noise")) && !fxScalars.containsKey("grain")) {
                        val direct = attrAny(el, "strength", "amount", "intensity")?.toDoubleOrNull()
                        val g = normalize01Value(direct ?: 0.35)
                        addParam("grain", g.toFloat()) { d -> grainAmount = maxOf(grainAmount, d) }
                    }
                    if ((fxId.contains("chromatic") || fxId.contains("rgbsplit") || fxId.contains("aberration")) &&
                        !fxScalars.containsKey("chromatic_aberration")
                    ) {
                        val direct = attrAny(el, "strength", "amount", "intensity", "shift")?.toDoubleOrNull()
                        addParam("chromatic_aberration", normalize01Value(direct ?: 0.35).toFloat())
                    }
                    if ((fxId.contains("sharpen") || fxId.contains("unsharp")) &&
                        !fxScalars.containsKey("sharpen")
                    ) {
                        val direct = attrAny(el, "strength", "amount", "intensity")?.toDoubleOrNull()
                        addParam("sharpen", normalize01Value(direct ?: 0.45).toFloat())
                    }
                    if ((fxId.contains("gradient") || fxId.contains("colorize")) &&
                        !fxScalars.containsKey("gradient")
                    ) {
                        val direct = attrAny(el, "alpha", "opacity", "strength", "amount")?.toDoubleOrNull()
                        addParam("gradient", normalize01Value(direct ?: 0.28).toFloat())
                        if (!fxScalars.containsKey("grad_r")) {
                            val hex = attrAny(el, "color", "color1", "tintColor")
                            val rgb = parseHexRgb(hex) ?: Triple(0.88f, 0.52f, 0.85f)
                            fxScalars["grad_r"] = rgb.first
                            fxScalars["grad_g"] = rgb.second
                            fxScalars["grad_b"] = rgb.third
                        }
                    }
                    if ((fxId.contains("oscillate") || fxId.contains("shake") || fxId.contains("jitter")) &&
                        !fxScalars.containsKey("shake")
                    ) {
                        val direct = attrAny(el, "magnitude", "mag", "amplitude", "strength", "angle")?.toDoubleOrNull()
                        val sh = normalize01Value(direct ?: 0.45)
                        addParam("shake", sh.toFloat()) { d -> shakeIntensity = maxOf(shakeIntensity, d) }
                    }

                    val enabledAttr = attrAny(el, "enabled", "isEnabled")?.let { !it.equals("false", true) } ?: true
                    if (fxScalars.isNotEmpty() || fxKeyframes.isNotEmpty()) {
                        val resolvedDisplay = pretty ?: cleanEffectDisplayName(rawFxId)
                        targetLayer.effects += CcLayerEffectSpec(
                            effectId = rawFxId.ifBlank { "effect" },
                            effectType = inferEffectType(fxId, fxScalars.keys),
                            displayName = resolvedDisplay,
                            enabled = enabledAttr,
                            scalarValues = fxScalars.toMap(),
                            keyframes = fxKeyframes.mapValues { (_, list) -> list.sortedBy { it.time01 } },
                        )
                    } else if (rawFxId.isNotBlank() && pretty == null && !fxId.contains("transform")) {
                        val friendlyUnsupported = "Unsupported effect: ${cleanEffectDisplayName(rawFxId)}"
                        targetLayer.unsupported += friendlyUnsupported
                        unsupportedAll += friendlyUnsupported
                    }
                    return
                }

                "property" -> {
                    val targetLayer = currentLayer ?: ensureFallbackLayer()
                    val fxScalars = linkedMapOf<String, Float>()
                    val fxKeyframes = linkedMapOf<String, MutableList<CcEffectKeyframe>>()
                    val layerDurHint = targetLayer.durationMsHint.takeIf { it > 10f } ?: sceneDurationMs
                    parsePropertyIntoEffect(
                        prop = el,
                        contextFxId = curEffectId,
                        layerDurationMsHint = layerDurHint,
                        addParam = { key, scalarVal, kfList ->
                            if (kfList.isNotEmpty()) {
                                fxKeyframes[key] = kfList.toMutableList()
                            }
                            val rep = when {
                                kfList.isNotEmpty() -> kfList[kfList.size / 2].value
                                scalarVal != null -> scalarVal
                                else -> return@parsePropertyIntoEffect
                            }
                            fxScalars[key] = rep
                            when (key) {
                                "brightness" -> brightness += rep
                                "exposure" -> exposure += rep
                                "contrast" -> contrast += rep
                                "saturation" -> saturation += rep
                                "hue_shift" -> hueShift += rep
                                "temperature" -> temperature += rep
                                "tint" -> tint += rep
                                "highlights" -> highlights += rep
                                "shadows" -> shadows += rep
                                "blur" -> blurRadius = maxOf(blurRadius, rep.toDouble())
                                "glow" -> glowIntensity = maxOf(glowIntensity, rep.toDouble())
                                "vignette" -> vignetteIntensity = maxOf(vignetteIntensity, rep.toDouble())
                                "grain" -> grainAmount = maxOf(grainAmount, rep.toDouble())
                                "shake" -> shakeIntensity = maxOf(shakeIntensity, rep.toDouble())
                            }
                        },
                        onSpeed = { speedMultiplier = it },
                        onPosXKf = { t, v -> recordKfTime(t); posXKfs += t to v },
                        onPosYKf = { t, v -> recordKfTime(t); posYKfs += t to v },
                        onScaleKf = { t, v -> recordKfTime(t); scaleKfs += t to v },
                        onRotKf = { t, v -> recordKfTime(t); rotKfs += t to v },
                    )
                    if (fxScalars.isNotEmpty() || fxKeyframes.isNotEmpty()) {
                        targetLayer.effects += CcLayerEffectSpec(
                            effectId = curEffectId.ifBlank { "property" },
                            effectType = inferEffectType(curEffectId, fxScalars.keys),
                            displayName = "Color Grade",
                            scalarValues = fxScalars.toMap(),
                            keyframes = fxKeyframes,
                        )
                    }
                    return
                }

                else -> Unit
            }

            for (child in childElements(el)) {
                walkElement(child, currentLayer, curEffectId)
            }
        }

        walkElement(root, null)

        // Merge any parsed position/scale/rotation keyframes into normalized keyframesJson
        if (keyframes.isEmpty() && (posXKfs.isNotEmpty() || posYKfs.isNotEmpty() || scaleKfs.isNotEmpty() || rotKfs.isNotEmpty())) {
            val allTimes = (posXKfs.map { it.first } + posYKfs.map { it.first } + scaleKfs.map { it.first } + rotKfs.map { it.first })
                .distinct()
                .sorted()
            val denom = maxKfTimeMs.coerceAtLeast(1f)
            if (allTimes.size >= 2) {
                allTimes.forEach { t ->
                    val pos01 = if (maxKfTimeMs <= 1.05f) t.coerceIn(0f, 1f) else (t / denom).coerceIn(0f, 1f)
                    val x = sampleScalarAt(posXKfs, t, 0f)
                    val y = sampleScalarAt(posYKfs, t, 0f)
                    val sc = sampleScalarAt(scaleKfs, t, 100f)
                    val rot = sampleScalarAt(rotKfs, t, rotationDegrees.toFloat())
                    keyframes += PresetNormalizedKeyframe(
                        position01 = pos01,
                        posX = x,
                        posY = y,
                        zoomPercent = sc,
                        rotateDeg = rot,
                    )
                }
                if (shakeIntensity == 0.0) {
                    val maxMotion = maxOf(
                        posXKfs.maxOfOrNull { abs(it.second) } ?: 0f,
                        posYKfs.maxOfOrNull { abs(it.second) } ?: 0f,
                        (rotKfs.maxOfOrNull { abs(it.second) } ?: 0f) / 25f,
                    )
                    if (maxMotion > 0.02f) {
                        shakeIntensity = maxMotion.toDouble().coerceIn(0.1, 1.0)
                    }
                }
            } else {
                scaleKfs.firstOrNull()?.second?.let { pct ->
                    if (pct > 103f) zoomPulse = maxOf(zoomPulse, ((pct - 100f) / 100.0).coerceIn(0.0, 1.0))
                }
                rotKfs.firstOrNull()?.second?.let { r ->
                    if (rotationDegrees == 0.0) rotationDegrees = r.toDouble()
                }
            }
        }

        val finalLayers = if (storedLayers.isNotEmpty()) {
            storedLayers
        } else {
            parsedLayers.map { it.build() }
        }
        if (modules.isEmpty()) modules += "Color Grade"
        val resolvedCategory = if (category.isNotBlank()) category else inferCategory(
            exposure = exposure,
            contrast = contrast,
            saturation = saturation,
            brightness = brightness,
            temperature = temperature,
            glow = glowIntensity,
            grain = grainAmount,
            vignette = vignetteIntensity,
            shake = shakeIntensity,
            zoomPulse = zoomPulse,
            blur = blurRadius,
            speed = speedMultiplier,
        )

        val finalDesc = description.ifBlank {
            val layerSuffix = if (finalLayers.size > 1) " • ${finalLayers.size} layers" else ""
            "XML CC (${modules.take(4).joinToString(", ")})$layerSuffix"
        }

        val keyframesEncoded = if (keyframes.isNotEmpty()) PresetKeyframeStretchHelper.encode(keyframes) else ""
        val curvesEncoded = CcPreset.encodeCurves(curves)
        val hslEncoded = CcPreset.encodeHsl(hsl)
        val layersEncoded = CcPreset.encodeLayers(finalLayers)

        return CcPreset(
            name = name,
            fileName = normalizeXmlFileName(fileName),
            category = resolvedCategory,
            description = finalDesc,
            sourceType = "imported_xml",
            presetFormat = "XML_CC",
            ccVersion = ccVersion,
            folderName = folderName,
            effectModules = modules.toList(),
            tags = tags.toList(),
            brightness = brightness,
            exposure = exposure,
            contrast = contrast,
            saturation = saturation,
            hueShift = hueShift,
            temperature = temperature,
            tint = tint,
            highlights = highlights,
            shadows = shadows,
            glowIntensity = glowIntensity,
            vignetteIntensity = vignetteIntensity,
            grainAmount = grainAmount,
            blurRadius = blurRadius,
            zoomPulse = zoomPulse,
            shakeIntensity = shakeIntensity,
            speedMultiplier = speedMultiplier,
            rotationDegrees = rotationDegrees,
            letterboxRatio = letterboxRatio,
            colorTintHex = colorTintHex,
            curvesJson = curvesEncoded,
            hslJson = hslEncoded,
            keyframesJson = keyframesEncoded,
            layersJson = layersEncoded,
            unsupportedEffects = unsupportedAll.toList(),
            lutSize = lutSize,
            lutData = lutData,
            rawHeaderSnippet = rawSnippet,
        ).clamped()
    }

    private fun parsePropertyIntoEffect(
        prop: Element,
        contextFxId: String,
        layerDurationMsHint: Float,
        addParam: (key: String, scalar: Float?, keyframes: List<CcEffectKeyframe>) -> Unit,
        onSpeed: (Double) -> Unit,
        onPosXKf: (Float, Float) -> Unit,
        onPosYKf: (Float, Float) -> Unit,
        onScaleKf: (Float, Float) -> Unit,
        onRotKf: (Float, Float) -> Unit,
    ) {
        val pName = attrAny(prop, "name", "id", "key").orEmpty().lowercase(Locale.US)
        val rawVal = attrAny(prop, "value", "v")
        val kfs = childElements(prop).filter { it.tagName.equals("kf", true) }
        val scalarRaw = rawVal?.toDoubleOrNull()
            ?: kfs.firstOrNull()?.let { attrAny(it, "v", "value")?.toDoubleOrNull() }

        val maxRawTime = kfs.mapNotNull { attrAny(it, "t", "time")?.toFloatOrNull() }.maxOrNull() ?: 1f
        val timeDenom = when {
            maxRawTime <= 1.05f -> 1f
            layerDurationMsHint > 10f && maxRawTime <= layerDurationMsHint * 1.15f -> layerDurationMsHint
            else -> maxRawTime.coerceAtLeast(1f)
        }

        fun extractScalarKeyframes(transform: (Double) -> Float): List<CcEffectKeyframe> {
            if (kfs.isEmpty()) return emptyList()
            return kfs.mapNotNull { kf ->
                val rawT = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                val t01 = if (timeDenom <= 1.05f) rawT.coerceIn(0f, 1f) else (rawT / timeDenom).coerceIn(0f, 1f)
                val v = attrAny(kf, "v", "value")?.toDoubleOrNull() ?: return@mapNotNull null
                val easing = mapEasingAttr(attrAny(kf, "e", "easing"))
                CcEffectKeyframe(time01 = t01, value = transform(v), easing = easing)
            }.sortedBy { it.time01 }
        }

        when {
            pName == "brightness" || pName == "bright" || pName == "offset" -> {
                val conv: (Double) -> Float = { normalizeSignedUnit(it).toFloat() }
                addParam("brightness", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "exposure" || pName == "exp" || pName == "ev" -> {
                val conv: (Double) -> Float = { it.toFloat().coerceIn(-2f, 2f) }
                addParam("exposure", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "gamma" -> {
                val conv: (Double) -> Float = { it.toFloat().coerceIn(0.25f, 3.0f) }
                addParam("gamma", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "contrast" || pName == "con" -> {
                val conv: (Double) -> Float = { normalizeContrastDelta(it).toFloat() }
                addParam("contrast", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "saturation" || pName == "sat" -> {
                val conv: (Double) -> Float = { normalizeSaturationDelta(it, allowUnitFloat = true).toFloat() }
                addParam("saturation", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "vibrance" || pName == "vib" -> {
                val conv: (Double) -> Float = { normalizeSignedUnit(it).toFloat() }
                addParam("vibrance", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "hue" || pName == "hueshift" || pName == "shift" -> {
                val conv: (Double) -> Float = { it.toFloat().coerceIn(-180f, 180f) }
                addParam("hue_shift", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "temperature" || pName == "temp" || pName == "warmth" || pName == "kelvin" -> {
                val conv: (Double) -> Float = { normalizeTempDelta(it).toFloat() }
                addParam("temperature", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "tint" || pName == "greenmagenta" -> {
                val conv: (Double) -> Float = { normalizeTempDelta(it).toFloat() }
                addParam("tint", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "highlights" || pName == "highlight" -> {
                val conv: (Double) -> Float = { normalizeSignedUnit(it).toFloat() }
                addParam("highlights", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "shadows" || pName == "shadow" -> {
                val conv: (Double) -> Float = { normalizeSignedUnit(it).toFloat() }
                addParam("shadows", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "whites" || pName == "white" || pName == "whitepoint" || pName == "inwhite" -> {
                val conv: (Double) -> Float = { d ->
                    if (pName.contains("point") || pName.contains("inwhite")) {
                        (1.0 - d).coerceIn(-0.8, 0.8).toFloat()
                    } else {
                        normalizeSignedUnit(d).toFloat()
                    }
                }
                addParam("whites", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "blacks" || pName == "black" || pName == "blackpoint" || pName == "inblack" -> {
                val conv: (Double) -> Float = { d ->
                    if (pName.contains("point") || pName.contains("inblack")) {
                        (-d).coerceIn(-0.8, 0.8).toFloat()
                    } else {
                        normalizeSignedUnit(d).toFloat()
                    }
                }
                addParam("blacks", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName.contains("sharpen") || ((contextFxId.contains("sharpen") || contextFxId.contains("unsharp")) &&
                (pName == "strength" || pName == "amount" || pName == "intensity")) -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("sharpen", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName.contains("blur") || (contextFxId.contains("blur") && (pName == "strength" || pName == "radius" || pName == "amount")) -> {
                val conv: (Double) -> Float = { normalizeBlurRadius(it).toFloat() }
                addParam("blur", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName.contains("glow") || ((contextFxId.contains("glow") || contextFxId.contains("bloom") || contextFxId.contains("halation")) &&
                (pName == "intensity" || pName == "alpha" || pName == "strength" || pName == "radius" || pName == "amount")) -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("glow", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName.contains("vignette") || (contextFxId.contains("vignette") && (pName == "strength" || pName == "intensity" || pName == "size" || pName == "amount")) -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("vignette", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName.contains("grain") || pName.contains("noise") || ((contextFxId.contains("grain") || contextFxId.contains("noise")) &&
                (pName == "strength" || pName == "amount" || pName == "intensity")) -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("grain", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName.contains("chromatic") || pName.contains("aberration") ||
                ((contextFxId.contains("chromatic") || contextFxId.contains("rgbsplit") || contextFxId.contains("aberration")) &&
                    (pName == "strength" || pName == "amount" || pName == "intensity" || pName == "shift")) -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("chromatic_aberration", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            (contextFxId.contains("gradient") || contextFxId.contains("colorize")) &&
                (pName == "alpha" || pName == "opacity" || pName == "strength" || pName == "amount" || pName == "mix") -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("gradient", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            (contextFxId.contains("gradient") || contextFxId.contains("colorize")) && pName.contains("color") -> {
                val hex = rawVal ?: kfs.firstOrNull()?.let { attrAny(it, "v", "value") }
                parseHexRgb(hex)?.let { (r, g, b) ->
                    addParam("grad_r", r, emptyList())
                    addParam("grad_g", g, emptyList())
                    addParam("grad_b", b, emptyList())
                }
            }
            contextFxId.contains("colorbalance") && (pName == "red" || pName == "r" || pName == "blue" || pName == "b" || pName == "green" || pName == "g") -> {
                val v = scalarRaw?.toFloat() ?: 0f
                when (pName) {
                    "red", "r" -> addParam("temperature", (v * 0.45f).coerceIn(-1f, 1f), extractScalarKeyframes { (it * 0.45).toFloat() })
                    "blue", "b" -> addParam("temperature", (-v * 0.45f).coerceIn(-1f, 1f), extractScalarKeyframes { (-it * 0.45).toFloat() })
                    "green", "g" -> addParam("tint", (-v * 0.45f).coerceIn(-1f, 1f), extractScalarKeyframes { (-it * 0.45).toFloat() })
                }
            }
            pName.contains("shake") || pName == "magnitude" || pName == "amplitude" ||
                ((contextFxId.contains("oscillate") || contextFxId.contains("shake") || contextFxId.contains("jitter")) &&
                    (pName == "mag" || pName == "strength" || pName == "angle")) -> {
                val conv: (Double) -> Float = { normalize01Value(it).toFloat() }
                addParam("shake", scalarRaw?.let(conv), extractScalarKeyframes(conv))
            }
            pName == "speed" || pName == "speedmultiplier" -> scalarRaw?.let { onSpeed(it) }
            pName == "posx" || pName == "x" -> {
                kfs.forEach { kf ->
                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                    attrAny(kf, "v", "value")?.toFloatOrNull()?.let { onPosXKf(t, normalizeOffset(it)) }
                }
            }
            pName == "posy" || pName == "y" -> {
                kfs.forEach { kf ->
                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                    attrAny(kf, "v", "value")?.toFloatOrNull()?.let { onPosYKf(t, normalizeOffset(it)) }
                }
            }
            pName == "scale" || pName == "zoom" -> {
                kfs.forEach { kf ->
                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                    attrAny(kf, "v", "value")?.toFloatOrNull()?.let { onScaleKf(t, normalizeScalePercent(it)) }
                }
            }
            pName == "rotation" || pName == "rotate" || pName == "angle" -> {
                kfs.forEach { kf ->
                    val t = attrAny(kf, "t", "time")?.toFloatOrNull() ?: 0f
                    attrAny(kf, "v", "value")?.toFloatOrNull()?.let { onRotKf(t, it) }
                }
            }
        }
    }

    private fun parseJsonOrNvPresets(cleanFileName: String, utf8Text: String): List<CcPreset> {
        val isNv = cleanFileName.endsWith(".nv", ignoreCase = true)
        runCatching {
            if (utf8Text.startsWith("[")) {
                val arr = json.decodeFromString<List<PortableCcPayload>>(utf8Text)
                if (arr.isNotEmpty()) {
                    return arr.map { decoded -> payloadToCcPreset(cleanFileName, decoded, isNv) }
                }
            }
        }
        runCatching {
            val single = json.decodeFromString<PortableCcPayload>(utf8Text)
            if (single.name.isNotBlank()) {
                return listOf(payloadToCcPreset(cleanFileName, single, isNv))
            }
        }
        return runCatching {
            val el = json.parseToJsonElement(utf8Text)
            val objList: List<JsonObject> = when (el) {
                is JsonArray -> el.mapNotNull { it as? JsonObject }
                is JsonObject -> {
                    val children = (el["presets"] as? JsonArray) ?: (el["ccs"] as? JsonArray) ?: (el["nodes"] as? JsonArray)
                    if (children != null && el["name"] == null) {
                        children.mapNotNull { it as? JsonObject }
                    } else {
                        listOf(el)
                    }
                }
                else -> emptyList()
            }
            objList.mapIndexed { idx, obj ->
                val subName = if (idx == 0) cleanDisplayName(cleanFileName) else "${cleanDisplayName(cleanFileName)} ${idx + 1}"
                val title = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: subName
                val b = obj["brightness"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val exp = obj["exposure"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val rawCon = obj["contrast"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val con = if (rawCon in 0.5..2.5 && abs(rawCon - 1.0) < 0.99) rawCon - 1.0 else rawCon
                val sat = obj["saturation"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val temp = obj["temperature"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val tnt = obj["tint"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val hi = obj["highlights"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val sh = obj["shadows"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val glow = obj["glow"]?.jsonPrimitive?.doubleOrNull ?: obj["glowIntensity"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val vig = obj["vignette"]?.jsonPrimitive?.doubleOrNull ?: obj["vignetteIntensity"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val grain = obj["grain"]?.jsonPrimitive?.doubleOrNull ?: obj["grainAmount"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val blur = obj["blur"]?.jsonPrimitive?.doubleOrNull ?: obj["blurRadius"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val shake = obj["shake"]?.jsonPrimitive?.doubleOrNull ?: obj["shakeIntensity"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val zoomP = obj["zoomPulse"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val spd = obj["speed"]?.jsonPrimitive?.doubleOrNull ?: obj["speedMultiplier"]?.jsonPrimitive?.doubleOrNull ?: 1.0
                val cat = obj["category"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: inferCategory(exp, con, sat, b, temp, glow, grain, vig, shake, zoomP, blur, spd)
                CcPreset(
                    name = title,
                    fileName = normalizeXmlFileName(cleanFileName),
                    category = cat,
                    description = obj["description"]?.jsonPrimitive?.contentOrNull ?: "Imported CC preset",
                    sourceType = if (isNv) "imported_nv" else "imported_json",
                    presetFormat = "XML_CC",
                    ccVersion = if (isNv) "LUNA Node (.nv)" else "LUNA JSON CC",
                    folderName = "My CCs",
                    effectModules = listOf("Color Grade"),
                    tags = listOf("XML CC"),
                    brightness = b,
                    exposure = exp,
                    contrast = con,
                    saturation = sat,
                    temperature = temp,
                    tint = tnt,
                    highlights = hi,
                    shadows = sh,
                    glowIntensity = glow,
                    vignetteIntensity = vig,
                    grainAmount = grain,
                    blurRadius = blur,
                    zoomPulse = zoomP,
                    shakeIntensity = shake,
                    speedMultiplier = spd,
                    rawHeaderSnippet = utf8Text.take(360),
                ).clamped()
            }
        }.getOrDefault(emptyList())
    }

    private fun payloadToCcPreset(fileName: String, decoded: PortableCcPayload, isNv: Boolean): CcPreset {
        return CcPreset(
            name = decoded.name.ifBlank { cleanDisplayName(fileName) },
            fileName = normalizeXmlFileName(fileName),
            category = decoded.category.ifBlank { PresetCategory.COLOR_GRADE.label },
            description = decoded.description.ifBlank { "Imported CC preset" },
            sourceType = if (isNv) "imported_nv" else "imported_json",
            presetFormat = if (decoded.lutData.isNotBlank() && decoded.lutSize >= 2) "CUBE_LUT" else "XML_CC",
            ccVersion = decoded.ccVersion.ifBlank { "LUNA XML CC v1" },
            folderName = decoded.folderName.ifBlank { "My CCs" }.let { if (it.equals("General", true)) "My CCs" else it },
            effectModules = decoded.effectModules.ifEmpty { listOf("Color Grade") },
            tags = decoded.tags.ifEmpty { listOf("XML CC") },
            brightness = decoded.brightness,
            exposure = decoded.exposure,
            contrast = decoded.contrast,
            saturation = decoded.saturation,
            hueShift = decoded.hueShift,
            temperature = decoded.temperature,
            tint = decoded.tint,
            highlights = decoded.highlights,
            shadows = decoded.shadows,
            glowIntensity = decoded.glowIntensity,
            vignetteIntensity = decoded.vignetteIntensity,
            grainAmount = decoded.grainAmount,
            blurRadius = decoded.blurRadius,
            zoomPulse = decoded.zoomPulse,
            shakeIntensity = decoded.shakeIntensity,
            speedMultiplier = decoded.speedMultiplier,
            rotationDegrees = decoded.rotationDegrees,
            letterboxRatio = decoded.letterboxRatio,
            colorTintHex = decoded.colorTintHex,
            curvesJson = decoded.curvesJson,
            hslJson = decoded.hslJson,
            keyframesJson = decoded.keyframesJson,
            layersJson = decoded.layersJson,
            unsupportedEffects = decoded.unsupportedEffects,
            lutSize = decoded.lutSize,
            lutData = decoded.lutData,
        ).clamped()
    }

    private fun parseFallbackKeyValueCc(fileName: String, text: String): CcPreset {
        fun findNum(vararg keys: String): Double? {
            for (k in keys) {
                val rx = Regex("""(?i)\b${Regex.escape(k)}\b\s*[:=]\s*([-+]?\d+(?:\.\d+)?)""")
                val m = rx.find(text)
                if (m != null) return m.groupValues[1].toDoubleOrNull()
            }
            return null
        }
        val b = findNum("brightness", "bright") ?: 0.0
        val exp = findNum("exposure", "ev") ?: 0.0
        val con = findNum("contrast", "con") ?: 0.0
        val sat = findNum("saturation", "sat") ?: 0.0
        val temp = findNum("temperature", "temp") ?: 0.0
        val tnt = findNum("tint") ?: 0.0
        val hi = findNum("highlights", "highlight") ?: 0.0
        val sh = findNum("shadows", "shadow") ?: 0.0
        val blur = findNum("blur", "blurRadius") ?: 0.0
        val glow = findNum("glow", "glowIntensity") ?: 0.0
        val vig = findNum("vignette", "vignetteIntensity") ?: 0.0
        val grain = findNum("grain", "grainAmount") ?: 0.0
        val shake = findNum("shake", "shakeIntensity") ?: 0.0
        val spd = findNum("speed", "speedMultiplier") ?: 1.0
        return CcPreset(
            name = cleanDisplayName(fileName),
            fileName = normalizeXmlFileName(fileName),
            category = inferCategory(exp, con, sat, b, temp, glow, grain, vig, shake, 0.0, blur, spd),
            description = "Imported CC preset",
            sourceType = "imported_xml",
            presetFormat = "XML_CC",
            ccVersion = "LUNA XML CC v1",
            folderName = "My CCs",
            effectModules = listOf("Color Grade"),
            tags = listOf("XML CC"),
            brightness = b,
            exposure = exp,
            contrast = con,
            saturation = sat,
            temperature = temp,
            tint = tnt,
            highlights = hi,
            shadows = sh,
            blurRadius = blur,
            glowIntensity = glow,
            vignetteIntensity = vig,
            grainAmount = grain,
            shakeIntensity = shake,
            speedMultiplier = spd,
            rawHeaderSnippet = text.take(360),
        ).clamped()
    }

    /**
     * Serializes any [CcPreset] into a clean XML CC document for sharing, exporting, and lossless round-tripping.
     */
    fun serializeToXmlCc(preset: CcPreset): String {
        val safe = preset.clamped()
        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.newDocument()

        val root = doc.createElement("cc").apply {
            setAttribute("format", "luna_xml_cc_v1")
            setAttribute("name", safe.name)
            setAttribute("category", safe.category)
            setAttribute("folder", safe.folderName.ifBlank { "My CCs" })
            setAttribute("ccVersion", safe.ccVersion.ifBlank { "LUNA XML CC v1" })
            if (safe.description.isNotBlank()) setAttribute("description", safe.description)
            if (safe.tags.isNotEmpty()) setAttribute("tags", safe.tags.joinToString(","))
            if (safe.effectModules.isNotEmpty()) setAttribute("effectModules", safe.effectModules.joinToString(","))
            if (safe.unsupportedEffects.isNotEmpty()) setAttribute("unsupportedEffects", safe.unsupportedEffects.joinToString("|"))
            if (safe.lutSize >= 2 && safe.lutData.isNotBlank()) {
                setAttribute("lutSize", safe.lutSize.toString())
                setAttribute("lutData", safe.lutData)
            }
        }
        doc.appendChild(root)

        val colorEl = doc.createElement("color").apply {
            setAttribute("brightness", fmt(safe.brightness))
            setAttribute("exposure", fmt(safe.exposure))
            setAttribute("contrast", fmt(safe.contrast))
            setAttribute("saturation", fmt(safe.saturation))
            setAttribute("hueShift", fmt(safe.hueShift))
            setAttribute("temperature", fmt(safe.temperature))
            setAttribute("tint", fmt(safe.tint))
            setAttribute("highlights", fmt(safe.highlights))
            setAttribute("shadows", fmt(safe.shadows))
            if (safe.colorTintHex != "#000000") setAttribute("colorTintHex", safe.colorTintHex)
        }
        root.appendChild(colorEl)

        val opticsEl = doc.createElement("optics").apply {
            setAttribute("glow", fmt(safe.glowIntensity))
            setAttribute("vignette", fmt(safe.vignetteIntensity))
            setAttribute("grain", fmt(safe.grainAmount))
            setAttribute("blur", fmt(safe.blurRadius))
            setAttribute("letterbox", fmt(safe.letterboxRatio))
        }
        root.appendChild(opticsEl)

        val motionEl = doc.createElement("shake").apply {
            setAttribute("strength", fmt(safe.shakeIntensity))
            setAttribute("zoomPulse", fmt(safe.zoomPulse))
            setAttribute("rotation", fmt(safe.rotationDegrees))
            setAttribute("speed", fmt(safe.speedMultiplier))
        }
        root.appendChild(motionEl)

        if (safe.curvesJson.isNotBlank()) {
            val curvesSpec = CcPreset.decodeCurves(safe.curvesJson)
            if (curvesSpec != null) {
                val curvesEl = doc.createElement("curves")
                fun appendChan(tag: String, pts: List<CurvePoint>) {
                    val ch = doc.createElement(tag)
                    ch.setAttribute("points", pts.joinToString(";") { "${fmt(it.x.toDouble())},${fmt(it.y.toDouble())}" })
                    curvesEl.appendChild(ch)
                }
                appendChan("rgb", curvesSpec.white)
                appendChan("r", curvesSpec.red)
                appendChan("g", curvesSpec.green)
                appendChan("b", curvesSpec.blue)
                root.appendChild(curvesEl)
            } else {
                val cj = doc.createElement("curvesJson")
                cj.textContent = safe.curvesJson
                root.appendChild(cj)
            }
        }

        if (safe.hslJson.isNotBlank()) {
            val hslMap = CcPreset.decodeHsl(safe.hslJson)
            if (hslMap.isNotEmpty()) {
                val hslEl = doc.createElement("hsl")
                hslMap.forEach { (band, adj) ->
                    val bEl = doc.createElement("band").apply {
                        setAttribute("color", band.name.lowercase(Locale.US))
                        setAttribute("hue", fmt(adj.hue.toDouble()))
                        setAttribute("sat", fmt(adj.saturation.toDouble()))
                        setAttribute("lum", fmt(adj.lightness.toDouble()))
                    }
                    hslEl.appendChild(bEl)
                }
                root.appendChild(hslEl)
            } else {
                val hj = doc.createElement("hslJson")
                hj.textContent = safe.hslJson
                root.appendChild(hj)
            }
        }

        if (safe.keyframesJson.isNotBlank()) {
            val kfEl = doc.createElement("keyframesJson")
            kfEl.textContent = safe.keyframesJson
            root.appendChild(kfEl)
        }

        if (safe.layersJson.isNotBlank()) {
            val layersEl = doc.createElement("layersJson")
            layersEl.textContent = safe.layersJson
            root.appendChild(layersEl)
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    // --- Helpers ---

    private fun fmt(v: Double): String = String.format(Locale.US, "%.4f", v)

    private fun parseDomSafely(xmlText: String): Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        factory.newDocumentBuilder().parse(InputSource(StringReader(xmlText)))
    }.getOrNull()

    private fun childElements(el: Element): List<Element> {
        val out = mutableListOf<Element>()
        val children = el.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && n is Element) out += n
        }
        return out
    }

    private fun attrAny(el: Element, vararg keys: String): String? {
        for (k in keys) {
            if (el.hasAttribute(k)) return el.getAttribute(k)
        }
        val attrs = el.attributes
        for (i in 0 until attrs.length) {
            val item = attrs.item(i)
            val name = item.nodeName.lowercase(Locale.US)
            if (keys.any { it.lowercase(Locale.US) == name }) return item.nodeValue
        }
        return null
    }

    private fun childTextAny(el: Element, vararg tags: String): String? {
        for (c in childElements(el)) {
            if (tags.any { it.equals(c.tagName, ignoreCase = true) }) {
                return c.textContent?.trim()
            }
        }
        return null
    }

    private fun readDoubleAttrOrChild(el: Element, vararg keys: String): Double? {
        attrAny(el, *keys)?.toDoubleOrNull()?.let { return it }
        childTextAny(el, *keys)?.toDoubleOrNull()?.let { return it }
        return null
    }

    private fun parseCurvesElement(el: Element, existing: RgbCurvesSpec): RgbCurvesSpec {
        var cur = existing
        val directPts = parseCurvePointsFromElement(el)
        if (directPts.size >= 2) {
            val channel = attrAny(el, "channel", "target", "name") ?: "rgb"
            cur = assignCurveChannel(cur, channel, directPts)
        }
        for (c in childElements(el)) {
            val tag = c.tagName.lowercase(Locale.US)
            val channel = attrAny(c, "channel", "name") ?: tag
            val pts = parseCurvePointsFromElement(c)
            if (pts.size >= 2) {
                cur = assignCurveChannel(cur, channel, pts)
            }
        }
        return cur
    }

    private fun parseCurvesFromEffectProps(effectEl: Element, existing: RgbCurvesSpec): RgbCurvesSpec {
        var cur = existing
        for (c in childElements(effectEl)) {
            val pName = attrAny(c, "name", "channel", "id") ?: c.tagName
            val pts = parseCurvePointsFromElement(c)
            if (pts.size >= 2) {
                cur = assignCurveChannel(cur, pName, pts)
            }
        }
        return cur
    }

    private fun parseCurvePointsFromElement(el: Element): List<CurvePoint> {
        val pts = mutableListOf<CurvePoint>()
        val rawAttr = attrAny(el, "points", "pts", "value", "v")
        if (!rawAttr.isNullOrBlank()) {
            pts += parseCurvePointString(rawAttr)
        }
        for (child in childElements(el)) {
            val ct = child.tagName.lowercase(Locale.US)
            if (ct == "pt" || ct == "point" || ct == "kf" || ct == "p") {
                val x = attrAny(child, "x", "t")?.toFloatOrNull()
                val y = attrAny(child, "y", "v")?.toFloatOrNull()
                if (x != null && y != null) {
                    pts += CurvePoint(normalizeCurveCoord(x), normalizeCurveCoord(y))
                } else {
                    val pair = parseNumericPair(attrAny(child, "v", "value", "pos"))
                    if (pair.size >= 2) {
                        pts += CurvePoint(normalizeCurveCoord(pair[0]), normalizeCurveCoord(pair[1]))
                    }
                }
            }
        }
        return pts.sortedBy { it.x }
    }

    private fun parseCurvePointString(raw: String): List<CurvePoint> {
        return raw.split(';', '|', ' ')
            .mapNotNull { token ->
                val parts = token.trim().split(',')
                if (parts.size >= 2) {
                    val x = parts[0].trim().toFloatOrNull()
                    val y = parts[1].trim().toFloatOrNull()
                    if (x != null && y != null) CurvePoint(normalizeCurveCoord(x), normalizeCurveCoord(y)) else null
                } else null
            }
            .sortedBy { it.x }
    }

    private fun assignCurveChannel(spec: RgbCurvesSpec, channel: String, pts: List<CurvePoint>): RgbCurvesSpec {
        return when (channel.lowercase(Locale.US).trim()) {
            "r", "red" -> spec.copy(red = pts)
            "g", "green" -> spec.copy(green = pts)
            "b", "blue" -> spec.copy(blue = pts)
            else -> spec.copy(white = pts)
        }
    }

    private fun parseHslElement(el: Element, existing: Map<HslColorBand, HslBandValue>): Map<HslColorBand, HslBandValue> {
        val map = existing.toMutableMap()
        val directColor = attrAny(el, "color", "band", "channel")
        if (directColor != null) {
            resolveHslBand(directColor)?.let { band ->
                val h = readDoubleAttrOrChild(el, "hue", "h", "hueShift")?.toFloat() ?: 0f
                val s = readDoubleAttrOrChild(el, "sat", "s", "saturation", "saturationShift")?.toFloat() ?: 0f
                val l = readDoubleAttrOrChild(el, "lum", "l", "lightness", "lightnessShift")?.toFloat() ?: 0f
                map[band] = HslBandValue(h.coerceIn(-50f, 50f), s.coerceIn(-50f, 50f), l.coerceIn(-50f, 50f))
            }
        }
        for (c in childElements(el)) {
            val bandName = attrAny(c, "color", "band", "name") ?: c.tagName
            resolveHslBand(bandName)?.let { band ->
                val h = readDoubleAttrOrChild(c, "hue", "h", "hueShift")?.toFloat() ?: 0f
                val s = readDoubleAttrOrChild(c, "sat", "s", "saturation", "saturationShift")?.toFloat() ?: 0f
                val l = readDoubleAttrOrChild(c, "lum", "l", "lightness", "lightnessShift")?.toFloat() ?: 0f
                map[band] = HslBandValue(h.coerceIn(-50f, 50f), s.coerceIn(-50f, 50f), l.coerceIn(-50f, 50f))
            }
        }
        return map
    }

    private fun parseHslBandElement(el: Element, existing: Map<HslColorBand, HslBandValue>): Map<HslColorBand, HslBandValue> {
        val bandName = attrAny(el, "color", "band", "name") ?: el.tagName.removeSuffix("_hsl")
        val band = resolveHslBand(bandName) ?: return existing
        val h = readDoubleAttrOrChild(el, "hue", "h", "hueShift")?.toFloat() ?: 0f
        val s = readDoubleAttrOrChild(el, "sat", "s", "saturation", "saturationShift")?.toFloat() ?: 0f
        val l = readDoubleAttrOrChild(el, "lum", "l", "lightness", "lightnessShift")?.toFloat() ?: 0f
        return existing + (band to HslBandValue(h.coerceIn(-50f, 50f), s.coerceIn(-50f, 50f), l.coerceIn(-50f, 50f)))
    }

    private fun parseHslFromEffectProps(effectEl: Element, existing: Map<HslColorBand, HslBandValue>): Map<HslColorBand, HslBandValue> {
        val map = existing.toMutableMap()
        for (c in childElements(effectEl)) {
            val pName = attrAny(c, "name", "id").orEmpty().lowercase(Locale.US)
            val v = attrAny(c, "value", "v")?.toFloatOrNull() ?: continue
            val band = HslColorBand.entries.firstOrNull { pName.contains(it.name.lowercase(Locale.US)) } ?: continue
            val cur = map[band] ?: HslBandValue()
            map[band] = when {
                pName.contains("hue") -> cur.copy(hue = v.coerceIn(-50f, 50f))
                pName.contains("sat") -> cur.copy(saturation = v.coerceIn(-50f, 50f))
                else -> cur.copy(lightness = v.coerceIn(-50f, 50f))
            }
        }
        return map
    }

    private fun resolveHslBand(name: String): HslColorBand? {
        val clean = name.lowercase(Locale.US).trim().removeSuffix("_hsl")
        return HslColorBand.entries.firstOrNull { it.name.lowercase(Locale.US) == clean || it.label.lowercase(Locale.US) == clean }
    }

    private fun parseNumericPair(raw: String?): List<Float> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',', ' ', ';')
            .mapNotNull { it.trim().toFloatOrNull() }
    }

    private fun parseHexRgb(raw: String?): Triple<Float, Float, Float>? {
        val hex = raw?.trim()?.removePrefix("#") ?: return null
        val rgbHex = when (hex.length) {
            6 -> hex
            8 -> hex.substring(2) // #AARRGGBB -> RRGGBB
            else -> return null
        }
        val r = rgbHex.substring(0, 2).toIntOrNull(16)?.div(255f) ?: return null
        val g = rgbHex.substring(2, 4).toIntOrNull(16)?.div(255f) ?: return null
        val b = rgbHex.substring(4, 6).toIntOrNull(16)?.div(255f) ?: return null
        return Triple(r, g, b)
    }

    private fun mapEasingAttr(raw: String?): String {
        val clean = raw?.lowercase(Locale.US)?.trim() ?: return "linear"
        return when {
            clean.contains("step") || clean.contains("hold") -> "step"
            clean.contains("inout") || clean.contains("cubic") -> "ease_in_out"
            clean.contains("in") -> "ease_in"
            clean.contains("out") -> "ease_out"
            else -> "linear"
        }
    }

    private fun sampleScalarAt(samples: List<Pair<Float, Float>>, t: Float, fallback: Float): Float {
        if (samples.isEmpty()) return fallback
        val exact = samples.firstOrNull { abs(it.first - t) < 0.001f }
        if (exact != null) return exact.second
        val sorted = samples.sortedBy { it.first }
        if (t <= sorted.first().first) return sorted.first().second
        if (t >= sorted.last().first) return sorted.last().second
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (t in a.first..b.first) {
                val span = (b.first - a.first).coerceAtLeast(0.0001f)
                val f = (t - a.first) / span
                return a.second + (b.second - a.second) * f
            }
        }
        return fallback
    }

    private fun normalizeCurveCoord(v: Float): Float =
        if (v > 1.05f) (v / 255f).coerceIn(0f, 1f) else v.coerceIn(0f, 1f)

    private fun normalizeSignedUnit(v: Double): Double =
        if (abs(v) > 1.5) (v / 100.0).coerceIn(-1.0, 1.0) else v.coerceIn(-1.0, 1.0)

    private fun normalizeTempDelta(v: Double): Double =
        if (abs(v) > 2.0) (v / 100.0).coerceIn(-1.0, 1.0) else v.coerceIn(-1.0, 1.0)

    private fun normalizeContrastDelta(v: Double): Double = when {
        abs(v) > 2.0 -> (v / 100.0).coerceIn(-1.0, 1.0)
        else -> v.coerceIn(-1.0, 1.0)
    }

    private fun normalizeSaturationDelta(v: Double, allowUnitFloat: Boolean): Double = when {
        allowUnitFloat && abs(v) <= 1.0 && abs(v) > 0.0001 -> (v * 100.0).coerceIn(-100.0, 100.0)
        allowUnitFloat && v in 1.01..2.0 -> ((v - 1.0) * 100.0).coerceIn(-100.0, 100.0)
        else -> v.coerceIn(-100.0, 100.0)
    }

    private fun normalize01Value(v: Double): Double =
        if (v > 1.5) (v / 100.0).coerceIn(0.0, 1.0) else v.coerceIn(0.0, 1.0)

    private fun normalizeBlurRadius(v: Double): Double =
        if (v in 0.0..1.0) (v * 20.0).coerceIn(0.0, 25.0) else v.coerceIn(0.0, 25.0)

    private fun normalizeOffset(v: Float): Float =
        if (abs(v) > 2.5f) (v / 540f).coerceIn(-1.5f, 1.5f) else v.coerceIn(-1.5f, 1.5f)

    private fun normalizeScalePercent(v: Float): Float =
        if (v in 0.05f..6.0f) (v * 100f).coerceIn(25f, 400f) else v.coerceIn(25f, 400f)

    private fun inferEffectType(fxId: String, keys: Set<String>): String = when {
        keys.contains("exposure") || keys.contains("gamma") || fxId.contains("exposure") -> "exposure"
        keys.contains("blur") || fxId.contains("blur") -> "blur"
        keys.contains("glow") || fxId.contains("glow") || fxId.contains("bloom") -> "glow"
        keys.contains("vignette") || fxId.contains("vignette") -> "vignette"
        keys.contains("grain") || fxId.contains("grain") || fxId.contains("noise") -> "grain"
        keys.contains("chromatic_aberration") || fxId.contains("chromatic") || fxId.contains("rgbsplit") -> "chromatic"
        keys.contains("gradient") || fxId.contains("gradient") || fxId.contains("colorize") -> "gradient"
        keys.contains("sharpen") || fxId.contains("sharpen") -> "sharpen"
        keys.contains("shake") || fxId.contains("shake") || fxId.contains("oscillate") -> "shake"
        else -> "color"
    }

    private fun cleanEffectDisplayName(rawId: String): String {
        val tail = rawId.substringAfterLast('.').ifBlank { rawId }.ifBlank { "Custom Effect" }
        return tail.replace('_', ' ')
            .replace('-', ' ')
            .split(Regex("\\s+"))
            .joinToString(" ") { w ->
                w.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            }
    }

    private fun mapEffectIdToFriendlyName(fxId: String): String? = when {
        fxId.contains("bright") || fxId.contains("contrast") || fxId.contains("lift") -> "Brightness & Contrast"
        fxId.contains("exposure") || fxId.contains("gamma") -> "Exposure & Gamma"
        fxId.contains("sat") || fxId.contains("vibran") -> "Saturation & Vibrance"
        fxId.contains("hue") -> "Hue Shift"
        fxId.contains("temp") || fxId.contains("warm") || fxId.contains("colorbalance") || fxId.contains("whitebalance") -> "Color Balance"
        fxId.contains("highlight") || fxId.contains("shadow") || fxId.contains("levels") -> "Tone Levels"
        fxId.contains("coloradjust") || fxId.contains("colorgrade") || fxId.contains("color_grade") -> "Color Grade"
        fxId.contains("curve") -> "Tone Curves"
        fxId.contains("hsl") || fxId.contains("selectivecolor") -> "HSL Mix"
        fxId.contains("sharpen") || fxId.contains("unsharp") -> "Sharpen"
        fxId.contains("glow") || fxId.contains("bloom") || fxId.contains("halation") -> "Glow"
        fxId.contains("blur") -> "Optical Blur"
        fxId.contains("vignette") -> "Vignette"
        fxId.contains("grain") || fxId.contains("noise") -> "Film Grain"
        fxId.contains("chromatic") || fxId.contains("rgbsplit") || fxId.contains("aberration") -> "Chromatic Aberration"
        fxId.contains("gradient") || fxId.contains("colorize") -> "Color Gradient"
        fxId.contains("oscillate") || fxId.contains("shake") || fxId.contains("jitter") -> "Motion Shake"
        else -> null
    }

    private fun inferCategory(
        exposure: Double,
        contrast: Double,
        saturation: Double,
        brightness: Double,
        temperature: Double,
        glow: Double,
        grain: Double,
        vignette: Double,
        shake: Double,
        zoomPulse: Double,
        blur: Double,
        speed: Double,
    ): String = when {
        shake > 0.25 || zoomPulse > 0.25 -> PresetCategory.MOTION_SHAKE.label
        glow > 0.35 || blur > 2.5 -> PresetCategory.GLOW_OPTICS.label
        grain > 0.25 || vignette > 0.35 -> PresetCategory.FILM_RETRO.label
        abs(speed - 1.0) > 0.15 -> PresetCategory.TRANSFORM.label
        abs(contrast) > 0.12 || abs(saturation) > 8.0 || abs(exposure) > 0.1 ||
            abs(brightness) > 0.08 || abs(temperature) > 0.08 -> PresetCategory.COLOR_GRADE.label
        else -> PresetCategory.COLOR_GRADE.label
    }

    private fun cleanDisplayName(fileName: String): String {
        val base = fileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .removeSuffix(".xml.cc")
            .removeSuffix(".XML.CC")
            .substringBeforeLast('.')
        return base.replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { "Imported CC" }
            .split(Regex("\\s+"))
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            }
    }

    private fun normalizeXmlFileName(fileName: String): String {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "luna_cc.xml" }
        val lower = leaf.lowercase(Locale.US)
        return when {
            lower.endsWith(".xml") || lower.endsWith(".cc") || lower.endsWith(".cube") -> leaf
            else -> "${leaf.substringBeforeLast('.')}.xml"
        }
    }

    private fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    private fun looksLikeCubeLut(text: String): Boolean =
        text.contains("LUT_3D_SIZE", ignoreCase = true) ||
            text.contains("LUT_1D_SIZE", ignoreCase = true)
}
