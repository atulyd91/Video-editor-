package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "video_projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val aspectRatioName: String,
    val coverUriString: String?,
    val coverDrawableKey: String?,
    val totalDurationMs: Long,
    val clipCount: Int,
    val timelineJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)
