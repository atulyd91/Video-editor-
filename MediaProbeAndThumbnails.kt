package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.annotation.DrawableRes
import com.example.R
import com.example.data.model.ClipMediaType
import com.example.data.model.VideoClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object BundledScenes {
    const val KEY_ALPINE = "scene_alpine"
    const val KEY_TOKYO = "scene_tokyo"
    const val KEY_COAST = "scene_coast"

    data class SceneMeta(
        val key: String,
        val title: String,
        @DrawableRes val resId: Int
    )

    val allScenes = listOf(
        SceneMeta(KEY_ALPINE, "Alpine Dawn", R.drawable.img_sample_alpine_1795797421352),
        SceneMeta(KEY_TOKYO, "Shinjuku Rain", R.drawable.img_sample_tokyo_1795797423756),
        SceneMeta(KEY_COAST, "Pacific Sunset", R.drawable.img_sample_coast_1795797515718)
    )

    @DrawableRes
    fun drawableResForKey(key: String?): Int? = when (key) {
        KEY_ALPINE -> R.drawable.img_sample_alpine_1795797421352
        KEY_TOKYO -> R.drawable.img_sample_tokyo_1795797423756
        KEY_COAST -> R.drawable.img_sample_coast_1795797515718
        else -> null
    }

    /**
     * Copies a bundled drawable scene to a local cache JPEG file so Media3 Transformer
     * can consume it as a standard file:// MediaItem URI during hardware MP4 export.
     */
    suspend fun ensureLocalFileForScene(context: Context, key: String): File? =
        withContext(Dispatchers.IO) {
            val resId = drawableResForKey(key) ?: return@withContext null
            val dir = File(context.cacheDir, "studio_scenes").apply { mkdirs() }
            val outFile = File(dir, "$key.jpg")
            if (outFile.exists() && outFile.length() > 1024L) {
                return@withContext outFile
            }
            val bitmap = BitmapFactory.decodeResource(context.resources, resId) ?: return@withContext null
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, stream)
            }
            outFile
        }
}

object MediaProbeAndThumbnails {
    private val thumbCache = object : LruCache<String, List<Bitmap>>(24) {}

    suspend fun probePickedMedia(context: Context, uri: Uri): VideoClip = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val displayName = queryDisplayName(context, uri) ?: "Imported Clip"

        val isVideo = mime.startsWith("video/")
        if (isVideo) {
            var durationMs = 5000L
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                durationMs = durStr?.toLongOrNull()?.coerceAtLeast(500L) ?: 5000L
            } catch (_: Exception) {
                durationMs = 5000L
            } finally {
                runCatching { retriever.release() }
            }
            VideoClip(
                mediaType = ClipMediaType.VIDEO,
                uriString = uri.toString(),
                displayName = displayName.substringBeforeLast('.'),
                sourceDurationMs = durationMs,
                trimStartMs = 0L,
                trimEndMs = durationMs,
                kenBurnsEnabled = false
            )
        } else {
            VideoClip(
                mediaType = ClipMediaType.IMAGE,
                uriString = uri.toString(),
                displayName = displayName.substringBeforeLast('.'),
                sourceDurationMs = 4000L,
                trimStartMs = 0L,
                trimEndMs = 4000L,
                kenBurnsEnabled = true
            )
        }
    }

    suspend fun probeAudioDurationMs(context: Context, uri: Uri): Pair<String, Long> =
        withContext(Dispatchers.IO) {
            val displayName = (queryDisplayName(context, uri) ?: "Audio Track").substringBeforeLast('.')
            var durationMs = 15000L
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                durationMs = durStr?.toLongOrNull()?.coerceAtLeast(1000L) ?: 15000L
            } catch (_: Exception) {
                durationMs = 15000L
            } finally {
                runCatching { retriever.release() }
            }
            displayName to durationMs
        }

    suspend fun loadFilmstripThumbnails(
        context: Context,
        clip: VideoClip,
        frameCount: Int = 5
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val cacheKey = "${clip.id}_${clip.uriString}_${clip.drawableKey}_${clip.trimStartMs}_${clip.trimEndMs}_$frameCount"
        thumbCache.get(cacheKey)?.let { return@withContext it }

        val frames = when (clip.mediaType) {
            ClipMediaType.BUNDLED_IMAGE -> {
                val resId = BundledScenes.drawableResForKey(clip.drawableKey)
                val bmp = resId?.let { decodeSampledDrawable(context, it, 160, 90) }
                if (bmp != null) List(frameCount) { bmp } else emptyList()
            }
            ClipMediaType.IMAGE -> {
                val bmp = runCatching {
                    context.contentResolver.openInputStream(Uri.parse(clip.uriString))?.use { stream ->
                        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                        BitmapFactory.decodeStream(stream, null, opts)
                    }
                }.getOrNull()
                if (bmp != null) List(frameCount) { bmp } else emptyList()
            }
            ClipMediaType.VIDEO -> {
                val list = mutableListOf<Bitmap>()
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, Uri.parse(clip.uriString))
                    val startUs = clip.trimStartMs * 1000L
                    val spanUs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(300L) * 1000L
                    for (i in 0 until frameCount) {
                        val tUs = startUs + (spanUs * i) / frameCount.coerceAtLeast(1)
                        val frame = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (frame != null) {
                            val scaled = Bitmap.createScaledBitmap(frame, 144, 84, true)
                            if (scaled != frame) frame.recycle()
                            list.add(scaled)
                        }
                    }
                } catch (_: Exception) {
                    // Gracefully return any frames extracted so far
                } finally {
                    runCatching { retriever.release() }
                }
                list
            }
        }
        if (frames.isNotEmpty()) {
            thumbCache.put(cacheKey, frames)
        }
        frames
    }

    private fun decodeSampledDrawable(context: Context, @DrawableRes resId: Int, reqW: Int, reqH: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, opts)
        var sample = 1
        while (opts.outWidth / sample > reqW * 2 && opts.outHeight / sample > reqH * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeResource(context.resources, resId, decodeOpts)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
