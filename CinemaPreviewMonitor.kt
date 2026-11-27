package com.example.ui.editor

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.ActiveClipWindow
import com.example.data.model.ClipMediaType
import com.example.data.model.FilterPreset
import com.example.data.model.StabilizationMode
import com.example.data.model.TextOverlayItem
import com.example.data.model.TimelineState
import com.example.data.model.TitleStyle
import com.example.data.model.TransitionType
import com.example.data.model.VideoClip
import com.example.media.BundledScenes
import com.example.media.ColorGradingEngine
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioGraphite
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.TrackCyan
import com.example.ui.theme.TrackViolet
import kotlin.math.abs

@OptIn(UnstableApi::class)
@Composable
fun CinemaPreviewMonitor(
    timeline: TimelineState,
    playheadMs: Long,
    isPlaying: Boolean,
    showSafeGrid: Boolean,
    isCropEditingMode: Boolean,
    isComparingOriginal: Boolean,
    onUpdateCropRect: (Float, Float, Float, Float) -> Unit,
    onUpdateTrackTarget: (Float, Float) -> Unit,
    onAddMediaClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeWindow = remember(timeline, playheadMs) {
        timeline.clipAtTimelinePosition(playheadMs)
    }

    val videoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    val audioPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    var loadedVideoUri by remember { mutableStateOf<String?>(null) }
    var loadedAudioUri by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            videoPlayer.release()
            audioPlayer.release()
        }
    }

    LaunchedEffect(
        activeWindow?.clip?.id,
        activeWindow?.clip?.uriString,
        activeWindow?.clip?.speed,
        activeWindow?.clip?.volume,
        activeWindow?.clip?.isMuted,
        isPlaying
    ) {
        val clip = activeWindow?.clip
        if (clip != null && clip.mediaType == ClipMediaType.VIDEO && clip.uriString.isNotBlank()) {
            if (loadedVideoUri != clip.uriString) {
                loadedVideoUri = clip.uriString
                videoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(clip.uriString)))
                videoPlayer.prepare()
            }
            videoPlayer.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 4f))
            videoPlayer.volume = if (clip.isMuted) 0f else clip.volume.coerceIn(0f, 1f)
            val targetPos = activeWindow.localSourceMs
            if (abs(videoPlayer.currentPosition - targetPos) > 180L) {
                videoPlayer.seekTo(targetPos)
            }
            videoPlayer.playWhenReady = isPlaying
        } else {
            videoPlayer.playWhenReady = false
        }
    }

    LaunchedEffect(playheadMs, isPlaying) {
        val win = activeWindow ?: return@LaunchedEffect
        if (!isPlaying && win.clip.mediaType == ClipMediaType.VIDEO && loadedVideoUri == win.clip.uriString) {
            if (abs(videoPlayer.currentPosition - win.localSourceMs) > 90L) {
                videoPlayer.seekTo(win.localSourceMs)
            }
        }
    }

    val activeAudioTrack = remember(timeline.audioTracks, playheadMs) {
        timeline.audioTracks.firstOrNull { track ->
            !track.isMuted &&
                track.uriString.isNotBlank() &&
                playheadMs >= track.startTimeMs &&
                playheadMs < track.endTimeMs
        }
    }

    LaunchedEffect(activeAudioTrack?.id, activeAudioTrack?.volume, isPlaying) {
        if (activeAudioTrack != null && isPlaying) {
            if (loadedAudioUri != activeAudioTrack.uriString) {
                loadedAudioUri = activeAudioTrack.uriString
                audioPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(activeAudioTrack.uriString)))
                audioPlayer.prepare()
            }
            audioPlayer.volume = activeAudioTrack.volume.coerceIn(0f, 1f)
            val desiredPos = (playheadMs - activeAudioTrack.startTimeMs).coerceAtLeast(0L)
            if (abs(audioPlayer.currentPosition - desiredPos) > 250L) {
                audioPlayer.seekTo(desiredPos)
            }
            audioPlayer.playWhenReady = true
        } else {
            audioPlayer.playWhenReady = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioObsidian)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val aspect = timeline.aspectRatio.ratio
            val containerRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 16f / 9f
            val frameModifier = if (containerRatio > aspect) {
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspect)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
            }

            Box(
                modifier = frameModifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                    .clipToBounds()
                    .testTag("cinema_preview_canvas")
            ) {
                if (activeWindow == null) {
                    EmptyMonitorPlaceholder(onAddMediaClick = onAddMediaClick)
                } else {
                    PreviewFrameStack(
                        window = activeWindow,
                        videoPlayer = videoPlayer,
                        applyCroppedZoom = !isCropEditingMode,
                        isComparingOriginal = isComparingOriginal
                    )

                    // Active Title Overlays
                    val visibleTitles = timeline.textOverlays.filter {
                        playheadMs in it.startTimeMs..it.endTimeMs
                    }
                    visibleTitles.forEach { title ->
                        val localMs = (playheadMs - title.startTimeMs).coerceAtLeast(0L)
                        val remainingMs = (title.endTimeMs - playheadMs).coerceAtLeast(0L)
                        val fadeAlpha = minOf(
                            (localMs / 260f).coerceIn(0f, 1f),
                            (remainingMs / 260f).coerceIn(0f, 1f)
                        )
                        TitleOverlayRenderer(
                            overlay = title,
                            alpha = fadeAlpha,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Interactive Crop Bounding Box & Object Motion Tracking Reticle Overlay
                    if (isCropEditingMode) {
                        InteractiveCropAndTrackOverlay(
                            clip = activeWindow.clip,
                            localSourceMs = activeWindow.localSourceMs,
                            isPlaying = isPlaying,
                            onUpdateCropRect = onUpdateCropRect,
                            onUpdateTrackTarget = onUpdateTrackTarget,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (showSafeGrid) {
                        SafeAreaGridOverlay(modifier = Modifier.fillMaxSize())
                    }

                    // Live Studio HUD Badges (Stabilized, Tracked, Comparing Original)
                    MonitorStatusHud(
                        clip = activeWindow.clip,
                        isComparingOriginal = isComparingOriginal,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MonitorStatusHud(
    clip: VideoClip,
    isComparingOriginal: Boolean,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isComparingOriginal) {
            HudPill("ORIGINAL", CinemaAmber)
        } else {
            if (clip.stabilizationMode != StabilizationMode.OFF && clip.stabilizationStrength > 0.01f) {
                HudPill("STAB ${clip.stabilizationMode.label.uppercase()}", StudioEmerald)
            }
            if (clip.motionTrackEnabled) {
                HudPill("TRACK LOCK", TrackCyan)
            }
            if (clip.aiEnhancedSummary != null) {
                HudPill("AI MASTER", TrackViolet)
            }
        }
    }
}

@Composable
private fun HudPill(text: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = StudioObsidian.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = accent,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewFrameStack(
    window: ActiveClipWindow,
    videoPlayer: ExoPlayer,
    applyCroppedZoom: Boolean,
    isComparingOriginal: Boolean
) {
    val clip = window.clip
    val nextClip = window.nextClip
    val t = window.transitionOutProgress
    val transType = clip.transitionOut

    val outAlpha = when (transType) {
        TransitionType.CROSS_DISSOLVE -> 1f - t
        TransitionType.FADE_BLACK, TransitionType.DIP_WHITE -> if (t < 0.5f) 1f - (t * 2f) else 0f
        else -> 1f
    }
    val outOffsetFraction = if (transType == TransitionType.SLIDE_LEFT) -t else 0f
    val outExtraZoom = if (transType == TransitionType.ZOOM_IN) 1f + (t * 0.25f) else 1f

    Box(modifier = Modifier.fillMaxSize()) {
        if (nextClip != null && t > 0f && transType != TransitionType.NONE) {
            val inAlpha = when (transType) {
                TransitionType.CROSS_DISSOLVE -> t
                TransitionType.FADE_BLACK, TransitionType.DIP_WHITE -> if (t > 0.5f) (t - 0.5f) * 2f else 0f
                else -> 1f
            }
            val inOffsetFraction = if (transType == TransitionType.SLIDE_LEFT) 1f - t else 0f
            ClipVisualLayer(
                clip = nextClip,
                localSourceMs = nextClip.trimStartMs,
                progressFraction = 0f,
                videoPlayer = null,
                alpha = inAlpha,
                offsetXFraction = inOffsetFraction,
                extraScale = 1f,
                applyCroppedZoom = applyCroppedZoom,
                isComparingOriginal = isComparingOriginal
            )
        }

        ClipVisualLayer(
            clip = clip,
            localSourceMs = window.localSourceMs,
            progressFraction = window.progressFraction,
            videoPlayer = if (clip.mediaType == ClipMediaType.VIDEO) videoPlayer else null,
            alpha = outAlpha,
            offsetXFraction = outOffsetFraction,
            extraScale = outExtraZoom,
            applyCroppedZoom = applyCroppedZoom,
            isComparingOriginal = isComparingOriginal
        )

        if (t > 0f && (transType == TransitionType.FADE_BLACK || transType == TransitionType.DIP_WHITE)) {
            val peak = 1f - abs(t - 0.5f) * 2f
            val veilColor = if (transType == TransitionType.DIP_WHITE) Color.White else Color.Black
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(veilColor.copy(alpha = peak.coerceIn(0f, 1f)))
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ClipVisualLayer(
    clip: VideoClip,
    localSourceMs: Long,
    progressFraction: Float,
    videoPlayer: ExoPlayer?,
    alpha: Float,
    offsetXFraction: Float,
    extraScale: Float,
    applyCroppedZoom: Boolean,
    isComparingOriginal: Boolean
) {
    val colorMatrix = remember(
        clip.filterPreset, clip.brightness, clip.contrast, clip.saturation, clip.warmth,
        clip.sharpness, clip.smartSharpness, clip.smoothness, clip.noiseReduction, isComparingOriginal
    ) {
        if (isComparingOriginal) {
            androidx.compose.ui.graphics.ColorMatrix()
        } else {
            ColorGradingEngine.buildComposeColorMatrix(clip)
        }
    }
    val colorFilter = remember(colorMatrix) { ColorFilter.colorMatrix(colorMatrix) }

    // Smoothness + Noise Reduction live visual softening (when not comparing original)
    val smoothBlurDp = if (isComparingOriginal) {
        0.dp
    } else {
        ((clip.smoothness * 2.2f) + (clip.noiseReduction * 1.1f)).dp
    }

    val kenBurnsScale = if (clip.kenBurnsEnabled && clip.mediaType != ClipMediaType.VIDEO && applyCroppedZoom) {
        1.0f + (0.12f * progressFraction)
    } else 1.0f
    val kenBurnsPanX = if (clip.kenBurnsEnabled && clip.mediaType != ClipMediaType.VIDEO && applyCroppedZoom) {
        (-14f + 28f * progressFraction)
    } else 0f

    // Stabilization transform
    val stab = remember(clip.stabilizationMode, clip.stabilizationStrength, clip.stabilizationKeyframes, localSourceMs, isComparingOriginal) {
        if (isComparingOriginal) null else clip.interpolateStabilization(localSourceMs)
    }
    val stabZoom = if (!isComparingOriginal && clip.stabilizationMode != StabilizationMode.OFF && clip.stabilizationStrength > 0.01f) {
        1f + (clip.stabilizationCropMargin * clip.stabilizationStrength).coerceIn(0f, 0.22f)
    } else 1f

    // Crop + Object Motion Tracking viewport transform
    val cropZoom: Float
    val cropShiftXFrac: Float
    val cropShiftYFrac: Float
    if (applyCroppedZoom && !isComparingOriginal && (clip.hasCustomCrop || (clip.motionTrackEnabled && clip.trackKeyframes.isNotEmpty()))) {
        val rect = clip.resolveActiveCropRect(localSourceMs)
        val w = (rect[2] - rect[0]).coerceIn(0.20f, 1f)
        val h = (rect[3] - rect[1]).coerceIn(0.20f, 1f)
        val cx = (rect[0] + rect[2]) * 0.5f
        val cy = (rect[1] + rect[3]) * 0.5f
        cropZoom = maxOf(1f / w, 1f / h).coerceIn(1f, 4.5f)
        cropShiftXFrac = (0.5f - cx) * cropZoom
        cropShiftYFrac = (0.5f - cy) * cropZoom
    } else {
        cropZoom = 1f
        cropShiftXFrac = 0f
        cropShiftYFrac = 0f
    }

    val blurModifier = if (smoothBlurDp > 0.15.dp) Modifier.blur(smoothBlurDp) else Modifier

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(blurModifier)
            .graphicsLayer {
                this.alpha = alpha.coerceIn(0f, 1f)
                this.rotationZ = clip.rotationDegrees.toFloat() + (stab?.rotationDeg ?: 0f)
                val flip = if (clip.flipHorizontal) -1f else 1f
                val totalScale = kenBurnsScale * extraScale * stabZoom * cropZoom
                this.scaleX = flip * totalScale
                this.scaleY = totalScale
                this.translationX = kenBurnsPanX +
                    (size.width * offsetXFraction) +
                    (size.width * cropShiftXFrac) +
                    (size.width * (stab?.offsetX ?: 0f))
                this.translationY = (size.height * cropShiftYFrac) +
                    (size.height * (stab?.offsetY ?: 0f))
            }
    ) {
        when (clip.mediaType) {
            ClipMediaType.BUNDLED_IMAGE -> {
                val resId = BundledScenes.drawableResForKey(clip.drawableKey)
                if (resId != null) {
                    Image(
                        painter = painterResource(id = resId),
                        contentDescription = clip.displayName,
                        contentScale = ContentScale.Crop,
                        colorFilter = colorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            ClipMediaType.IMAGE -> {
                AsyncImage(
                    model = clip.uriString,
                    contentDescription = clip.displayName,
                    contentScale = ContentScale.Crop,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxSize()
                )
            }
            ClipMediaType.VIDEO -> {
                if (videoPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                player = videoPlayer
                            }
                        },
                        update = { view ->
                            if (view.player != videoPlayer) {
                                view.player = videoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!isComparingOriginal && (
                            clip.filterPreset != FilterPreset.ORIGINAL ||
                                abs(clip.warmth) > 0.04f ||
                                abs(clip.brightness) > 0.04f
                            )
                    ) {
                        val params = remember(clip) { ColorGradingEngine.resolveParameters(clip) }
                        val tintColor = Color(
                            red = (params.redScale * 0.5f).coerceIn(0f, 1f),
                            green = (params.greenScale * 0.5f).coerceIn(0f, 1f),
                            blue = (params.blueScale * 0.5f).coerceIn(0f, 1f),
                            alpha = 0.14f
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(tintColor)
                        )
                    }
                } else {
                    AsyncImage(
                        model = clip.uriString,
                        contentDescription = clip.displayName,
                        contentScale = ContentScale.Crop,
                        colorFilter = colorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

private enum class CropDragHandle { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, TRACK_RETICLE, MOVE_BOX }

@Composable
private fun InteractiveCropAndTrackOverlay(
    clip: VideoClip,
    localSourceMs: Long,
    isPlaying: Boolean,
    onUpdateCropRect: (Float, Float, Float, Float) -> Unit,
    onUpdateTrackTarget: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeRect = remember(clip, localSourceMs, isPlaying) {
        if (isPlaying && clip.motionTrackEnabled && clip.trackKeyframes.isNotEmpty()) {
            clip.resolveActiveCropRect(localSourceMs)
        } else {
            floatArrayOf(clip.cropLeft, clip.cropTop, clip.cropRight, clip.cropBottom)
        }
    }
    val trackPt = remember(clip, localSourceMs, isPlaying) {
        if (clip.motionTrackEnabled && clip.trackKeyframes.isNotEmpty()) {
            clip.interpolateTrackPoint(localSourceMs)
        } else {
            com.example.data.model.TrackPoint(localSourceMs, clip.trackTargetX, clip.trackTargetY)
        }
    }

    var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(clip.id, clip.motionTrackEnabled) {
                detectTapGestures { offset ->
                    if (clip.motionTrackEnabled && size.width > 0 && size.height > 0) {
                        val nx = (offset.x / size.width.toFloat()).coerceIn(0.12f, 0.88f)
                        val ny = (offset.y / size.height.toFloat()).coerceIn(0.12f, 0.88f)
                        onUpdateTrackTarget(nx, ny)
                    }
                }
            }
            .pointerInput(clip.id, clip.cropLeft, clip.cropTop, clip.cropRight, clip.cropBottom, clip.motionTrackEnabled) {
                detectDragGestures(
                    onDragStart = { start ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val nx = start.x / w
                        val ny = start.y / h
                        val hitRadius = 0.11f

                        activeHandle = when {
                            clip.motionTrackEnabled &&
                                abs(nx - clip.trackTargetX) < hitRadius &&
                                abs(ny - clip.trackTargetY) < hitRadius -> CropDragHandle.TRACK_RETICLE
                            abs(nx - clip.cropLeft) < hitRadius && abs(ny - clip.cropTop) < hitRadius -> CropDragHandle.TOP_LEFT
                            abs(nx - clip.cropRight) < hitRadius && abs(ny - clip.cropTop) < hitRadius -> CropDragHandle.TOP_RIGHT
                            abs(nx - clip.cropLeft) < hitRadius && abs(ny - clip.cropBottom) < hitRadius -> CropDragHandle.BOTTOM_LEFT
                            abs(nx - clip.cropRight) < hitRadius && abs(ny - clip.cropBottom) < hitRadius -> CropDragHandle.BOTTOM_RIGHT
                            nx in clip.cropLeft..clip.cropRight && ny in clip.cropTop..clip.cropBottom -> CropDragHandle.MOVE_BOX
                            else -> CropDragHandle.NONE
                        }
                    },
                    onDragEnd = { activeHandle = CropDragHandle.NONE },
                    onDragCancel = { activeHandle = CropDragHandle.NONE }
                ) { change, dragAmount ->
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val dx = dragAmount.x / w
                    val dy = dragAmount.y / h

                    when (activeHandle) {
                        CropDragHandle.TRACK_RETICLE -> {
                            onUpdateTrackTarget(
                                (clip.trackTargetX + dx).coerceIn(0.12f, 0.88f),
                                (clip.trackTargetY + dy).coerceIn(0.12f, 0.88f)
                            )
                        }
                        CropDragHandle.TOP_LEFT -> onUpdateCropRect(clip.cropLeft + dx, clip.cropTop + dy, clip.cropRight, clip.cropBottom)
                        CropDragHandle.TOP_RIGHT -> onUpdateCropRect(clip.cropLeft, clip.cropTop + dy, clip.cropRight + dx, clip.cropBottom)
                        CropDragHandle.BOTTOM_LEFT -> onUpdateCropRect(clip.cropLeft + dx, clip.cropTop, clip.cropRight, clip.cropBottom + dy)
                        CropDragHandle.BOTTOM_RIGHT -> onUpdateCropRect(clip.cropLeft, clip.cropTop, clip.cropRight + dx, clip.cropBottom + dy)
                        CropDragHandle.MOVE_BOX -> {
                            val boxW = clip.cropRight - clip.cropLeft
                            val boxH = clip.cropBottom - clip.cropTop
                            val newL = (clip.cropLeft + dx).coerceIn(0f, 1f - boxW)
                            val newT = (clip.cropTop + dy).coerceIn(0f, 1f - boxH)
                            onUpdateCropRect(newL, newT, newL + boxW, newT + boxH)
                        }
                        CropDragHandle.NONE -> Unit
                    }
                }
            }
            .testTag("interactive_crop_track_overlay")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val l = activeRect[0] * w
            val t = activeRect[1] * h
            val r = activeRect[2] * w
            val b = activeRect[3] * h

            // Darkened exterior mask outside crop box
            val maskColor = Color.Black.copy(alpha = 0.56f)
            drawRect(maskColor, Offset(0f, 0f), Size(w, t))
            drawRect(maskColor, Offset(0f, b), Size(w, h - b))
            drawRect(maskColor, Offset(0f, t), Size(l, b - t))
            drawRect(maskColor, Offset(r, t), Size(w - r, b - t))

            // Crop interior rule-of-thirds grid
            val cw = r - l
            val ch = b - t
            val grid = Color.White.copy(alpha = 0.28f)
            drawLine(grid, Offset(l + cw / 3f, t), Offset(l + cw / 3f, b), 1.dp.toPx())
            drawLine(grid, Offset(l + 2f * cw / 3f, t), Offset(l + 2f * cw / 3f, b), 1.dp.toPx())
            drawLine(grid, Offset(l, t + ch / 3f), Offset(r, t + ch / 3f), 1.dp.toPx())
            drawLine(grid, Offset(l, t + 2f * ch / 3f), Offset(r, t + 2f * ch / 3f), 1.dp.toPx())

            // Amber crop frame border
            drawRect(
                color = CinemaAmber,
                topLeft = Offset(l, t),
                size = Size(cw, ch),
                style = Stroke(width = 2.dp.toPx())
            )

            // Corner L-brackets
            val arm = 16.dp.toPx()
            val stroke = 3.5.dp.toPx()
            // TL
            drawLine(CinemaAmber, Offset(l, t), Offset(l + arm, t), stroke)
            drawLine(CinemaAmber, Offset(l, t), Offset(l, t + arm), stroke)
            // TR
            drawLine(CinemaAmber, Offset(r, t), Offset(r - arm, t), stroke)
            drawLine(CinemaAmber, Offset(r, t), Offset(r, t + arm), stroke)
            // BL
            drawLine(CinemaAmber, Offset(l, b), Offset(l + arm, b), stroke)
            drawLine(CinemaAmber, Offset(l, b), Offset(l, b - arm), stroke)
            // BR
            drawLine(CinemaAmber, Offset(r, b), Offset(r - arm, b), stroke)
            drawLine(CinemaAmber, Offset(r, b), Offset(r, b - arm), stroke)

            // Object Motion Tracking Cyan Reticle + Motion Path
            if (clip.motionTrackEnabled) {
                if (clip.trackKeyframes.size >= 2) {
                    for (i in 1 until clip.trackKeyframes.size) {
                        val p0 = clip.trackKeyframes[i - 1]
                        val p1 = clip.trackKeyframes[i]
                        drawLine(
                            color = TrackCyan.copy(alpha = 0.55f),
                            start = Offset(p0.x * w, p0.y * h),
                            end = Offset(p1.x * w, p1.y * h),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
                val tx = trackPt.x * w
                val ty = trackPt.y * h
                val boxHalfW = (w * trackPt.boxWidth * 0.42f).coerceIn(18.dp.toPx(), 48.dp.toPx())
                val boxHalfH = (h * trackPt.boxHeight * 0.42f).coerceIn(18.dp.toPx(), 48.dp.toPx())
                drawRect(
                    color = TrackCyan,
                    topLeft = Offset(tx - boxHalfW, ty - boxHalfH),
                    size = Size(boxHalfW * 2f, boxHalfH * 2f),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(color = TrackCyan, radius = 4.dp.toPx(), center = Offset(tx, ty))
                drawLine(TrackCyan, Offset(tx - 10.dp.toPx(), ty), Offset(tx + 10.dp.toPx(), ty), 1.5.dp.toPx())
                drawLine(TrackCyan, Offset(tx, ty - 10.dp.toPx()), Offset(tx, ty + 10.dp.toPx()), 1.5.dp.toPx())
            }
        }
    }
}

@Composable
private fun TitleOverlayRenderer(
    overlay: TextOverlayItem,
    alpha: Float,
    modifier: Modifier = Modifier
) {
    val inkColor = Color(overlay.colorHex)
    val accentColor = Color(overlay.accentHex)

    BoxWithConstraints(
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        val alignment = when {
            overlay.verticalBias < 0.35f -> Alignment.TopCenter
            overlay.verticalBias > 0.65f -> Alignment.BottomCenter
            else -> Alignment.Center
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(alignment),
            contentAlignment = if (overlay.style == TitleStyle.LOWER_THIRD) Alignment.CenterStart else Alignment.Center
        ) {
            when (overlay.style) {
                TitleStyle.CINEMATIC -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = overlay.text.uppercase(),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                letterSpacing = 4.sp,
                                fontSize = (20f * overlay.fontScale).sp
                            ),
                            color = inkColor,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(2.dp)
                                .background(accentColor)
                        )
                        if (overlay.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = overlay.subtitle.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.5.sp),
                                color = inkColor.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                TitleStyle.LOWER_THIRD -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(StudioObsidian.copy(alpha = 0.72f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(30.dp)
                                .background(accentColor, RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = overlay.text,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (15f * overlay.fontScale).sp
                                ),
                                color = inkColor
                            )
                            if (overlay.subtitle.isNotBlank()) {
                                Text(
                                    text = overlay.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor
                                )
                            }
                        }
                    }
                }
                TitleStyle.BOLD_CENTER -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = overlay.text,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (24f * overlay.fontScale).sp
                            ),
                            color = inkColor,
                            textAlign = TextAlign.Center
                        )
                        if (overlay.subtitle.isNotBlank()) {
                            Text(
                                text = overlay.subtitle,
                                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.5.sp),
                                color = accentColor,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                TitleStyle.SUBTITLE -> {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = overlay.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = (14f * overlay.fontScale).sp
                            ),
                            color = inkColor,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                TitleStyle.MINIMAL_TOP -> {
                    Text(
                        text = overlay.text.uppercase(),
                        style = MaterialTheme.typography.labelLarge.copy(
                            letterSpacing = 3.sp,
                            fontSize = (12f * overlay.fontScale).sp
                        ),
                        color = inkColor.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center
                    )
                }
                TitleStyle.END_CREDITS -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f), Color.Transparent)
                                )
                            )
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            text = overlay.text.uppercase(),
                            style = MaterialTheme.typography.titleMedium.copy(
                                letterSpacing = 2.sp,
                                fontSize = (15f * overlay.fontScale).sp
                            ),
                            color = inkColor,
                            textAlign = TextAlign.Center
                        )
                        if (overlay.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = overlay.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SafeAreaGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val gridColor = Color.White.copy(alpha = 0.25f)
        val safeColor = CinemaAmber.copy(alpha = 0.35f)
        val w = size.width
        val h = size.height

        drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1f)
        drawLine(gridColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), strokeWidth = 1f)

        val mx = w * 0.08f
        val my = h * 0.08f
        drawRect(
            color = safeColor,
            topLeft = Offset(mx, my),
            size = Size(w - 2 * mx, h - 2 * my),
            style = Stroke(width = 1f)
        )
    }
}

@Composable
private fun EmptyMonitorPlaceholder(onAddMediaClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioGraphite)
            .clickable(onClick = onAddMediaClick)
            .padding(20.dp)
            .testTag("empty_monitor_add_media"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.AddPhotoAlternate,
            contentDescription = "Add media clips",
            tint = CinemaAmber,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Tap to Import Videos or Photos",
            style = MaterialTheme.typography.titleSmall,
            color = InkPrimary
        )
        Text(
            text = "Or add Studio Scenes below on the timeline",
            style = MaterialTheme.typography.bodySmall,
            color = InkMuted
        )
    }
}
