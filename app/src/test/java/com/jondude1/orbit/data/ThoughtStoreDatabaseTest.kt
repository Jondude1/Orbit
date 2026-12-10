package com.jondude1.orbit.data

import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.data.db.OrbitDatabase
import com.jondude1.orbit.data.db.toThought
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ThoughtStoreDatabaseTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: OrbitDatabase
    private lateinit var dir: File

    @Before fun open() {
        db = OrbitDatabase.inMemory(ApplicationProvider.getApplicationContext())
        dir = tmp.newFolder("files")
    }

    @After fun close() {
        runBlocking { ThoughtStore.flush() }
        db.close()
    }

    /** Exactly the shape the JSON-file version of Orbit wrote. */
    private fun legacyThought(id: Long, text: String, kind: String = "THOUGHT", updatedAt: Long = 2000L) = JSONObject()
        .put("id", id).put("text", text).put("kind", kind).put("spark", 2).put("status", "ORBITING")
        .put("nextStep", "next").put("notes", "notes for $id").put("tags", JSONArray().put("a").put("b"))
        .put("createdAt", id).put("updatedAt", updatedAt).put("surfaceAt", 3000L).put("intervalDays", 3)
        .put("surfacedCount", 1).put("lastSurfacedAt", 1500L).put("spec", "").put("repoUrl", "")

    private fun writeLegacy(vararg items: JSONObject) {
        File(dir, ThoughtStore.LEGACY_FILE).writeText(JSONArray().apply { items.forEach { put(it) } }.toString())
    }

    private fun stored() = runBlocking { db.dao().loadAll().map { it.toThought() } }

    @Test fun importsEveryOldThoughtUnchanged() {
        val items = (1L..250L).map { legacyThought(it, "Idea $it\nwith more words", if (it % 2 == 0L) "APP" else "LEARN") }
        writeLegacy(*items.toTypedArray())
        val expected = ThoughtStore.parse(File(dir, ThoughtStore.LEGACY_FILE).readText()).sortedBy { it.id }

        assertEquals(ThoughtStore.LegacyResult.IMPORTED, ThoughtStore.initWith(db.dao(), dir))

        // Same ideas, each now with its own sync id and waiting for its first sync.
        fun withoutSync(list: List<Thought>) = list.map { it.copy(uid = "", fieldTimes = emptyMap(), dirty = false) }
        val loaded = ThoughtStore.thoughts.value.sortedBy { it.id }
        assertEquals(expected, withoutSync(loaded))
        assertEquals(loaded, stored().sortedBy { it.id })
        assertEquals(250, loaded.map { it.uid }.toSet().size)
        assertTrue(loaded.all { it.uid.isNotBlank() && it.dirty })
        // The old file is kept, renamed, never deleted.
        assertFalse(File(dir, ThoughtStore.LEGACY_FILE).exists())
        assertTrue(File(dir, ThoughtStore.LEGACY_KEPT).exists())
    }

    @Test fun importHappensOnlyOnce() {
        writeLegacy(legacyThought(1, "One"))
        ThoughtStore.initWith(db.dao(), dir)
        // Even if an old file shows up again, it isn't imported a second time.
        writeLegacy(legacyThought(2, "Two"))
        assertEquals(ThoughtStore.LegacyResult.ALREADY_DONE, ThoughtStore.initWith(db.dao(), dir))
        assertEquals(listOf(1L), stored().map { it.id })
    }

    @Test fun duplicateIdsKeepTheNewestEdit() {
        writeLegacy(legacyThought(5, "Old words", updatedAt = 10), legacyThought(5, "New words", updatedAt = 20))
        ThoughtStore.initWith(db.dao(), dir)
        assertEquals("New words", stored().single().text)
    }

    @Test fun anUnreadableFileIsKeptNotLost() {
        File(dir, ThoughtStore.LEGACY_FILE).writeText("{ this is not json")
        assertEquals(ThoughtStore.LegacyResult.UNREADABLE, ThoughtStore.initWith(db.dao(), dir))
        assertTrue(File(dir, ThoughtStore.LEGACY_FILE).exists())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("thoughts-unreadable-") })
        assertTrue(ThoughtStore.thoughts.value.isEmpty())
    }

    @Test fun freshInstallStartsEmpty() {
        assertEquals(ThoughtStore.LegacyResult.NONE, ThoughtStore.initWith(db.dao(), dir))
        assertTrue(ThoughtStore.thoughts.value.isEmpty())
    }

    @Test fun editsReachTheDatabase() = runBlocking {
        ThoughtStore.initWith(db.dao(), dir)
        val t = ThoughtStore.capture("Pegboard over the bench", Kind.BUILD, 2)
        ThoughtStore.update(t.id) {
            it.copy(
                place = "Garage",
                size = Size.PROJECT,
                parts = listOf(Part(name = "Pegboard", quantity = 2, costCents = 2499), Part(name = "Hooks", owned = true)),
                steps = listOf(Step(text = "Find studs"), Step(text = "Mount furring strips", done = true)),
                photos = listOf(Media(fileName = "wall.jpg", createdAt = 1)),
            )
        }
        ThoughtStore.flush()
        val saved = stored().single()
        assertEquals(ThoughtStore.get(t.id), saved)
        assertEquals(listOf("Pegboard", "Hooks"), saved.parts.map { it.name })
        assertEquals(4998L, saved.toBuyCents)

        // Reordering and removing children is saved too.
        ThoughtStore.update(t.id) { it.copy(steps = it.steps.reversed().drop(1), parts = it.parts.take(1)) }
        ThoughtStore.flush()
        assertEquals(ThoughtStore.get(t.id), stored().single())

        // A fresh start reads back the same list.
        ThoughtStore.initWith(db.dao(), dir)
        assertEquals(saved.id, ThoughtStore.thoughts.value.single().id)
        assertEquals("Find studs", ThoughtStore.thoughts.value.single().steps.single().text)
    }

    @Test fun deletingRemovesTheThoughtAndItsChildren() = runBlocking {
        ThoughtStore.initWith(db.dao(), dir)
        val t = ThoughtStore.capture("Fix the drip", Kind.FIX)
        ThoughtStore.update(t.id) { it.copy(parts = listOf(Part(name = "Washer")), steps = listOf(Step(text = "Shut off water"))) }
        ThoughtStore.flush()
        ThoughtStore.delete(t.id)
        ThoughtStore.flush()
        assertTrue(stored().isEmpty())
        assertTrue(db.dao().parts().isEmpty())
        assertTrue(db.dao().steps().isEmpty())
        assertNull(ThoughtStore.get(t.id))
    }

    @Test fun importingABackupMergesNewerEdits() = runBlocking {
        ThoughtStore.initWith(db.dao(), dir)
        val t = ThoughtStore.capture("Keep me")
        ThoughtStore.flush()
        val backup = JSONObject().put("thoughts", JSONArray()
            .put(legacyThought(t.id, "Edited elsewhere", updatedAt = t.updatedAt + 1000))
            .put(legacyThought(7, "From the backup"))).toString()
        assertEquals(2, ThoughtStore.importJson(backup))
        ThoughtStore.flush()
        assertEquals(setOf("Edited elsewhere", "From the backup"), stored().map { it.text }.toSet())
    }

    @Test fun reviewRulesStillHold() {
        ThoughtStore.initWith(db.dao(), dir)
        val now = System.currentTimeMillis()
        val a = ThoughtStore.capture("low spark", spark = 1)
        val b = ThoughtStore.capture("high spark", spark = 3)
        ThoughtStore.update(a.id) { it.copy(surfaceAt = now - 1000) }
        ThoughtStore.update(b.id) { it.copy(surfaceAt = now - 1000) }
        assertEquals(listOf(b.id, a.id), ThoughtStore.due(now).map { it.id })

        ThoughtStore.notNow(a.id)
        assertEquals(3, ThoughtStore.get(a.id)!!.intervalDays)
        assertEquals(Status.ORBITING, ThoughtStore.get(a.id)!!.status)
        assertFalse(ThoughtStore.due().any { it.id == a.id })

        ThoughtStore.done(b.id)
        assertFalse(ThoughtStore.get(b.id)!!.isOpen)
    }
}
