package com.jondude1.orbit.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.data.Season
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.json.JSONObject
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ideas saved by release 1 must open unchanged after the update. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DatabaseUpgradeTest {
    private val name = "upgrade-test.db"

    /**
     * Builds a database exactly as release 1 left it, from the shape saved
     * in app/schemas (what Room's own test helper does on a device).
     */
    private fun createVersion(version: Int): SQLiteDatabase {
        val schema = File("schemas/${OrbitDatabase::class.java.name}/$version.json")
        val db = JSONObject(schema.readText()).getJSONObject("database")
        val file = ApplicationProvider.getApplicationContext<android.content.Context>().getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.delete()
        val sql = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = db.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            sql.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = e.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                sql.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = db.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) sql.execSQL(setup.getString(i))
        sql.version = version
        return sql
    }

    @Test fun releaseOneDatabaseOpensWithEverythingKept() {
        createVersion(1).apply {
            insert("thoughts", null, ContentValues().apply {
                put("id", 7L); put("text", "Shelf in the hall\nbig one"); put("kind", "BUILD"); put("spark", 3)
                put("status", "ORBITING"); put("next_step", "measure"); put("notes", "n"); put("tags_json", "[\"wood\"]")
                put("created_at", 1L); put("updated_at", 2L); put("surface_at", 3L); put("interval_days", 7)
                put("surfaced_count", 1); put("last_surfaced_at", 4L); put("spec", ""); put("repo_url", "")
                put("size", "PROJECT"); put("place", "Hall")
            })
            insert("parts", null, ContentValues().apply {
                put("id", "p1"); put("thought_id", 7L); put("position", 0); put("name", "Boards"); put("quantity", 3)
                put("cost_cents", 1299L); put("cost_date", 5L); put("owned", 0); put("store", "Lowe's")
            })
            insert("steps", null, ContentValues().apply {
                put("id", "s1"); put("thought_id", 7L); put("position", 0); put("text", "Cut"); put("done", 1)
            })
            insert("meta", null, ContentValues().apply { put("key", "legacy_json_import"); put("value", "done") })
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
            // Release 3 gives every idea its own sync id on the way up.
            assertTrue(t.uid.isNotBlank())
        } finally {
            db.close()
        }
    }

    @Test fun releaseTwoIdeasGetSyncIdsAndTheHouseTablesStartEmpty() {
        createVersion(2).apply {
            for (id in 1L..3L) {
                insert("thoughts", null, ContentValues().apply {
                    put("id", id); put("text", "Idea $id"); put("kind", "HOUSE"); put("spark", 1)
                    put("status", "INBOX"); put("next_step", ""); put("notes", ""); put("tags_json", "[]")
                    put("created_at", id); put("updated_at", id); put("surface_at", 0L); put("interval_days", 1)
                    put("surfaced_count", 0); put("last_surfaced_at", 0L); put("spec", ""); put("repo_url", "")
                    put("size", "SPARK"); put("place", "Kitchen"); put("tools_json", "[]"); put("print_json", "[]")
                    put("questions_json", "[]"); put("ai_source", ""); put("rest_note", ""); put("rested_at", 0L)
                    put("season", "NONE"); put("repeat_days", 0); put("last_done_at", 0L)
                })
            }
            close()
        }
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), OrbitDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
        try {
            val all = runBlocking { db.dao().loadAll() }.map { it.toThought() }
            assertEquals(3, all.size)
            assertEquals(3, all.map { it.uid }.toSet().size)
            assertTrue(all.all { it.uid.isNotBlank() && it.place == "Kitchen" && it.roomUid.isEmpty() })
            assertTrue(runBlocking { db.dao().rooms().isEmpty() && db.dao().things().isEmpty() && db.dao().tombstones().isEmpty() })
        } finally {
            db.close()
        }
    }

    @Test fun releaseThreeHouseOpensUnmeasuredWithNothingPlaced() {
        createVersion(3).apply {
            insert("thoughts", null, ContentValues().apply {
                put("id", 4L); put("text", "Sensor by the couch"); put("kind", "HOUSE"); put("spark", 1)
                put("status", "ORBITING"); put("next_step", ""); put("notes", ""); put("tags_json", "[]")
                put("created_at", 1L); put("updated_at", 2L); put("surface_at", 0L); put("interval_days", 1)
                put("surfaced_count", 0); put("last_surfaced_at", 0L); put("spec", ""); put("repo_url", "")
                put("size", "SPARK"); put("place", ""); put("uid", "t-4"); put("room_uid", "r-1")
            })
            insert("rooms", null, ContentValues().apply {
                put("uid", "r-1"); put("name", "Living room"); put("floor", "Main"); put("notes", ""); put("ha_area_id", "")
                put("created_at", 1L); put("updated_at", 1L); put("deleted_at", 0L); put("field_times", "{}"); put("dirty", 0)
            })
            insert("things", null, ContentValues().apply {
                put("uid", "th-1"); put("name", "Couch"); put("room_uid", "r-1"); put("system", ""); put("model", ""); put("maker", "")
                put("notes", ""); put("ha_device_id", ""); put("created_at", 1L); put("updated_at", 1L); put("deleted_at", 0L)
                put("field_times", "{}"); put("dirty", 0)
            })
            close()
        }
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), OrbitDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
        try {
            val thought = runBlocking { db.dao().loadAll() }.single().toThought()
            assertEquals("r-1", thought.roomUid)
            assertTrue(thought.placements.isEmpty())
            val room = runBlocking { db.dao().rooms() }.single().toRoom()
            assertEquals("Living room", room.name)
            assertFalse(room.measured)
            val thing = runBlocking { db.dao().things() }.single().toThing()
            assertEquals(null, thing.spot)
        } finally {
            db.close()
        }
    }

    @Test fun releaseFourOpensWithNotesEmptyAndEverythingElseKept() {
        createVersion(4).apply {
            insert("thoughts", null, ContentValues().apply {
                put("id", 9L); put("text", "Zigbee garage opener"); put("kind", "HOUSE"); put("spark", 2)
                put("status", "ORBITING"); put("next_step", ""); put("notes", ""); put("tags_json", "[]")
                put("created_at", 1L); put("updated_at", 2L); put("surface_at", 0L); put("interval_days", 1)
                put("surfaced_count", 0); put("last_surfaced_at", 0L); put("spec", ""); put("repo_url", "")
                put("size", "SPARK"); put("place", ""); put("uid", "t-9")
            })
            close()
        }
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), OrbitDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Zigbee garage opener", runBlocking { db.dao().loadAll() }.single().toThought().text)
            assertTrue(runBlocking { db.dao().notes().isEmpty() && db.dao().topics().isEmpty() })
        } finally {
            db.close()
        }
    }
}
