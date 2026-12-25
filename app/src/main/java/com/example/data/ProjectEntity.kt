package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val updatedAt: Long,
    val totalDurationMs: Long,
    val coverUri: String?,
    val clipCount: Int,
    val projectJson: String
)
