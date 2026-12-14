package com.jondude1.orbit.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ThoughtEntity::class, PartEntity::class, StepEntity::class, MediaEntity::class, MetaEntity::class,
        RoomEntity::class, ThingEntity::class, TombstoneEntity::class,
        NoteEntity::class, TopicEntity::class,
    ],
    version = 5,
    exportSchema = true,
    autoMigrations = [
        // 1 -> 2: tools, things to print, open questions, AI source, rest note, season,
        // repeat interval and suggestion flags. Only adds columns with defaults.
        AutoMigration(from = 1, to = 2),
        // 2 -> 3: rooms, things, delete markers, and each idea's sync id, room, system and
        // author. Every existing idea gets its own sync id and is sent on the first sync.
        AutoMigration(from = 2, to = 3, spec = OrbitDatabase.GiveIdeasSyncIds::class),
        // 3 -> 4: room shapes, where things stand, and objects ideas place in rooms.
        // Only adds columns with defaults.
        AutoMigration(from = 3, to = 4),
        // 4 -> 5: notes and the topics they're filed under. Only adds tables.
        AutoMigration(from = 4, to = 5),
    ],
)
abstract class OrbitDatabase : RoomDatabase() {
    abstract fun dao(): OrbitDao

    class GiveIdeasSyncIds : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE thoughts SET uid = lower(hex(randomblob(16))) WHERE uid = ''")
        }
    }

    companion object {
        const val NAME = "orbit.db"

        fun open(context: Context): OrbitDatabase =
            Room.databaseBuilder(context.applicationContext, OrbitDatabase::class.java, NAME)
                // Never wipe someone's ideas: a missing migration must fail loudly in testing,
                // not silently drop the database on their device.
                .build()

        fun inMemory(context: Context): OrbitDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, OrbitDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
