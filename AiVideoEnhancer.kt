package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.data.model.AiEnhanceGoal
import com.example.data.model.ClipMediaType
import com.example.data.model.FilterPreset
import com.example.data.model.StabilizationMode
import com.example.data.model.VideoClip
import com.example.media.BundledScenes
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiVideoEnhancer"

data class AiEnhancementResult(
    val filterPreset: FilterPreset,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val warmth: Float,
    val sharpness: Float,
    val smartSharpness: Float,
    val smoothness: Float,
    val noiseReduction: Float,
    val recommendedStabilization: StabilizationMode,
    val detectedSubject: String,
    val subjectX: Float,
    val subjectY: Float,
    val directorNotes: String
)

sealed interface AiEnhanceUiState {
    data object Idle : AiEnhanceUiState
    data class Analyzing(val goal: AiEnhanceGoal) : AiEnhanceUiState
    data class Success(val result: AiEnhancementResult) : AiEnhanceUiState
    data class Error(val message: String) : AiEnhanceUiState
}

class AiVideoEnhancer(private val context: Context) {

    private val enhancementSchema = Schema.obj(
        properties = mapOf(
            "filterPreset" to Schema.enumeration(
                values = FilterPreset.entries.map { it.name },
                description = "Best matching cinema LUT preset for this frame"
            ),
            "brightness" to Schema.double(description = "Brightness offset from -0.25 to 0.25"),
            "contrast" to Schema.double(description = "Contrast offset from -0.30 to 0.35"),
            "saturation" to Schema.double(description = "Saturation offset from -0.40 to 0.45"),
            "warmth" to Schema.double(description = "Color temperature warmth from -0.30 to 0.30"),
            "sharpness" to Schema.double(description = "Standard sharpness from 0.0 to 0.85"),
            "smartSharpness" to Schema.double(description = "Adaptive edge-aware smart sharpness from 0.0 to 0.90"),
            "smoothness" to Schema.double(description = "Surface/skin smoothness from 0.0 to 0.70"),
            "noiseReduction" to Schema.double(description = "Luminance & chroma noise reduction from 0.0 to 0.85"),
            "recommendedStabilization" to Schema.enumeration(
                values = StabilizationMode.entries.map { it.name },
                description = "Recommended stabilization mode for this scene"
            ),
            "detectedSubject" to Schema.string(description = "Short 2-4 word label of the primary focal subject in the frame"),
            "subjectX" to Schema.double(description = "Normalized horizontal center (0.15 to 0.85) of the primary subject"),
            "subjectY" to Schema.double(description = "Normalized vertical center (0.15 to 0.85) of the primary subject"),
            "directorNotes" to Schema.string(description = "Concise 1-2 sentence pro colorist explanation of what was enhanced")
        )
    )

    // Lazy initialization per Firebase AI Logic contract — never evaluate eagerly at construction time
    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = enhancementSchema
                temperature = 0.35f
            }
        )
    }

    suspend fun analyzeAndEnhance(
        clip: VideoClip,
        localSourceMs: Long,
        goal: AiEnhanceGoal
    ): AiEnhancementResult {
        val frameBitmap = extractAnalysisFrame(clip, localSourceMs)
            ?: throw IllegalStateException("Could not extract a frame from the selected clip.")

        try {
            val prompt = """
                You are a senior Hollywood colorist and finishing cinematographer working inside a pro mobile NLE.
                Analyze the attached video frame carefully for exposure, dynamic range, white balance, edge clarity, sensor noise, skin/surface texture, and main focal subject position.
                Enhancement Goal: ${goal.label} — ${goal.promptHint}
                Clip name: "${clip.displayName}", Type: ${clip.mediaType.name}.
                Return calibrated, tasteful pro parameters (avoid extreme over-processing). Identify the primary focal subject's normalized (subjectX, subjectY) center coordinates in [0.15..0.85] for object motion tracking.
            """.trimIndent()

            val response = withTimeout(60_000L) {
                model.generateContent(
                    content {
                        image(frameBitmap)
                        text(prompt)
                    }
                )
            }

            val rawJson = response.text
                ?: throw IllegalStateException("AI Enhancer returned an empty response.")

            val json = JSONObject(rawJson)
            val presetName = json.optString("filterPreset", FilterPreset.ORIGINAL.name)
            val preset = FilterPreset.entries.find { it.name == presetName } ?: FilterPreset.ORIGINAL
            val stabName = json.optString("recommendedStabilization", StabilizationMode.STANDARD.name)
            val stabMode = StabilizationMode.entries.find { it.name == stabName } ?: StabilizationMode.STANDARD

            return AiEnhancementResult(
                filterPreset = preset,
                brightness = json.optDouble("brightness", 0.0).toFloat().coerceIn(-0.30f, 0.30f),
                contrast = json.optDouble("contrast", 0.08).toFloat().coerceIn(-0.35f, 0.40f),
                saturation = json.optDouble("saturation", 0.08).toFloat().coerceIn(-0.50f, 0.50f),
                warmth = json.optDouble("warmth", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                sharpness = json.optDouble("sharpness", 0.25).toFloat().coerceIn(0f, 1f),
                smartSharpness = json.optDouble("smartSharpness", 0.45).toFloat().coerceIn(0f, 1f),
                smoothness = json.optDouble("smoothness", 0.15).toFloat().coerceIn(0f, 1f),
                noiseReduction = json.optDouble("noiseReduction", 0.25).toFloat().coerceIn(0f, 1f),
                recommendedStabilization = stabMode,
                detectedSubject = json.optString("detectedSubject", "Primary Subject").ifBlank { "Primary Subject" },
                subjectX = json.optDouble("subjectX", 0.5).toFloat().coerceIn(0.15f, 0.85f),
                subjectY = json.optDouble("subjectY", 0.5).toFloat().coerceIn(0.15f, 0.85f),
                directorNotes = json.optString(
                    "directorNotes",
                    "Enhanced dynamic range, adaptive edge clarity, and tonal balance."
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI enhancement timed out", e)
            throw IllegalStateException("AI analysis timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI enhancement failed", e)
            throw e
        } finally {
            if (!frameBitmap.isRecycled) {
                frameBitmap.recycle()
            }
        }
    }

    private suspend fun extractAnalysisFrame(clip: VideoClip, localSourceMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val raw: Bitmap? = when (clip.mediaType) {
                ClipMediaType.BUNDLED_IMAGE -> {
                    val resId = BundledScenes.drawableResForKey(clip.drawableKey) ?: return@withContext null
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeResource(context.resources, resId, opts)
                }
                ClipMediaType.IMAGE -> {
                    runCatching {
                        context.contentResolver.openInputStream(Uri.parse(clip.uriString))?.use { stream ->
                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                            BitmapFactory.decodeStream(stream, null, opts)
                        }
                    }.getOrNull()
                }
                ClipMediaType.VIDEO -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, Uri.parse(clip.uriString))
                        retriever.getFrameAtTime(
                            localSourceMs * 1000L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed extracting video frame", e)
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }
            raw?.let { downscaleForAi(it, 768) }
        }

    private fun downscaleForAi(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDim && h <= maxDim) return source
        val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
        val scaled = Bitmap.createScaledBitmap(
            source,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true
        )
        if (scaled != source) source.recycle()
        return scaled
    }
}
