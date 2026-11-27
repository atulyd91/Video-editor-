package com.example.media

import android.content.Context
import android.graphics.Matrix
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.MatrixTransformation
import com.example.data.model.VideoClip

/**
 * Hardware-accelerated OpenGL ES 2.0 fragment shader for Media3 Transformer export:
 * Applies Sharpness (unsharp mask), Smart Sharpness (edge-gated clarity),
 * Smoothness (edge-preserving bilateral smoothing), and Noise Reduction (adaptive luma/chroma denoise).
 */
@OptIn(UnstableApi::class)
class CinemaDetailGlEffect(
    private val sharpness: Float,
    private val smartSharpness: Float,
    private val smoothness: Float,
    private val noiseReduction: Float
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return CinemaDetailShaderProgram(
            useHdr = useHdr,
            sharpness = sharpness,
            smartSharpness = smartSharpness,
            smoothness = smoothness,
            noiseReduction = noiseReduction
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return sharpness <= 0.01f &&
            smartSharpness <= 0.01f &&
            smoothness <= 0.01f &&
            noiseReduction <= 0.01f
    }
}

@OptIn(UnstableApi::class)
private class CinemaDetailShaderProgram(
    useHdr: Boolean,
    private val sharpness: Float,
    private val smartSharpness: Float,
    private val smoothness: Float,
    private val noiseReduction: Float
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity= */ 1) {

    private val glProgram: GlProgram
    private var texWidth = 1f
    private var texHeight = 1f

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texWidth = inputWidth.coerceAtLeast(1).toFloat()
        texHeight = inputHeight.coerceAtLeast(1).toFloat()
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex= */ 0)
            glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            glProgram.setFloatUniform("uSharpness", sharpness.coerceIn(0f, 1f))
            glProgram.setFloatUniform("uSmartSharpness", smartSharpness.coerceIn(0f, 1f))
            glProgram.setFloatUniform("uSmoothness", smoothness.coerceIn(0f, 1f))
            glProgram.setFloatUniform("uNoiseReduction", noiseReduction.coerceIn(0f, 1f))
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform float uSharpness;
            uniform float uSmartSharpness;
            uniform float uSmoothness;
            uniform float uNoiseReduction;
            varying vec2 vTexSamplingCoord;

            float luma(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            void main() {
                vec4 centerSample = texture2D(uTexSampler, vTexSamplingCoord);
                vec3 c = centerSample.rgb;
                vec2 step = uTexelSize;

                vec3 n  = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0,  step.y)).rgb;
                vec3 s  = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, -step.y)).rgb;
                vec3 e  = texture2D(uTexSampler, vTexSamplingCoord + vec2( step.x, 0.0)).rgb;
                vec3 w  = texture2D(uTexSampler, vTexSamplingCoord + vec2(-step.x, 0.0)).rgb;
                vec3 ne = texture2D(uTexSampler, vTexSamplingCoord + vec2( step.x,  step.y)).rgb;
                vec3 nw = texture2D(uTexSampler, vTexSamplingCoord + vec2(-step.x,  step.y)).rgb;
                vec3 se = texture2D(uTexSampler, vTexSamplingCoord + vec2( step.x, -step.y)).rgb;
                vec3 sw = texture2D(uTexSampler, vTexSamplingCoord + vec2(-step.x, -step.y)).rgb;

                vec3 avgCross = (n + s + e + w) * 0.25;
                vec3 avgAll = (n + s + e + w + ne + nw + se + sw) * 0.125;

                // 1. Adaptive Noise Reduction (suppresses fine grain while preserving high-contrast edges)
                if (uNoiseReduction > 0.01) {
                    float diff = length(c - avgAll);
                    float edgePreserve = smoothstep(0.03, 0.22, diff);
                    float denoiseMix = uNoiseReduction * 0.72 * (1.0 - edgePreserve);
                    c = mix(c, avgAll, denoiseMix);
                }

                // 2. Bilateral-style Smoothness (silky surface/skin smoothing)
                if (uSmoothness > 0.01) {
                    float lC = luma(c);
                    float wN = exp(-abs(luma(n) - lC) * 14.0);
                    float wS = exp(-abs(luma(s) - lC) * 14.0);
                    float wE = exp(-abs(luma(e) - lC) * 14.0);
                    float wW = exp(-abs(luma(w) - lC) * 14.0);
                    vec3 bilateral = (c * 2.0 + n * wN + s * wS + e * wE + w * wW) / (2.0 + wN + wS + wE + wW);
                    c = mix(c, bilateral, uSmoothness * 0.85);
                }

                // 3. Standard Unsharp Mask Sharpness
                vec3 highPass = c - avgCross;
                if (uSharpness > 0.01) {
                    c += highPass * (uSharpness * 1.35);
                }

                // 4. Smart Sharpness (edge-aware clarity gated to avoid amplifying flat noise or halos)
                if (uSmartSharpness > 0.01) {
                    float edgeMag = length(highPass);
                    float smartMask = smoothstep(0.018, 0.14, edgeMag) * (1.0 - smoothstep(0.28, 0.55, edgeMag));
                    c += highPass * (uSmartSharpness * 2.1 * smartMask);
                }

                gl_FragColor = vec4(clamp(c, 0.0, 1.0), centerSample.a);
            }
        """
    }
}

/**
 * Dynamic per-frame Media3 MatrixTransformation for Video Stabilization + Motion-Tracked Cropping.
 * Runs directly on the GPU during Media3 Transformer MP4 export using each frame's presentationTimeUs.
 */
@OptIn(UnstableApi::class)
class DynamicFramingMatrixTransformation(
    private val clip: VideoClip
) : MatrixTransformation {

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val localSourceMs = clip.trimStartMs + ((presentationTimeUs / 1000L) * clip.speed).toLong()
        val matrix = Matrix()

        // 1. Active Crop / Motion-Tracked Crop zoom + pan
        if (clip.hasCustomCrop || (clip.motionTrackEnabled && clip.trackKeyframes.isNotEmpty())) {
            val rect = clip.resolveActiveCropRect(localSourceMs)
            val w = (rect[2] - rect[0]).coerceIn(0.20f, 1f)
            val h = (rect[3] - rect[1]).coerceIn(0.20f, 1f)
            val cx = (rect[0] + rect[2]) * 0.5f
            val cy = (rect[1] + rect[3]) * 0.5f
            val zoom = maxOf(1f / w, 1f / h).coerceIn(1f, 4.5f)
            // Media3 NDC coordinates span [-1, 1]
            val tx = (0.5f - cx) * 2f * zoom
            val ty = (cy - 0.5f) * 2f * zoom
            matrix.postScale(zoom, zoom)
            matrix.postTranslate(tx, ty)
        }

        // 2. Video Stabilization inverse shake compensation + crop safety zoom
        if (clip.stabilizationMode != com.example.data.model.StabilizationMode.OFF &&
            clip.stabilizationStrength > 0.01f
        ) {
            val stab = clip.interpolateStabilization(localSourceMs)
            val safetyZoom = 1f + (clip.stabilizationCropMargin * clip.stabilizationStrength).coerceIn(0f, 0.22f)
            matrix.postScale(safetyZoom, safetyZoom)
            matrix.postRotate(stab.rotationDeg)
            matrix.postTranslate(stab.offsetX * 2f, -stab.offsetY * 2f)
        }

        return matrix
    }
}
