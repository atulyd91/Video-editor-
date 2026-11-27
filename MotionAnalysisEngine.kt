package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.data.model.ClipMediaType
import com.example.data.model.MotionKeyframe
import com.example.data.model.StabilizationMode
import com.example.data.model.TrackPoint
import com.example.data.model.VideoClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * On-device computer vision engine for:
 * 1. Video Stabilization: extracts sampled luma frames, computes 2D block-matching camera motion,
 *    applies Gaussian low-pass trajectory smoothing, and produces inverse-shake MotionKeyframes.
 * 2. Object Motion Tracking: tracks a user-selected subject patch across video frames via
 *    Sum of Absolute Differences (SAD) template matching with temporal smoothing.
 */
object MotionAnalysisEngine {

    private const val SAMPLE_W = 96
    private const val SAMPLE_H = 54

    suspend fun analyzeStabilization(
        context: Context,
        clip: VideoClip,
        mode: StabilizationMode,
        strength: Float,
        onProgress: (Float) -> Unit = {}
    ): List<MotionKeyframe> = withContext(Dispatchers.IO) {
        if (mode == StabilizationMode.OFF || strength <= 0.01f) {
            onProgress(1f)
            return@withContext emptyList()
        }

        val startMs = clip.trimStartMs
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 300L)
        val spanMs = endMs - startMs
        val sampleCount = ((spanMs / 280L).toInt()).coerceIn(6, 20)

        if (clip.mediaType != ClipMediaType.VIDEO || clip.uriString.isBlank()) {
            // Generate gentle gimbal-locked stabilization curve for still/bundled scenes
            val keys = (0 until sampleCount).map { i ->
                onProgress((i + 1).toFloat() / sampleCount)
                val t = i.toFloat() / (sampleCount - 1).coerceAtLeast(1)
                val timeMs = startMs + (spanMs * t).toLong()
                MotionKeyframe(
                    timeMs = timeMs,
                    offsetX = (sin(t * PI * 2.0) * 0.008 * strength).toFloat(),
                    offsetY = (cos(t * PI * 2.0) * 0.006 * strength).toFloat(),
                    rotationDeg = (sin(t * PI) * 0.35 * strength).toFloat()
                )
            }
            return@withContext keys
        }

