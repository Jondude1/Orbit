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
    // ---- Added in database version 3 ----
    @ColumnInfo(defaultValue = "''") val uid: String = "",
    @ColumnInfo(name = "room_uid", defaultValue = "''") val roomUid: String = "",
    @ColumnInfo(defaultValue = "''") val system: String = "",
    @ColumnInfo(defaultValue = "''") val author: String = "",
    /** JSON object: field name to the time it was last set here. */
    @ColumnInfo(name = "field_times", defaultValue = "'{}'") val fieldTimes: String = "{}",
    /** Changed since the last sync. Everything from before sync starts out changed, so it gets sent once. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
    // ---- Added in database version 4 ----
    /** JSON array of the objects the idea places in rooms. */
    @ColumnInfo(name = "placements_json", defaultValue = "'[]'") val placementsJson: String = "[]",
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

@Entity(tableName = "rooms")
data class RoomEntity(
    @PrimaryKey val uid: String,
    val name: String,
    val floor: String,
    val notes: String,
    @ColumnInfo(name = "ha_area_id") val haAreaId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
    @ColumnInfo(name = "field_times") val fieldTimes: String,
    val dirty: Boolean,
    /** Added in version 4: the measured shape, as JSON ("" until measured). */
    @ColumnInfo(defaultValue = "''") val shape: String = "",
)

@Entity(tableName = "things", indices = [Index("room_uid")])
data class ThingEntity(
    @PrimaryKey val uid: String,
    val name: String,
    @ColumnInfo(name = "room_uid") val roomUid: String,
    val system: String,
    val model: String,
    val maker: String,
    val notes: String,
    @ColumnInfo(name = "ha_device_id") val haDeviceId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
    @ColumnInfo(name = "field_times") val fieldTimes: String,
    val dirty: Boolean,
    /** Added in version 4: where it stands in its room and how big it is, as JSON ("" when not placed). */
    @ColumnInfo(defaultValue = "''") val spot: String = "",
)

/** An idea deleted on this device, waiting to tell the others. */
@Entity(tableName = "tombstones")
data class TombstoneEntity(
    @PrimaryKey val uid: String,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
)

/** A quick note (database version 5). Removed notes keep their row with [deletedAt] so the removal syncs. */
@Entity(tableName = "notes", indices = [Index("topic_uid")])
data class NoteEntity(
    @PrimaryKey val uid: String,
    val text: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
    @ColumnInfo(name = "topic_uid") val topicUid: String,
    @ColumnInfo(name = "topic_pinned") val topicPinned: Boolean,
    /** JSON array of idea sync ids. */
    @ColumnInfo(name = "idea_uids") val ideaUids: String,
    /** JSON array of idea sync ids the person unlinked. */
    @ColumnInfo(name = "unlinked_uids") val unlinkedUids: String,
    /** JSON array of {text, done}. */
    val todos: String,
    val source: String,
    @ColumnInfo(name = "field_times") val fieldTimes: String,
    val dirty: Boolean,
)

/** A group of notes (database version 5). */
@Entity(tableName = "topics")
data class TopicEntity(
    @PrimaryKey val uid: String,
    val name: String,
    @ColumnInfo(name = "name_from") val nameFrom: String,
    val summary: String,
    @ColumnInfo(name = "summary_from") val summaryFrom: String,
    @ColumnInfo(name = "summary_at") val summaryAt: Long,
    @ColumnInfo(name = "idea_uid") val ideaUid: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
    @ColumnInfo(name = "field_times") val fieldTimes: String,
    val dirty: Boolean,
)
