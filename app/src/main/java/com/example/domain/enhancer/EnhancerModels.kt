package com.example.domain.enhancer

import kotlinx.serialization.Serializable

@Serializable
enum class EnhancerComputeMode(val label: String) {
    ON_DEVICE("ON-DEVICE"),
    CLOUD_HF("CLOUD AI - HUGGING FACE"),
}

@Serializable
enum class CloudModelChoice(val label: String, val spaceId: String?) {
    AUTO("Auto (Best Match)", null),
    REAL_ESRGAN_4X("Real-ESRGAN 4x", huggingface_config.MODEL_UPSCALE),
    GFPGAN("GFPGAN Face Restore", huggingface_config.MODEL_FACE),
}

@Serializable
enum class EnhanceResolution(
    val shortLabel: String,
    val fullLabel: String,
    val targetHeight: Int,
    val realEsrganScale: Int,
) {
    P720("720p", "720p HD", 720, 2),
    P1080("1080p", "1080p Full HD", 1080, 2),
    K2("2K", "2K QHD", 1440, 2),
    K4("4K", "4K UHD", 2160, 4),
}

@Serializable
enum class EnhanceInterpolation(
    val label: String,
    val targetFps: Int?,
) {
    ORIGINAL("Original FPS", null),
    FPS_30("30 fps", 30),
    FPS_60("60 fps", 60),
    FPS_120("120 fps", 120),
}

@Serializable
data class EnhanceSettings(
    val presetId: String = "custom",
    val denoise: Int = 35,
    val sharpen: Int = 55,
    val colorRestore: Int = 45,
    val motionDeblur: Int = 25,
    val resolution: EnhanceResolution = EnhanceResolution.P1080,
    val interpolation: EnhanceInterpolation = EnhanceInterpolation.ORIGINAL,
    val faceRecovery: Boolean = false,
    val slowMotion: Boolean = false,
)

data class EnhancePreset(
    val id: String,
    val name: String,
    val description: String,
    val badge: String,
    val settings: EnhanceSettings,
)

object EnhancerPresets {
    val ALL: List<EnhancePreset> = listOf(
        EnhancePreset(
            id = "quick_enhance",
            name = "Quick Enhance",
            description = "Balanced clarity, crispness, and color punch for everyday clips.",
            badge = "FAST",
            settings = EnhanceSettings(
                presetId = "quick_enhance",
                denoise = 45,
                sharpen = 60,
                colorRestore = 50,
                motionDeblur = 25,
                resolution = EnhanceResolution.P1080,
                interpolation = EnhanceInterpolation.ORIGINAL,
                faceRecovery = false,
                slowMotion = false,
            ),
        ),
        EnhancePreset(
            id = "restore_old",
            name = "Restore Old Video",
            description = "Heavy grain removal, color recovery, and face detail reconstruction.",
            badge = "RESTORE",
            settings = EnhanceSettings(
                presetId = "restore_old",
                denoise = 80,
                sharpen = 40,
                colorRestore = 85,
                motionDeblur = 40,
                resolution = EnhanceResolution.K2,
                interpolation = EnhanceInterpolation.FPS_60,
                faceRecovery = true,
                slowMotion = false,
            ),
        ),
        EnhancePreset(
            id = "4k_ultra",
            name = "4K Ultra",
            description = "Maximum AI detail scaling with edge sharpening and crisp portraits.",
            badge = "4K UHD",
            settings = EnhanceSettings(
                presetId = "4k_ultra",
                denoise = 35,
                sharpen = 85,
                colorRestore = 60,
                motionDeblur = 50,
                resolution = EnhanceResolution.K4,
                interpolation = EnhanceInterpolation.FPS_60,
                faceRecovery = true,
                slowMotion = false,
            ),
        ),
        EnhancePreset(
            id = "social_sharp",
            name = "Social Media Sharp",
            description = "Punchy edge pop, vibrant tone, and fluid 60fps playback.",
            badge = "60 FPS",
            settings = EnhanceSettings(
                presetId = "social_sharp",
                denoise = 25,
                sharpen = 90,
                colorRestore = 70,
                motionDeblur = 30,
                resolution = EnhanceResolution.P1080,
                interpolation = EnhanceInterpolation.FPS_60,
                faceRecovery = false,
                slowMotion = true,
            ),
        ),
    )
}

enum class EnhanceQueueStatus(val displayLabel: String, val isTerminal: Boolean) {
    QUEUED("QUEUED", false),
    WAKING_SPACE("WAKING HF SPACE", false),
    EXTRACTING_FRAMES("EXTRACTING FRAMES", false),
    UPLOADING("UPLOADING", false),
    QUEUED_CLOUD("QUEUED (HF)", false),
    PROCESSING_CLOUD("PROCESSING", false),
    FACE_RECOVERY("GFPGAN FACE", false),
    INTERPOLATING("INTERPOLATING", false),
    DOWNLOADING("DOWNLOADING", false),
    REBUILDING("REBUILDING MP4", false),
    ON_DEVICE_PROCESSING("ON-DEVICE GPU", false),
    DONE("DONE", true),
    FALLBACK_DONE("ON-DEVICE FALLBACK", true),
    FAILED("FAILED", true),
}

data class EnhanceQueueItem(
    val id: String,
    val title: String,
    val sourceUriString: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val mode: EnhancerComputeMode,
    val settings: EnhanceSettings,
    val status: EnhanceQueueStatus = EnhanceQueueStatus.QUEUED,
    val progressPercent: Int = 0,
    val statusDetail: String = "Queued",
    val splitCloud60s: Boolean = false,
    val outputProjectId: String? = null,
    val usedCloudAi: Boolean = false,
    val fallbackBanner: String? = null,
)

@Serializable
data class EnhancedProjectRecord(
    val id: String,
    val name: String,
    val sourceUriString: String,
    val enhancedUriString: String,
    val thumbnailPath: String? = null,
    val inputResolution: String,
    val outputResolution: String,
    val durationMs: Long,
    val framesProcessed: Int,
    val timeTakenMs: Long,
    val modelUsed: String,
    val usedCloudAi: Boolean,
    val fallbackNote: String? = null,
    val createdAtMs: Long,
    val settings: EnhanceSettings,
)

@Serializable
data class EnhancerAppSettings(
    val mode: EnhancerComputeMode = EnhancerComputeMode.ON_DEVICE,
    val spaceId: String = huggingface_config.SPACE_ID,
    val cloudModel: CloudModelChoice = CloudModelChoice.AUTO,
    val christmasThemeEnabled: Boolean = true,
    val animatedBackgroundEnabled: Boolean = true,
    val reduceMotionEnabled: Boolean = false,
    val showOpeningAnimation: Boolean = true,
    val selectedOpenRouterModelId: String = "openrouter/free",
    val autoPreRenderEnabled: Boolean = false,
    val preRenderAllClipsEnabled: Boolean = false,
) {
    fun shouldPlayAnimatedChristmasVideo(): Boolean =
        christmasThemeEnabled && animatedBackgroundEnabled && !reduceMotionEnabled

    fun shouldShowStaticChristmasFrame(): Boolean =
        christmasThemeEnabled && (!animatedBackgroundEnabled || reduceMotionEnabled)
}

data class GlobalEnhancerBannerState(
    val isActive: Boolean = false,
    val pillText: String = "",
    val isDone: Boolean = false,
    val usedCloudAi: Boolean = false,
    val fallbackMessage: String? = null,
    val completedProjectId: String? = null,
)
