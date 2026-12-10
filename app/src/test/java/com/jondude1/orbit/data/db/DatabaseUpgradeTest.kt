package com.jondude1.orbit.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.jondude1.orbit.data.Season
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ideas saved by release 1 must open unchanged after the update. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DatabaseUpgradeTest {
    private val name = "upgrade-test.db"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), OrbitDatabase::class.java)

    @Test fun releaseOneDatabaseOpensWithEverythingKept() {
        helper.createDatabase(name, 1).apply {
            insert("thoughts", SQLiteDatabase.CONFLICT_FAIL, ContentValues().apply {
                put("id", 7L); put("text", "Shelf in the hall\nbig one"); put("kind", "BUILD"); put("spark", 3)
                put("status", "ORBITING"); put("next_step", "measure"); put("notes", "n"); put("tags_json", "[\"wood\"]")
                put("created_at", 1L); put("updated_at", 2L); put("surface_at", 3L); put("interval_days", 7)
                put("surfaced_count", 1); put("last_surfaced_at", 4L); put("spec", ""); put("repo_url", "")
                put("size", "PROJECT"); put("place", "Hall")
            })
            insert("parts", SQLiteDatabase.CONFLICT_FAIL, ContentValues().apply {
                put("id", "p1"); put("thought_id", 7L); put("position", 0); put("name", "Boards"); put("quantity", 3)
                put("cost_cents", 1299L); put("cost_date", 5L); put("owned", 0); put("store", "Lowe's")
            })
            insert("steps", SQLiteDatabase.CONFLICT_FAIL, ContentValues().apply {
                put("id", "s1"); put("thought_id", 7L); put("position", 0); put("text", "Cut"); put("done", 1)
            })
            insert("meta", SQLiteDatabase.CONFLICT_FAIL, ContentValues().apply { put("key", "legacy_json_import"); put("value", "done") })
            close()
        }

        // Opening with the current app runs the upgrade, and Room checks the result matches today's tables.
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), OrbitDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
        try {
            val t = runBlocking { db.dao().loadAll() }.single().toThought()
            assertEquals("Shelf in the hall\nbig one", t.text)
            assertEquals(listOf("wood"), t.tags)
            assertEquals("Hall", t.place)
            assertEquals(1299L, t.parts.single().costCents)
            assertFalse(t.parts.single().suggested)
            assertTrue(t.steps.single().done)
            // New fields start empty.
            assertEquals(Season.NONE, t.season)
            assertEquals(0, t.repeatDays)
            assertTrue(t.tools.isEmpty() && t.toPrint.isEmpty() && t.questions.isEmpty())
            assertEquals("", t.aiSource)
            assertEquals("done", runBlocking { db.dao().meta("legacy_json_import") })
        } finally {
            db.close()
        }
    }
}
