package com.jondude1.orbit.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "thoughts")
data class ThoughtEntity(
    @PrimaryKey val id: Long,
    val text: String,
    val kind: String,
    val spark: Int,
    val status: String,
    @ColumnInfo(name = "next_step") val nextStep: String,
    val notes: String,
    /** JSON array of strings. */
    @ColumnInfo(name = "tags_json") val tagsJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "surface_at") val surfaceAt: Long,
    @ColumnInfo(name = "interval_days") val intervalDays: Int,
    @ColumnInfo(name = "surfaced_count") val surfacedCount: Int,
    @ColumnInfo(name = "last_surfaced_at") val lastSurfacedAt: Long,
    val spec: String,
    @ColumnInfo(name = "repo_url") val repoUrl: String,
    val size: String,
    val place: String,
    // ---- Added in database version 2 ----
    @ColumnInfo(name = "tools_json", defaultValue = "'[]'") val toolsJson: String = "[]",
    @ColumnInfo(name = "print_json", defaultValue = "'[]'") val printJson: String = "[]",
    @ColumnInfo(name = "questions_json", defaultValue = "'[]'") val questionsJson: String = "[]",
    @ColumnInfo(name = "ai_source", defaultValue = "''") val aiSource: String = "",
    @ColumnInfo(name = "rest_note", defaultValue = "''") val restNote: String = "",
    @ColumnInfo(name = "rested_at", defaultValue = "0") val restedAt: Long = 0L,
    @ColumnInfo(defaultValue = "'NONE'") val season: String = "NONE",
    @ColumnInfo(name = "repeat_days", defaultValue = "0") val repeatDays: Int = 0,
    @ColumnInfo(name = "last_done_at", defaultValue = "0") val lastDoneAt: Long = 0L,
)

@Entity(
    tableName = "parts",
    foreignKeys = [ForeignKey(
        entity = ThoughtEntity::class,
        parentColumns = ["id"],
        childColumns = ["thought_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("thought_id")],
)
data class PartEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "thought_id") val thoughtId: Long,
    val position: Int,
    val name: String,
    val quantity: Int,
    @ColumnInfo(name = "cost_cents") val costCents: Long?,
    @ColumnInfo(name = "cost_date") val costDate: Long,
    val owned: Boolean,
    val store: String,
    @ColumnInfo(defaultValue = "0") val suggested: Boolean = false,
)

@Entity(
    tableName = "steps",
    foreignKeys = [ForeignKey(
        entity = ThoughtEntity::class,
        parentColumns = ["id"],
        childColumns = ["thought_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("thought_id")],
)
data class StepEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "thought_id") val thoughtId: Long,
    val position: Int,
    val text: String,
    val done: Boolean,
    @ColumnInfo(defaultValue = "0") val suggested: Boolean = false,
)

@Entity(
    tableName = "media",
    foreignKeys = [ForeignKey(
        entity = ThoughtEntity::class,
        parentColumns = ["id"],
        childColumns = ["thought_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("thought_id")],
)
data class MediaEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "thought_id") val thoughtId: Long,
    val position: Int,
    @ColumnInfo(name = "file_name") val fileName: String,
    val mime: String,
    val width: Int,
    val height: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Small key/value table for one-off bookkeeping such as "the old JSON file was imported". */
@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)
