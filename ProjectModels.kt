package com.example.data.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class AspectRatioPreset(
    val label: String,
    val ratio: Float,
    val description: String
) {
    LANDSCAPE_16_9("16:9", 16f / 9f, "Widescreen Cinema"),
    PORTRAIT_9_16("9:16", 9f / 16f, "Vertical Reel"),
    SQUARE_1_1("1:1", 1f, "Square Frame"),
    SOCIAL_4_5("4:5", 4f / 5f, "Portrait Post")
}

@Serializable
enum class ClipMediaType {
    VIDEO,
    IMAGE,
    BUNDLED_IMAGE
}

@Serializable
enum class FilterPreset(val label: String) {
    ORIGINAL("Original"),
    BLOCKBUSTER("Blockbuster"),
    NOIR("Noir B&W"),
    GOLDEN_HOUR("Golden"),
    CYBER_NEON("Cyber"),
    VINTAGE_35MM("35mm Film"),
    NORDIC_COOL("Nordic"),
    KODAK_WARM("Kodak"),
    FADE_MATTE("Matte"),
    VIVID("Vivid")
}

@Serializable
enum class TransitionType(val label: String) {
    NONE("Cut"),
    CROSS_DISSOLVE("Dissolve"),
    FADE_BLACK("Fade Black"),
    SLIDE_LEFT("Slide"),
    ZOOM_IN("Zoom Cut"),
    DIP_WHITE("Dip White")
}

@Serializable
enum class TitleStyle(val label: String) {
    CINEMATIC("Cinematic"),
    LOWER_THIRD("Lower Third"),
    BOLD_CENTER("Bold Title"),
    SUBTITLE("Subtitle"),
    MINIMAL_TOP("Minimal"),
    END_CREDITS("Credits")
}

@Serializable
enum class StabilizationMode(
    val label: String,
    val description: String,
    val defaultStrength: Float,
    val defaultCropMargin: Float
) {
    OFF("Off", "Original camera motion", 0f, 0f),
    STANDARD("Standard", "Balanced handheld smoothing", 0.55f, 0.08f),
    CINEMATIC("Cinematic", "Silky gimbal-like glide", 0.80f, 0.12f),
    ACTION_LOCK("Action Lock", "Max horizon & shake lock", 0.95f, 0.16f)
}

@Serializable
enum class CropAspectLock(val label: String, val ratio: Float?) {
    FREE("Free", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f)
}

@Serializable
data class MotionKeyframe(
    val timeMs: Long,
    val offsetX: Float,      // Normalized correction (-0.15f..0.15f)
    val offsetY: Float,      // Normalized correction (-0.15f..0.15f)
    val rotationDeg: Float = 0f
)

@Serializable
data class TrackPoint(
    val timeMs: Long,
    val x: Float,            // Normalized 0f..1f subject center X
    val y: Float,            // Normalized 0f..1f subject center Y
    val boxWidth: Float = 0.24f,
    val boxHeight: Float = 0.28f
)

enum class AiEnhanceGoal(val label: String, val subtitle: String, val promptHint: String) {
    AUTO_CINEMA(
        "Auto Cinema",
        "Balanced film color, clarity & framing",
        "Create a balanced, theatrical cinema master with rich dynamic range, natural skin tones, crisp micro-contrast, and clean shadow noise control."
    ),
    CRISP_DETAIL(
        "Ultra Clarity",
        "Boost smart sharpness & crisp edges",
        "Prioritize edge crispness and optical clarity with smart sharpness while avoiding oversharpened halos or noise amplification."
    ),
    LOW_LIGHT_DENOISE(
        "Low-Light Clean",
        "Lift shadows, suppress ISO noise & smooth",
        "Optimize for low-light footage: gently lift shadows/brightness, apply strong noise reduction and subtle smoothness without losing key subject edges."
    ),
    PORTRAIT_SMOOTH(
        "Portrait Glow",
        "Warm skin tones & silky smoothness",
        "Optimize for flattering skin tones with warm color balance, gentle smoothness, moderate smart sharpness on eyes/details, and soft matte contrast."
    ),
    ACTION_STEADY(
        "Action Pro",
        "Punchy contrast, vivid tone & stabilization",
        "Optimize for dynamic action footage: vivid punchy contrast, crisp sharpness, and recommended video stabilization strength."
    )
}

