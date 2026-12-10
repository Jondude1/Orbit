package com.jondude1.orbit.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ThoughtEntity::class, PartEntity::class, StepEntity::class, MediaEntity::class, MetaEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // 1 -> 2: tools, things to print, open questions, AI source, rest note, season,
        // repeat interval and suggestion flags. Only adds columns with defaults.
        AutoMigration(from = 1, to = 2),
    ],
)
abstract class OrbitDatabase : RoomDatabase() {
    abstract fun dao(): OrbitDao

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
