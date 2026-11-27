package com.example.media

import androidx.compose.ui.graphics.ColorMatrix
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import com.example.data.model.FilterPreset
import com.example.data.model.VideoClip

data class GradeParameters(
    val redScale: Float = 1f,
    val greenScale: Float = 1f,
    val blueScale: Float = 1f,
    val contrastDelta: Float = 0f,    // -0.8f .. 0.8f
    val saturationDelta: Float = 0f,  // -1.0f .. 1.0f
    val brightnessDelta: Float = 0f   // -0.5f .. 0.5f
)

object ColorGradingEngine {

    fun resolveParameters(clip: VideoClip): GradeParameters {
        val preset = presetBaseParams(clip.filterPreset)
        val warmR = (1f + clip.warmth * 0.25f).coerceIn(0.65f, 1.45f)
        val warmB = (1f - clip.warmth * 0.25f).coerceIn(0.65f, 1.45f)
        // Subtle live micro-contrast crispness boost reflecting Sharpness & Smart Sharpness in preview
        val clarityContrast = (clip.sharpness * 0.14f) + (clip.smartSharpness * 0.20f) - (clip.smoothness * 0.06f)
        val claritySat = (clip.smartSharpness * 0.08f) - (clip.noiseReduction * 0.04f)
        return GradeParameters(
            redScale = (preset.redScale * warmR).coerceIn(0.4f, 1.8f),
            greenScale = preset.greenScale.coerceIn(0.4f, 1.8f),
            blueScale = (preset.blueScale * warmB).coerceIn(0.4f, 1.8f),
            contrastDelta = (preset.contrastDelta + clip.contrast + clarityContrast).coerceIn(-0.85f, 0.85f),
            saturationDelta = (preset.saturationDelta + clip.saturation + claritySat).coerceIn(-1f, 1f),
            brightnessDelta = (preset.brightnessDelta + clip.brightness).coerceIn(-0.45f, 0.45f)
        )
    }

    fun presetBaseParams(preset: FilterPreset): GradeParameters = when (preset) {
        FilterPreset.ORIGINAL -> GradeParameters()
        FilterPreset.BLOCKBUSTER -> GradeParameters(
            redScale = 1.07f, greenScale = 0.99f, blueScale = 1.12f,
            contrastDelta = 0.18f, saturationDelta = 0.12f
        )
        FilterPreset.NOIR -> GradeParameters(
            redScale = 1f, greenScale = 1f, blueScale = 1f,
            contrastDelta = 0.28f, saturationDelta = -1.0f, brightnessDelta = -0.04f
        )
        FilterPreset.GOLDEN_HOUR -> GradeParameters(
            redScale = 1.16f, greenScale = 1.04f, blueScale = 0.84f,
            contrastDelta = 0.10f, saturationDelta = 0.16f, brightnessDelta = 0.03f
        )
        FilterPreset.CYBER_NEON -> GradeParameters(
            redScale = 1.12f, greenScale = 0.92f, blueScale = 1.24f,
            contrastDelta = 0.22f, saturationDelta = 0.32f
        )
        FilterPreset.VINTAGE_35MM -> GradeParameters(
            redScale = 1.10f, greenScale = 1.03f, blueScale = 0.88f,
            contrastDelta = -0.06f, saturationDelta = -0.22f, brightnessDelta = 0.04f
        )
        FilterPreset.NORDIC_COOL -> GradeParameters(
            redScale = 0.88f, greenScale = 1.00f, blueScale = 1.16f,
            contrastDelta = 0.08f, saturationDelta = -0.12f
        )
        FilterPreset.KODAK_WARM -> GradeParameters(
            redScale = 1.12f, greenScale = 1.05f, blueScale = 0.90f,
            contrastDelta = 0.14f, saturationDelta = 0.10f
        )
        FilterPreset.FADE_MATTE -> GradeParameters(
            redScale = 1.02f, greenScale = 1.01f, blueScale = 0.98f,
            contrastDelta = -0.18f, saturationDelta = -0.18f, brightnessDelta = 0.06f
        )
        FilterPreset.VIVID -> GradeParameters(
            redScale = 1.04f, greenScale = 1.04f, blueScale = 1.04f,
            contrastDelta = 0.16f, saturationDelta = 0.42f
        )
    }

    fun buildComposeColorMatrix(clip: VideoClip): ColorMatrix {
        val p = resolveParameters(clip)
        return buildComposeColorMatrix(p)
    }

    fun buildComposeColorMatrix(p: GradeParameters): ColorMatrix {
        val result = ColorMatrix()

        // 1. Saturation
        val sat = (1f + p.saturationDelta).coerceIn(0f, 2f)
        val satMatrix = ColorMatrix().apply { setToSaturation(sat) }
        result.timesAssign(satMatrix)

        // 2. Contrast + Brightness + RGB channel tint
        val c = (1f + p.contrastDelta).coerceIn(0.2f, 2.2f)
        val translate = ((-0.5f * c + 0.5f) + p.brightnessDelta) * 255f
        val gradeMatrix = ColorMatrix(
            floatArrayOf(
                c * p.redScale, 0f, 0f, 0f, translate,
                0f, c * p.greenScale, 0f, 0f, translate,
                0f, 0f, c * p.blueScale, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.timesAssign(gradeMatrix)
        return result
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun buildMedia3Effects(clip: VideoClip): List<Effect> {
        val p = resolveParameters(clip)
        val effects = mutableListOf<Effect>()

        if (kotlin.math.abs(p.redScale - 1f) > 0.01f ||
            kotlin.math.abs(p.greenScale - 1f) > 0.01f ||
            kotlin.math.abs(p.blueScale - 1f) > 0.01f
        ) {
            effects.add(
                RgbAdjustment.Builder()
                    .setRedScale(p.redScale)
                    .setGreenScale(p.greenScale)
                    .setBlueScale(p.blueScale)
                    .build()
            )
        }

        if (kotlin.math.abs(p.contrastDelta) > 0.01f) {
            effects.add(Contrast(p.contrastDelta.coerceIn(-0.95f, 0.95f)))
        }

        if (kotlin.math.abs(p.saturationDelta) > 0.01f || kotlin.math.abs(p.brightnessDelta) > 0.01f) {
            effects.add(
                HslAdjustment.Builder()
                    .adjustSaturation((p.saturationDelta * 100f).coerceIn(-100f, 100f))
                    .adjustLightness((p.brightnessDelta * 100f).coerceIn(-100f, 100f))
                    .build()
            )
        }

        return effects
    }
}