@Serializable
data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val mediaType: ClipMediaType = ClipMediaType.VIDEO,
    val uriString: String = "",
    val drawableKey: String? = null,
    val displayName: String = "Clip",
    val sourceDurationMs: Long = 5000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 5000L,
    val speed: Float = 1.0f,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val filterPreset: FilterPreset = FilterPreset.ORIGINAL,
    val brightness: Float = 0f,     // -0.5f .. 0.5f
    val contrast: Float = 0f,       // -0.5f .. 0.5f
    val saturation: Float = 0f,     // -1.0f .. 1.0f
    val warmth: Float = 0f,         // -0.5f .. 0.5f
    // Detail & Clarity Controls
    val sharpness: Float = 0f,          // 0f .. 1f
    val smartSharpness: Float = 0f,     // 0f .. 1f
    val smoothness: Float = 0f,         // 0f .. 1f
    val noiseReduction: Float = 0f,     // 0f .. 1f
    // Video Stabilization
    val stabilizationMode: StabilizationMode = StabilizationMode.OFF,
    val stabilizationStrength: Float = 0f,
    val stabilizationCropMargin: Float = 0.08f,
    val stabilizationKeyframes: List<MotionKeyframe> = emptyList(),
    // Video Cropping & Object Motion Tracking
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val cropAspectLock: CropAspectLock = CropAspectLock.FREE,
    val motionTrackEnabled: Boolean = false,
    val trackTargetX: Float = 0.5f,
    val trackTargetY: Float = 0.5f,
    val trackTargetLabel: String = "",
    val trackKeyframes: List<TrackPoint> = emptyList(),
    // AI Enhancement audit
    val aiEnhancedSummary: String? = null,
    // Transform & Transitions
    val rotationDegrees: Int = 0,   // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val kenBurnsEnabled: Boolean = true,
    val transitionOut: TransitionType = TransitionType.NONE,
    val transitionDurationMs: Long = 600L
) {
    val trimmedSourceDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(300L)

    val timelineDurationMs: Long
        get() = (trimmedSourceDurationMs / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(300L)

    val hasDetailAdjustments: Boolean
        get() = sharpness > 0.01f || smartSharpness > 0.01f || smoothness > 0.01f || noiseReduction > 0.01f

    val hasCustomCrop: Boolean
        get() = cropLeft > 0.005f || cropTop > 0.005f || cropRight < 0.995f || cropBottom < 0.995f

    val cropWidth: Float
        get() = (cropRight - cropLeft).coerceIn(0.20f, 1f)

    val cropHeight: Float
        get() = (cropBottom - cropTop).coerceIn(0.20f, 1f)

    fun interpolateStabilization(localSourceMs: Long): MotionKeyframe {
        if (stabilizationMode == StabilizationMode.OFF || stabilizationStrength <= 0.01f) {
            return MotionKeyframe(localSourceMs, 0f, 0f, 0f)
        }
        val frames = stabilizationKeyframes
        if (frames.isEmpty()) return MotionKeyframe(localSourceMs, 0f, 0f, 0f)
        if (frames.size == 1 || localSourceMs <= frames.first().timeMs) return frames.first()
        if (localSourceMs >= frames.last().timeMs) return frames.last()
        val idx = frames.indexOfLast { it.timeMs <= localSourceMs }.coerceIn(0, frames.lastIndex - 1)
        val a = frames[idx]
        val b = frames[idx + 1]
        val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
        val t = ((localSourceMs - a.timeMs) / span).coerceIn(0f, 1f)
        return MotionKeyframe(
            timeMs = localSourceMs,
            offsetX = a.offsetX + (b.offsetX - a.offsetX) * t,
            offsetY = a.offsetY + (b.offsetY - a.offsetY) * t,
            rotationDeg = a.rotationDeg + (b.rotationDeg - a.rotationDeg) * t
        )
    }

    fun interpolateTrackPoint(localSourceMs: Long): TrackPoint {
        val frames = trackKeyframes
        if (!motionTrackEnabled || frames.isEmpty()) {
            return TrackPoint(localSourceMs, trackTargetX, trackTargetY)
        }
        if (frames.size == 1 || localSourceMs <= frames.first().timeMs) return frames.first()
        if (localSourceMs >= frames.last().timeMs) return frames.last()
        val idx = frames.indexOfLast { it.timeMs <= localSourceMs }.coerceIn(0, frames.lastIndex - 1)
        val a = frames[idx]
        val b = frames[idx + 1]
        val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
        val t = ((localSourceMs - a.timeMs) / span).coerceIn(0f, 1f)
        return TrackPoint(
            timeMs = localSourceMs,
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            boxWidth = a.boxWidth + (b.boxWidth - a.boxWidth) * t,
            boxHeight = a.boxHeight + (b.boxHeight - a.boxHeight) * t
        )
    }

    /**
     * Resolves the active normalized crop rect (left, top, right, bottom) at [localSourceMs].
     * When object motion tracking is active, the crop window smoothly follows the tracked subject.
     */
    fun resolveActiveCropRect(localSourceMs: Long): FloatArray {
        val w = cropWidth
        val h = cropHeight
        if (!motionTrackEnabled || trackKeyframes.isEmpty()) {
            return floatArrayOf(cropLeft, cropTop, cropRight, cropBottom)
        }
        val pt = interpolateTrackPoint(localSourceMs)
        val effectiveW = if (w > 0.92f) 0.72f else w
        val effectiveH = if (h > 0.92f) 0.72f else h
        val left = (pt.x - effectiveW / 2f).coerceIn(0f, 1f - effectiveW)
        val top = (pt.y - effectiveH / 2f).coerceIn(0f, 1f - effectiveH)
        return floatArrayOf(left, top, left + effectiveW, top + effectiveH)
    }
}

@Serializable
data class TextOverlayItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "UNTITLED SCENE",
    val subtitle: String = "",
    val style: TitleStyle = TitleStyle.CINEMATIC,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 3000L,
    val colorHex: Long = 0xFFF3F5FA,
    val accentHex: Long = 0xFFF5A623,
    val verticalBias: Float = 0.5f, // 0.15f (top) .. 0.85f (bottom)
    val fontScale: Float = 1.0f
) {
    val endTimeMs: Long
        get() = startTimeMs + durationMs.coerceAtLeast(500L)
}

