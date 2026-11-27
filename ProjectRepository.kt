package com.example.data.local

import android.content.Context
import com.example.data.model.AspectRatioPreset
import com.example.data.model.AudioTrackItem
import com.example.data.model.ClipMediaType
import com.example.data.model.FilterPreset
import com.example.data.model.TextOverlayItem
import com.example.data.model.TimelineState
import com.example.data.model.TitleStyle
import com.example.data.model.TransitionType
import com.example.data.model.VideoClip
import com.example.media.BundledScenes
import com.example.media.StudioAudioGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

data class StudioProject(
    val id: String,
    val title: String,
    val aspectRatio: AspectRatioPreset,
    val coverUriString: String?,
    val coverDrawableKey: String?,
    val totalDurationMs: Long,
    val clipCount: Int,
    val timeline: TimelineState,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

class ProjectRepository(
    private val context: Context,
    private val dao: ProjectDao
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val projects: Flow<List<StudioProject>> = dao.observeAllProjects().map { list ->
        list.map { it.toDomain() }
    }

    fun observeProject(id: String): Flow<StudioProject?> =
        dao.observeProjectById(id).map { it?.toDomain() }

    suspend fun getProject(id: String): StudioProject? =
        dao.getProjectById(id)?.toDomain()

    suspend fun createEmptyProject(
        title: String = "Untitled Movie",
        aspectRatio: AspectRatioPreset = AspectRatioPreset.LANDSCAPE_16_9
    ): StudioProject {
        val now = System.currentTimeMillis()
        val timeline = TimelineState(aspectRatio = aspectRatio)
        val project = StudioProject(
            id = UUID.randomUUID().toString(),
            title = title,
            aspectRatio = aspectRatio,
            coverUriString = null,
            coverDrawableKey = null,
            totalDurationMs = 0L,
            clipCount = 0,
            timeline = timeline,
            createdAtMs = now,
            updatedAtMs = now
        )
        dao.upsertProject(project.toEntity())
        return project
    }

    suspend fun createSampleReelProject(): StudioProject = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val scoreFile = StudioAudioGenerator.ensureSoundtrackFile(
            context = context,
            preset = StudioAudioGenerator.SoundtrackPreset.ALPINE_HORIZON
        )
        val clips = listOf(
            VideoClip(
                mediaType = ClipMediaType.BUNDLED_IMAGE,
                drawableKey = BundledScenes.KEY_ALPINE,
                displayName = "Alpine Dawn",
                sourceDurationMs = 4500L,
                trimStartMs = 0L,
                trimEndMs = 4500L,
                filterPreset = FilterPreset.GOLDEN_HOUR,
                kenBurnsEnabled = true,
                transitionOut = TransitionType.CROSS_DISSOLVE,
                transitionDurationMs = 700L
            ),
            VideoClip(
                mediaType = ClipMediaType.BUNDLED_IMAGE,
                drawableKey = BundledScenes.KEY_TOKYO,
                displayName = "Shinjuku Rain",
                sourceDurationMs = 4500L,
                trimStartMs = 0L,
                trimEndMs = 4500L,
                filterPreset = FilterPreset.BLOCKBUSTER,
                kenBurnsEnabled = true,
                transitionOut = TransitionType.FADE_BLACK,
                transitionDurationMs = 700L
            ),
            VideoClip(
                mediaType = ClipMediaType.BUNDLED_IMAGE,
                drawableKey = BundledScenes.KEY_COAST,
                displayName = "Pacific Sunset",
                sourceDurationMs = 5000L,
                trimStartMs = 0L,
                trimEndMs = 5000L,
                filterPreset = FilterPreset.KODAK_WARM,
                kenBurnsEnabled = true,
                transitionOut = TransitionType.NONE
            )
        )
        val titles = listOf(
            TextOverlayItem(
                text = "HORIZONS",
                subtitle = "A CINECUT STUDIO REEL",
                style = TitleStyle.CINEMATIC,
                startTimeMs = 500L,
                durationMs = 3400L,
                verticalBias = 0.50f
            ),
            TextOverlayItem(
                text = "TOKYO AFTER DUSK",
                subtitle = "35MM ANAMORPHIC",
                style = TitleStyle.LOWER_THIRD,
                startTimeMs = 5000L,
                durationMs = 3400L,
                verticalBias = 0.78f
            ),
            TextOverlayItem(
                text = "END OF THE COAST",
                subtitle = "DIRECTED ON ANDROID",
                style = TitleStyle.BOLD_CENTER,
                startTimeMs = 9800L,
                durationMs = 3800L,
                verticalBias = 0.50f
            )
        )
        val audioTracks = listOf(
            AudioTrackItem(
                name = StudioAudioGenerator.SoundtrackPreset.ALPINE_HORIZON.title,
                uriString = scoreFile.toURI().toString(),
                startTimeMs = 0L,
                durationMs = 14000L,
                volume = 0.78f,
                waveformSeed = 108
            )
        )
        val timeline = TimelineState(
            clips = clips,
            textOverlays = titles,
            audioTracks = audioTracks,
            aspectRatio = AspectRatioPreset.LANDSCAPE_16_9
        )
        val project = StudioProject(
            id = UUID.randomUUID().toString(),
            title = "Horizons — Studio Reel",
            aspectRatio = timeline.aspectRatio,
            coverUriString = null,
            coverDrawableKey = BundledScenes.KEY_ALPINE,
            totalDurationMs = timeline.totalDurationMs,
            clipCount = clips.size,
            timeline = timeline,
            createdAtMs = now,
            updatedAtMs = now
        )
        dao.upsertProject(project.toEntity())
        project
    }

    suspend fun saveProject(project: StudioProject) {
        val firstClip = project.timeline.clips.firstOrNull()
        val updated = project.copy(
            aspectRatio = project.timeline.aspectRatio,
            coverUriString = firstClip?.uriString?.takeIf { it.isNotBlank() },
            coverDrawableKey = firstClip?.drawableKey,
            totalDurationMs = project.timeline.totalDurationMs,
            clipCount = project.timeline.clips.size,
            updatedAtMs = System.currentTimeMillis()
        )
        dao.upsertProject(updated.toEntity())
    }

    suspend fun renameProject(id: String, newTitle: String) {
        val current = getProject(id) ?: return
        val clean = newTitle.trim().ifEmpty { current.title }
        saveProject(current.copy(title = clean))
    }

    suspend fun duplicateProject(id: String): StudioProject? {
        val source = getProject(id) ?: return null
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            title = "${source.title} Copy",
            createdAtMs = now,
            updatedAtMs = now
        )
        dao.upsertProject(copy.toEntity())
        return copy
    }

    suspend fun deleteProject(id: String) {
        dao.deleteProjectById(id)
    }

    private fun ProjectEntity.toDomain(): StudioProject {
        val parsedTimeline = runCatching {
            json.decodeFromString<TimelineState>(timelineJson)
        }.getOrElse { TimelineState() }
        val ratio = AspectRatioPreset.entries.find { it.name == aspectRatioName }
            ?: parsedTimeline.aspectRatio
        return StudioProject(
            id = id,
            title = title,
            aspectRatio = ratio,
            coverUriString = coverUriString,
            coverDrawableKey = coverDrawableKey,
            totalDurationMs = totalDurationMs,
            clipCount = clipCount,
            timeline = parsedTimeline,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs
        )
    }

    private fun StudioProject.toEntity(): ProjectEntity {
        return ProjectEntity(
            id = id,
            title = title,
            aspectRatioName = aspectRatio.name,
            coverUriString = coverUriString,
            coverDrawableKey = coverDrawableKey,
            totalDurationMs = totalDurationMs,
            clipCount = clipCount,
            timelineJson = json.encodeToString(TimelineState.serializer(), timeline),
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs
        )
    }
}
