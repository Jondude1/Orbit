package com.jondude1.orbit.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Dao
abstract class OrbitDao {
    @Query("SELECT * FROM thoughts")
    abstract suspend fun thoughts(): List<ThoughtEntity>

    @Query("SELECT * FROM parts ORDER BY thought_id, position")
    abstract suspend fun parts(): List<PartEntity>

    @Query("SELECT * FROM steps ORDER BY thought_id, position")
    abstract suspend fun steps(): List<StepEntity>

    @Query("SELECT * FROM media ORDER BY thought_id, position")
    abstract suspend fun media(): List<MediaEntity>

    @Query("SELECT COUNT(*) FROM thoughts")
    abstract suspend fun thoughtCount(): Int

    @Query("SELECT file_name FROM media")
    abstract suspend fun mediaFileNames(): List<String>

    // Upsert updates in place, so a thought's parts, steps and photos are not
    // cascade-deleted the way a REPLACE would delete and re-insert the row.
    @Upsert
    abstract suspend fun upsertThoughts(rows: List<ThoughtEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertParts(rows: List<PartEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertSteps(rows: List<StepEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertMedia(rows: List<MediaEntity>)

    @Query("DELETE FROM parts WHERE thought_id IN (:ids)")
    abstract suspend fun deletePartsOf(ids: List<Long>)

    @Query("DELETE FROM steps WHERE thought_id IN (:ids)")
    abstract suspend fun deleteStepsOf(ids: List<Long>)

    @Query("DELETE FROM media WHERE thought_id IN (:ids)")
    abstract suspend fun deleteMediaOf(ids: List<Long>)

    @Query("DELETE FROM thoughts WHERE id IN (:ids)")
    abstract suspend fun deleteThoughtRows(ids: List<Long>)

    @Query("SELECT * FROM rooms")
    abstract suspend fun rooms(): List<RoomEntity>

    @Query("SELECT * FROM things")
    abstract suspend fun things(): List<ThingEntity>

    @Upsert
    abstract suspend fun upsertRooms(rows: List<RoomEntity>)

    @Upsert
    abstract suspend fun upsertThings(rows: List<ThingEntity>)

    @Query("SELECT * FROM notes")
    abstract suspend fun notes(): List<NoteEntity>

    @Query("SELECT * FROM topics")
    abstract suspend fun topics(): List<TopicEntity>

    @Upsert
    abstract suspend fun upsertNotes(rows: List<NoteEntity>)

    @Upsert
    abstract suspend fun upsertTopics(rows: List<TopicEntity>)

    /** Notes and topics changed together (a note moved into a new topic) land together. */
    @Transaction
    open suspend fun saveNotes(notes: List<NoteEntity>, topics: List<TopicEntity>) {
        if (topics.isNotEmpty()) upsertTopics(topics)
        if (notes.isNotEmpty()) upsertNotes(notes)
    }

    @Query("SELECT * FROM tombstones")
    abstract suspend fun tombstones(): List<TombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putTombstones(rows: List<TombstoneEntity>)

    @Query("DELETE FROM tombstones WHERE uid IN (:uids)")
    abstract suspend fun clearTombstones(uids: List<String>)

    @Query("SELECT value FROM meta WHERE `key` = :key")
    abstract suspend fun meta(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putMeta(row: MetaEntity)

    /** Writes whole thoughts (row plus parts, steps and photos) and removes deleted ones, atomically. */
    @Transaction
    open suspend fun save(changed: List<StoredThought>, deletedIds: List<Long>) {
        for (ids in deletedIds.chunked(CHUNK)) {
            deletePartsOf(ids)
            deleteStepsOf(ids)
            deleteMediaOf(ids)
            deleteThoughtRows(ids)
        }
        if (changed.isEmpty()) return
        upsertThoughts(changed.map { it.thought })
        for (ids in changed.map { it.thought.id }.chunked(CHUNK)) {
            deletePartsOf(ids)
            deleteStepsOf(ids)
            deleteMediaOf(ids)
        }
        insertParts(changed.flatMap { it.parts })
        insertSteps(changed.flatMap { it.steps })
        insertMedia(changed.flatMap { it.media })
    }

    /** Imports the old JSON file's thoughts and marks the import done in one transaction. */
    @Transaction
    open suspend fun importLegacy(all: List<StoredThought>, markerKey: String, markerValue: String) {
        save(all, emptyList())
        putMeta(MetaEntity(markerKey, markerValue))
    }

    @Transaction
    open suspend fun loadAll(): List<StoredThought> {
        val parts = parts().groupBy { it.thoughtId }
        val steps = steps().groupBy { it.thoughtId }
        val media = media().groupBy { it.thoughtId }
        return thoughts().map { t ->
            StoredThought(t, parts[t.id].orEmpty(), steps[t.id].orEmpty(), media[t.id].orEmpty())
        }
    }

    private companion object {
        // SQLite caps bound parameters; stay well under it.
        const val CHUNK = 500
    }
}

/** A thought row with everything that hangs off it. */
data class StoredThought(
    val thought: ThoughtEntity,
    val parts: List<PartEntity> = emptyList(),
    val steps: List<StepEntity> = emptyList(),
    val media: List<MediaEntity> = emptyList(),
)