@Serializable
data class AudioTrackItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Soundtrack",
    val uriString: String = "",
    val startTimeMs: Long = 0L,
    val durationMs: Long = 10000L,
    val volume: Float = 0.85f,
    val isMuted: Boolean = false,
    val isVoiceover: Boolean = false,
    val waveformSeed: Int = 42
) {
    val endTimeMs: Long
        get() = startTimeMs + durationMs.coerceAtLeast(500L)
}

@Serializable
data class TimelineState(
    val clips: List<VideoClip> = emptyList(),
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val audioTracks: List<AudioTrackItem> = emptyList(),
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.LANDSCAPE_16_9
) {
    val totalDurationMs: Long
        get() {
            val videoEnd = clips.sumOf { it.timelineDurationMs }
            val textEnd = textOverlays.maxOfOrNull { it.endTimeMs } ?: 0L
            val audioEnd = audioTracks.maxOfOrNull { it.endTimeMs } ?: 0L
            return maxOf(videoEnd, if (videoEnd > 0L) videoEnd else maxOf(textEnd, audioEnd))
        }

    fun clipStartTimeMs(clipIndex: Int): Long {
        var acc = 0L
        for (i in 0 until clipIndex.coerceAtMost(clips.size)) {
            acc += clips[i].timelineDurationMs
        }
        return acc
    }

    fun clipAtTimelinePosition(positionMs: Long): ActiveClipWindow? {
        if (clips.isEmpty()) return null
        var cursor = 0L
        clips.forEachIndexed { index, clip ->
            val dur = clip.timelineDurationMs
            val end = cursor + dur
            if (positionMs < end || index == clips.lastIndex) {
                val localTimelineMs = (positionMs - cursor).coerceIn(0L, dur)
                val localSourceMs = (clip.trimStartMs + (localTimelineMs * clip.speed).toLong())
                    .coerceIn(clip.trimStartMs, clip.trimEndMs)
                val nextClip = clips.getOrNull(index + 1)
                val transitionProgress = if (
                    nextClip != null &&
                    clip.transitionOut != TransitionType.NONE &&
                    clip.transitionDurationMs > 0L
                ) {
                    val transStart = (dur - clip.transitionDurationMs).coerceAtLeast(0L)
                    if (localTimelineMs >= transStart) {
                        ((localTimelineMs - transStart).toFloat() / clip.transitionDurationMs.toFloat())
                            .coerceIn(0f, 1f)
                    } else 0f
                } else 0f
                return ActiveClipWindow(
                    clipIndex = index,
                    clip = clip,
                    nextClip = nextClip,
                    clipStartTimelineMs = cursor,
                    localTimelineMs = localTimelineMs,
                    localSourceMs = localSourceMs,
                    progressFraction = (localTimelineMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                    transitionOutProgress = transitionProgress
                )
            }
            cursor = end
        }
        return null
    }
}

data class ActiveClipWindow(
    val clipIndex: Int,
    val clip: VideoClip,
    val nextClip: VideoClip?,
    val clipStartTimelineMs: Long,
    val localTimelineMs: Long,
    val localSourceMs: Long,
    val progressFraction: Float,
    val transitionOutProgress: Float
)

enum class ExportResolution(val label: String, val heightPx: Int, val tag: String) {
    HD_720("720p HD", 720, "Fast"),
    FHD_1080("1080p Full HD", 1080, "Pro"),
    UHD_4K("4K Ultra HD", 2160, "Master")
}

enum class ExportFps(val label: String, val fps: Int) {
    CINEMA_24("24 fps", 24),
    STANDARD_30("30 fps", 30),
    SMOOTH_60("60 fps", 60)
}

enum class ExportCodec(val label: String, val description: String) {
    H264("H.264", "Universal MP4"),
    H265("H.265 HEVC", "Compact High Quality")
}

data class ExportConfig(
    val resolution: ExportResolution = ExportResolution.FHD_1080,
    val fps: ExportFps = ExportFps.STANDARD_30,
    val codec: ExportCodec = ExportCodec.H264
)

sealed interface ExportProgressState {
    data object Idle : ExportProgressState
    data object Preparing : ExportProgressState
    data class Exporting(val percent: Int) : ExportProgressState
    data class Success(
        val outputFilePath: String,
        val galleryDisplayName: String,
        val fileSizeBytes: Long,
        val durationMs: Long
    ) : ExportProgressState
    data class Error(val message: String) : ExportProgressState
}

fun formatTimecode(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSeconds = safe / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val frames = ((safe % 1000L) * 30L) / 1000L
    return "%02d:%02d:%02d".format(minutes, seconds, frames)
}

fun formatShortDuration(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSeconds = safe / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val tenths = (safe % 1000L) / 100L
    return if (minutes > 0L) {
        "%d:%02d".format(minutes, seconds)
    } else {
        "%d.%ds".format(seconds, tenths)
    }
}