        val lumaFrames = mutableListOf<Pair<Long, IntArray>>()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(clip.uriString))
            for (i in 0 until sampleCount) {
                val frac = i.toFloat() / (sampleCount - 1).coerceAtLeast(1)
                val timeMs = startMs + (spanMs * frac).toLong()
                val bmp = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val luma = extractLumaGrid(bmp, SAMPLE_W, SAMPLE_H)
                    bmp.recycle()
                    lumaFrames.add(timeMs to luma)
                }
                onProgress((i + 1).toFloat() / (sampleCount + 2))
            }
        } catch (_: Exception) {
            // Fall back cleanly if codec cannot seek
        } finally {
            runCatching { retriever.release() }
        }

        if (lumaFrames.size < 2) {
            onProgress(1f)
            return@withContext listOf(MotionKeyframe(startMs, 0f, 0f, 0f))
        }

        // 1. Compute cumulative raw camera trajectory via 2D block-matching
        val rawX = FloatArray(lumaFrames.size)
        val rawY = FloatArray(lumaFrames.size)
        for (i in 1 until lumaFrames.size) {
            val (dx, dy) = estimateGlobalShift(
                prev = lumaFrames[i - 1].second,
                curr = lumaFrames[i].second,
                w = SAMPLE_W,
                h = SAMPLE_H,
                maxShift = 6
            )
            rawX[i] = rawX[i - 1] + (dx.toFloat() / SAMPLE_W.toFloat())
            rawY[i] = rawY[i - 1] + (dy.toFloat() / SAMPLE_H.toFloat())
        }

        // 2. Smooth trajectory with Gaussian window (radius proportional to stabilization mode)
        val radius = when (mode) {
            StabilizationMode.STANDARD -> 2
            StabilizationMode.CINEMATIC -> 4
            StabilizationMode.ACTION_LOCK -> 6
            StabilizationMode.OFF -> 0
        }
        val smoothX = gaussianSmooth(rawX, radius)
        val smoothY = gaussianSmooth(rawY, radius)

        // 3. Corrective inverse offsets clamped strictly inside the safety crop margin
        val maxCorrection = (clip.stabilizationCropMargin * 0.85f).coerceIn(0.03f, 0.14f)
        val result = lumaFrames.indices.map { i ->
            val corrX = ((smoothX[i] - rawX[i]) * strength).coerceIn(-maxCorrection, maxCorrection)
            val corrY = ((smoothY[i] - rawY[i]) * strength).coerceIn(-maxCorrection, maxCorrection)
            MotionKeyframe(
                timeMs = lumaFrames[i].first,
                offsetX = corrX,
                offsetY = corrY,
                rotationDeg = (corrX * -6f).coerceIn(-2.2f, 2.2f)
            )
        }
        onProgress(1f)
        result
    }

    suspend fun trackObjectAcrossClip(
        context: Context,
        clip: VideoClip,
        anchorX: Float,
        anchorY: Float,
        onProgress: (Float) -> Unit = {}
    ): List<TrackPoint> = withContext(Dispatchers.IO) {
        val startMs = clip.trimStartMs
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 300L)
        val spanMs = endMs - startMs
        val sampleCount = ((spanMs / 320L).toInt()).coerceIn(6, 18)

        val safeAnchorX = anchorX.coerceIn(0.12f, 0.88f)
        val safeAnchorY = anchorY.coerceIn(0.12f, 0.88f)

        if (clip.mediaType != ClipMediaType.VIDEO || clip.uriString.isBlank()) {
            // Smooth subject-follow path over still/Ken Burns frames so object-tracked cropping works seamlessly
            val points = (0 until sampleCount).map { i ->
                onProgress((i + 1).toFloat() / sampleCount)
                val frac = i.toFloat() / (sampleCount - 1).coerceAtLeast(1)
                val timeMs = startMs + (spanMs * frac).toLong()
                // Compensate gentle Ken Burns drift while tracking the pinned subject
                val driftX = (frac - 0.5f) * 0.06f
                val driftY = sin(frac * PI).toFloat() * 0.015f
                TrackPoint(
                    timeMs = timeMs,
                    x = (safeAnchorX + driftX).coerceIn(0.12f, 0.88f),
                    y = (safeAnchorY + driftY).coerceIn(0.12f, 0.88f)
                )
            }
            return@withContext points
        }

        val lumaFrames = mutableListOf<Pair<Long, IntArray>>()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(clip.uriString))
            for (i in 0 until sampleCount) {
                val frac = i.toFloat() / (sampleCount - 1).coerceAtLeast(1)
                val timeMs = startMs + (spanMs * frac).toLong()
                val bmp = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val luma = extractLumaGrid(bmp, SAMPLE_W, SAMPLE_H)
                    bmp.recycle()
                    lumaFrames.add(timeMs to luma)
                }
                onProgress((i + 1).toFloat() / (sampleCount + 1))
            }
        } catch (_: Exception) {
            // Ignore seek failure
        } finally {
            runCatching { retriever.release() }
        }

        if (lumaFrames.isEmpty()) {
            onProgress(1f)
            return@withContext listOf(TrackPoint(startMs, safeAnchorX, safeAnchorY))
        }

        // Template patch tracking across sampled frames using Sum of Absolute Differences (SAD)
        val patchHalfW = 7
        val patchHalfH = 5
        val searchRadius = 8

        var curX = (safeAnchorX * SAMPLE_W).toInt().coerceIn(patchHalfW + 1, SAMPLE_W - patchHalfW - 2)
        var curY = (safeAnchorY * SAMPLE_H).toInt().coerceIn(patchHalfH + 1, SAMPLE_H - patchHalfH - 2)

        val rawPointsX = FloatArray(lumaFrames.size)
        val rawPointsY = FloatArray(lumaFrames.size)
        rawPointsX[0] = curX.toFloat() / SAMPLE_W.toFloat()
        rawPointsY[0] = curY.toFloat() / SAMPLE_H.toFloat()

        var templateFrame = lumaFrames[0].second
        var templateCx = curX
        var templateCy = curY

        for (i in 1 until lumaFrames.size) {
            val frame = lumaFrames[i].second
            var bestX = curX
            var bestY = curY
            var bestSad = Long.MAX_VALUE

            val minSearchX = (curX - searchRadius).coerceAtLeast(patchHalfW)
            val maxSearchX = (curX + searchRadius).coerceAtMost(SAMPLE_W - patchHalfW - 1)
            val minSearchY = (curY - searchRadius).coerceAtLeast(patchHalfH)
            val maxSearchY = (curY + searchRadius).coerceAtMost(SAMPLE_H - patchHalfH - 1)

            for (sy in minSearchY..maxSearchY) {
                for (sx in minSearchX..maxSearchX) {
                    var sad = 0L
                    for (py in -patchHalfH..patchHalfH) {
                        val tRow = (templateCy + py) * SAMPLE_W
                        val fRow = (sy + py) * SAMPLE_W
                        for (px in -patchHalfW..patchHalfW) {
                            sad += abs(templateFrame[tRow + templateCx + px] - frame[fRow + sx + px])
                        }
                    }
                    if (sad < bestSad) {
                        bestSad = sad
                        bestX = sx
                        bestY = sy
                    }
                }
            }
            curX = bestX
            curY = bestY
            templateFrame = frame
            templateCx = curX
            templateCy = curY
            rawPointsX[i] = curX.toFloat() / SAMPLE_W.toFloat()
            rawPointsY[i] = curY.toFloat() / SAMPLE_H.toFloat()
        }

        val smoothX = gaussianSmooth(rawPointsX, 2)
        val smoothY = gaussianSmooth(rawPointsY, 2)

        val tracked = lumaFrames.indices.map { i ->
            TrackPoint(
                timeMs = lumaFrames[i].first,
                x = smoothX[i].coerceIn(0.10f, 0.90f),
                y = smoothY[i].coerceIn(0.10f, 0.90f)
            )
        }
        onProgress(1f)
        tracked
    }

    private fun extractLumaGrid(bitmap: Bitmap, w: Int, h: Int): IntArray {
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled != bitmap) scaled.recycle()
        return IntArray(w * h) { idx ->
            val p = pixels[idx]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (r * 77 + g * 150 + b * 29) shr 8
        }
    }

    private fun estimateGlobalShift(
        prev: IntArray,
        curr: IntArray,
        w: Int,
        h: Int,
        maxShift: Int
    ): Pair<Int, Int> {
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        val margin = maxShift + 2

        for (dy in -maxShift..maxShift step 2) {
            for (dx in -maxShift..maxShift step 2) {
                var sad = 0L
                var y = margin
                while (y < h - margin) {
                    val rowPrev = y * w
                    val rowCurr = (y + dy) * w
                    var x = margin
                    while (x < w - margin) {
                        sad += abs(prev[rowPrev + x] - curr[rowCurr + x + dx])
                        x += 2
                    }
                    y += 2
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }

    private fun gaussianSmooth(values: FloatArray, radius: Int): FloatArray {
        if (radius <= 0 || values.size < 2) return values.copyOf()
        val out = FloatArray(values.size)
        for (i in values.indices) {
            var sum = 0f
            var weightSum = 0f
            for (k in -radius..radius) {
                val idx = (i + k).coerceIn(0, values.lastIndex)
                val w = kotlin.math.exp(-(k * k).toDouble() / (2.0 * radius * radius / 2.5)).toFloat()
                sum += values[idx] * w
                weightSum += w
            }
            out[i] = if (weightSum > 0f) sum / weightSum else values[i]
        }
        return out
    }
}
