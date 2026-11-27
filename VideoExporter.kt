package com.example.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.model.ClipMediaType
import com.example.data.model.ExportCodec
import com.example.data.model.ExportConfig
import com.example.data.model.ExportProgressState
import com.example.data.model.TimelineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

@OptIn(UnstableApi::class)
class VideoExporter(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var progressRunnable: Runnable? = null

    suspend fun exportTimeline(
        projectTitle: String,
        timeline: TimelineState,
        config: ExportConfig,
        onStateChanged: (ExportProgressState) -> Unit
    ) {
        if (timeline.clips.isEmpty()) {
            onStateChanged(ExportProgressState.Error("Add at least one clip to the timeline before exporting."))
            return
        }

        onStateChanged(ExportProgressState.Preparing)

        val preparedItems = withContext(Dispatchers.IO) {
            buildEditedVideoItems(timeline, config)
        }
        if (preparedItems.isEmpty()) {
            onStateChanged(ExportProgressState.Error("Unable to prepare media sources for export."))
            return
        }

        val audioItems = withContext(Dispatchers.IO) {
            buildEditedAudioItems(timeline)
        }

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeTitle = projectTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(28).ifBlank { "CineCut_Movie" }
        val fileName = "${safeTitle}_${System.currentTimeMillis()}.mp4"
        val tempOutputFile = File(exportDir, fileName)
        if (tempOutputFile.exists()) tempOutputFile.delete()

        val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(preparedItems)
        val sequences = mutableListOf(videoSequence)
        if (audioItems.isNotEmpty()) {
            val audioSeq = EditedMediaItemSequence.withAudioFrom(audioItems)
            sequences.add(audioSeq)
        }

        val composition = Composition.Builder(sequences)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(Presentation.createForHeight(config.resolution.heightPx))
                )
            )
            .build()

        val videoMimeType = when (config.codec) {
            ExportCodec.H264 -> MimeTypes.VIDEO_H264
            ExportCodec.H265 -> MimeTypes.VIDEO_H265
        }

        withContext(Dispatchers.Main) {
            cancel()
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopPolling()
                    activeTransformer = null
                    val savedName = saveToMediaStoreMovies(tempOutputFile, fileName)
                    onStateChanged(
                        ExportProgressState.Success(
                            outputFilePath = tempOutputFile.absolutePath,
                            galleryDisplayName = savedName,
                            fileSizeBytes = tempOutputFile.length(),
                            durationMs = exportResult.durationMs.takeIf { it > 0L } ?: timeline.totalDurationMs
                        )
                    )
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    stopPolling()
                    activeTransformer = null
                    onStateChanged(
                        ExportProgressState.Error(
                            exportException.localizedMessage ?: "Hardware encoder failed during export."
                        )
                    )
                }
            }

            val transformer = Transformer.Builder(context)
                .setVideoMimeType(videoMimeType)
                .addListener(listener)
                .build()

            activeTransformer = transformer
            onStateChanged(ExportProgressState.Exporting(1))
            transformer.start(composition, tempOutputFile.absolutePath)

            val holder = ProgressHolder()
            val poller = object : Runnable {
                override fun run() {
                    val t = activeTransformer ?: return
                    val state = t.getProgress(holder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onStateChanged(ExportProgressState.Exporting(holder.progress.coerceIn(1, 99)))
                    }
                    if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        mainHandler.postDelayed(this, 250L)
                    }
                }
            }
            progressRunnable = poller
            mainHandler.postDelayed(poller, 250L)
        }
    }

    fun cancel() {
        stopPolling()
        runCatching { activeTransformer?.cancel() }
        activeTransformer = null
    }

    private fun stopPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private suspend fun buildEditedVideoItems(
        timeline: TimelineState,
        config: ExportConfig
    ): List<EditedMediaItem> {
        val result = mutableListOf<EditedMediaItem>()
        var timelineCursorMs = 0L

        for (clip in timeline.clips) {
            val clipStartMs = timelineCursorMs
            val clipEndMs = clipStartMs + clip.timelineDurationMs
            timelineCursorMs = clipEndMs

            val videoEffects = mutableListOf<Effect>()

            // Rotation / horizontal flip
            val scaleX = if (clip.flipHorizontal) -1f else 1f
            if (clip.rotationDegrees != 0 || clip.flipHorizontal) {
                videoEffects.add(
                    ScaleAndRotateTransformation.Builder()
                        .setRotationDegrees(clip.rotationDegrees.toFloat())
                        .setScale(scaleX, 1f)
                        .build()
                )
            }

            // Color Grading & Filter LUT GL shaders
            videoEffects.addAll(ColorGradingEngine.buildMedia3Effects(clip))

            // Sharpness, Smart Sharpness, Smoothness & Noise Reduction GL shader
            if (clip.hasDetailAdjustments) {
                videoEffects.add(
                    CinemaDetailGlEffect(
                        sharpness = clip.sharpness,
                        smartSharpness = clip.smartSharpness,
                        smoothness = clip.smoothness,
                        noiseReduction = clip.noiseReduction
                    )
                )
            }

            // Video Stabilization + Motion-Tracked Video Cropping GPU MatrixTransformation
            if (clip.hasCustomCrop ||
                (clip.motionTrackEnabled && clip.trackKeyframes.isNotEmpty()) ||
                (clip.stabilizationMode != com.example.data.model.StabilizationMode.OFF && clip.stabilizationStrength > 0.01f)
            ) {
                videoEffects.add(DynamicFramingMatrixTransformation(clip))
            }

            // Burn matching Text Overlays into this clip
            val overlappingTitles = timeline.textOverlays.filter { overlay ->
                overlay.startTimeMs < clipEndMs && overlay.endTimeMs > clipStartMs && overlay.text.isNotBlank()
            }
            if (overlappingTitles.isNotEmpty()) {
                val overlays = overlappingTitles.map { title ->
                    val label = if (title.subtitle.isNotBlank()) {
                        "${title.text}\n${title.subtitle}"
                    } else {
                        title.text
                    }
                    val spannable = SpannableString(label).apply {
                        setSpan(
                            ForegroundColorSpan(title.colorHex.toInt()),
                            0,
                            length,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                    val yNdc = (1f - 2f * title.verticalBias).coerceIn(-0.85f, 0.85f)
                    val overlaySettings = StaticOverlaySettings.Builder()
                        .setOverlayFrameAnchor(0f, 0f)
                        .setBackgroundFrameAnchor(0f, yNdc)
                        .build()
                    TextOverlay.createStaticTextOverlay(spannable, overlaySettings)
                }
                videoEffects.add(OverlayEffect(overlays))
            }

            val audioProcessors = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
            if (kotlin.math.abs(clip.speed - 1f) > 0.02f) {
                audioProcessors.add(SonicAudioProcessor().apply { setSpeed(clip.speed) })
            }

            val effects = Effects(audioProcessors, videoEffects)

            when (clip.mediaType) {
                ClipMediaType.BUNDLED_IMAGE -> {
                    val key = clip.drawableKey ?: continue
                    val localFile = BundledScenes.ensureLocalFileForScene(context, key) ?: continue
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.fromFile(localFile))
                        .setImageDurationMs(clip.timelineDurationMs)
                        .build()
                    result.add(
                        EditedMediaItem.Builder(mediaItem)
                            .setFrameRate(config.fps.fps)
                            .setRemoveAudio(true)
                            .setEffects(effects)
                            .build()
                    )
                }
                ClipMediaType.IMAGE -> {
                    if (clip.uriString.isBlank()) continue
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.parse(clip.uriString))
                        .setImageDurationMs(clip.timelineDurationMs)
                        .build()
                    result.add(
                        EditedMediaItem.Builder(mediaItem)
                            .setFrameRate(config.fps.fps)
                            .setRemoveAudio(true)
                            .setEffects(effects)
                            .build()
                    )
                }
                ClipMediaType.VIDEO -> {
                    if (clip.uriString.isBlank()) continue
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.parse(clip.uriString))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(clip.trimStartMs)
                                .setEndPositionMs(clip.trimEndMs)
                                .build()
                        )
                        .build()
                    result.add(
                        EditedMediaItem.Builder(mediaItem)
                            .setRemoveAudio(clip.isMuted || clip.volume <= 0.01f)
                            .setEffects(effects)
                            .build()
                    )
                }
            }
        }
        return result
    }

    private fun buildEditedAudioItems(timeline: TimelineState): List<EditedMediaItem> {
        val validTracks = timeline.audioTracks.filter { !it.isMuted && it.uriString.isNotBlank() }
        if (validTracks.isEmpty()) return emptyList()
        val maxDur = timeline.totalDurationMs.coerceAtLeast(1000L)
        return validTracks.map { track ->
            val clipEnd = track.durationMs.coerceAtMost(maxDur)
            val item = MediaItem.Builder()
                .setUri(Uri.parse(track.uriString))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(clipEnd)
                        .build()
                )
                .build()
            EditedMediaItem.Builder(item)
                .setRemoveVideo(true)
                .build()
        }
    }

    private fun saveToMediaStoreMovies(sourceFile: File, displayName: String): String {
        if (!sourceFile.exists()) return displayName
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineCut")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                displayName
            }.getOrDefault(displayName)
        } else {
            displayName
        }
    }
}
