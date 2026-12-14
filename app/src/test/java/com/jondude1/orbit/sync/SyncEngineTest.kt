package com.jondude1.orbit.sync

import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.builder.HttpError
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Media
import com.jondude1.orbit.data.NoteStore
import com.jondude1.orbit.data.PhotoStore
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.data.db.OrbitDatabase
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
import java.io.IOException

/**
 * A stand-in for the sync service on Nexus: the same rules as server/orbit_sync.py
 * (newest time wins per field, changes numbered so a device asks for what's new).
 */
private class FakeNexus : SyncLink {
    class Rec(val type: String, val uid: String, val fields: JSONObject, val times: MutableMap<String, Long>, var seq: Long)

    val records = LinkedHashMap<String, Rec>()
    val media = HashMap<String, ByteArray>()
    val events = mutableListOf<String>()
    var seq = 0L
    var you = JSONObject().put("name", "Jon").put("role", "owner")
    var lastSent = JSONArray()
    /** Types this Nexus doesn't know yet, as one from before notes would. */
    var refuse = setOf<String>()

    /** What another device would do: set some fields of a record at [time]. */
    fun edit(type: String, uid: String, time: Long, fields: JSONObject) {
        val key = "$type:$uid"
        val r = records.getOrPut(key) { Rec(type, uid, JSONObject(), mutableMapOf(), 0) }
        for (k in fields.keys()) {
            if (time >= (r.times[k] ?: 0L)) {
                r.fields.put(k, fields.get(k))
                r.times[k] = time
            }
        }
        r.seq = ++seq
    }

    override fun post(path: String, body: JSONObject): JSONObject {
        events += "post $path"
        if (path != "/orbit/sync") return JSONObject().put("rooms", 0).put("things", 0)
        val since = body.optLong("since")
        val accepted = JSONArray()
        val rejected = JSONArray()
        lastSent = body.getJSONArray("changes")
        for (i in 0 until lastSent.length()) {
            val c = lastSent.getJSONObject(i)
            if (c.getString("type") in refuse) {
                rejected.put(JSONObject().put("type", c.getString("type")).put("uid", c.getString("uid")).put("why", "not a record Orbit knows"))
                continue
            }
            val fields = c.getJSONObject("fields")
            val times = c.getJSONObject("times")
            val key = "${c.getString("type")}:${c.getString("uid")}"
            val r = records.getOrPut(key) { Rec(c.getString("type"), c.getString("uid"), JSONObject(), mutableMapOf(), 0) }
            var changed = false
            for (k in fields.keys()) {
                val t = times.optLong(k)
                if (t > (r.times[k] ?: -1L)) {
                    r.fields.put(k, fields.get(k))
                    r.times[k] = t
                    changed = true
                }
            }
            if (changed) r.seq = ++seq
            accepted.put(JSONObject().put("type", c.getString("type")).put("uid", c.getString("uid")))
        }
        val out = JSONArray()
        records.values.filter { it.seq > since }.sortedBy { it.seq }.forEach { r ->
            out.put(JSONObject().put("type", r.type).put("uid", r.uid).put("fields", JSONObject(r.fields.toString()))
                .put("times", JSONObject(r.times as Map<*, *>)))
        }
        return JSONObject().put("seq", seq).put("changes", out).put("accepted", accepted)
            .put("rejected", rejected).put("you", you)
    }

    override fun hasMedia(name: String): Boolean = name in media
    override fun putMedia(name: String, file: File) {
        events += "put $name"
        media[name] = file.readBytes()
    }
    override fun getMedia(name: String, into: File) {
        val bytes = media[name] ?: throw HttpError(404, "No such photo.")
        into.writeBytes(bytes)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SyncEngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: OrbitDatabase
    private val nexus = FakeNexus()

    @Before fun open() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Settings.init(ctx)
        Household.set("", "", save = false)
        PhotoStore.init(ctx)
        db = OrbitDatabase.inMemory(ctx)
        ThoughtStore.initWith(db.dao(), tmp.newFolder("files"))
        HouseStore.initWith(db.dao())
        NoteStore.initWith(db.dao())
        NoteStore.ideas = { emptyList() }
    }

    @After fun close() {
        runBlocking {
            ThoughtStore.flush()
            HouseStore.flush()
            NoteStore.flush()
        }
        Household.set("", "", save = false)
        db.close()
    }

    private fun sync() = runBlocking { SyncEngine.syncOnce(nexus) }

    private fun photo(name: String, bytes: ByteArray = byteArrayOf(1, 2, 3)): Media {
        val m = Media(fileName = name, createdAt = 1L)
        PhotoStore.file(m).apply { parentFile?.mkdirs(); writeBytes(bytes) }
        return m
    }

    @Test fun firstSyncSendsEverythingWithPhotosFirst() {
        val m = photo("shelf.jpg")
        val t = ThoughtStore.capture("Shelf in the hall", Kind.BUILD, photos = listOf(m))
        val r = HouseStore.addRoom("Hall")

        val result = sync()
        assertEquals(2, result.sent)
        assertEquals(listOf("put shelf.jpg", "post /orbit/sync"), nexus.events)
        assertEquals("Shelf in the hall", nexus.records["thought:${t.uid}"]!!.fields.getString("text"))
        assertEquals("Hall", nexus.records["room:${r.uid}"]!!.fields.getString("name"))
        assertFalse(ThoughtStore.get(t.id)!!.dirty)
        assertFalse(HouseStore.room(r.uid)!!.dirty)
        assertEquals(nexus.seq.toString(), runBlocking { db.dao().meta(SyncEngine.SEQ_KEY) })

        // Nothing new: nothing sent, and the photo isn't uploaded twice.
        nexus.events.clear()
        assertEquals(0, sync().sent)
        assertEquals(listOf("post /orbit/sync"), nexus.events)
    }

    @Test fun ideasRoomsAndPhotosFromAnotherDeviceArrive() {
        val other = Thought(id = 1, text = "Paint the hall\nsage green", kind = Kind.HOUSE, createdAt = 10, updatedAt = 10, surfaceAt = 0,
            photos = listOf(Media(fileName = "wall.jpg", createdAt = 10)), roomUid = "room-hall")
        nexus.edit("room", "room-hall", 10, JSONObject().put("name", "Hall").put("floor", "Ground"))
        nexus.edit("thought", "remote-1", 10, other.syncFields())
        nexus.media["wall.jpg"] = byteArrayOf(9, 9)

        val result = sync()
        assertEquals(2, result.received)
        assertEquals(1, result.photosReceived)
        val t = ThoughtStore.thoughts.value.single()
        assertEquals("remote-1", t.uid)
        assertEquals("Paint the hall\nsage green", t.text)
        assertEquals("room-hall", t.roomUid)
        assertFalse(t.dirty)
        assertEquals("Hall", HouseStore.room("room-hall")!!.name)
        assertTrue(PhotoStore.file(t.photos.single()).exists())
        // What came in isn't sent back.
        assertEquals(0, sync().sent)
    }

    @Test fun editsToDifferentFieldsOnTwoDevicesBothSurvive() {
        val t = ThoughtStore.capture("Fix the gate", Kind.FIX)
        sync()
        // The tablet adds notes later than anything here...
        nexus.edit("thought", t.uid, System.currentTimeMillis() + 60_000, JSONObject().put("notes", "Hinge is rusted"))
        // ...while the phone changes the wording.
        ThoughtStore.update(t.id) { it.copy(text = "Fix the side gate") }
        sync()
        val here = ThoughtStore.get(t.id)!!
        assertEquals("Fix the side gate", here.text)
        assertEquals("Hinge is rusted", here.notes)
        assertFalse(here.dirty)
        assertEquals("Fix the side gate", nexus.records["thought:${t.uid}"]!!.fields.getString("text"))
    }

    @Test fun removalsTravelBothWays() {
        val mine = ThoughtStore.capture("Old idea", Kind.HOUSE)
        val theirs = ThoughtStore.capture("Their idea", Kind.HOUSE)
        sync()

        ThoughtStore.delete(mine.id)
        sync()
        assertTrue(nexus.records["thought:${mine.uid}"]!!.fields.getLong("deleted") > 0)
        assertTrue(runBlocking { db.dao().tombstones() }.isEmpty())

        nexus.edit("thought", theirs.uid, System.currentTimeMillis() + 60_000, JSONObject().put("deleted", System.currentTimeMillis()))
        sync()
        assertNull(ThoughtStore.get(theirs.id))
        runBlocking { ThoughtStore.flush() }
        // Removed because another device said so: no removal of our own to send back.
        assertTrue(runBlocking { db.dao().tombstones() }.isEmpty())
        assertEquals(0, sync().sent)
    }

    @Test fun aGuestDeviceAddsHouseIdeasInHerName() {
        nexus.you = JSONObject().put("name", "Jenna").put("role", "guest")
        sync()
        assertTrue(Household.isGuest)
        val t = ThoughtStore.capture("New curtains", Kind.APP)
        assertEquals(Kind.HOUSE, t.kind)
        assertEquals("Jenna", t.author)
        sync()
        assertEquals("Jenna", nexus.records["thought:${t.uid}"]!!.fields.getString("author"))
    }

    @Test fun failuresAreSaidPlainly() {
        assertTrue(SyncEngine.plain(IOException("timeout")).startsWith("Couldn't reach Nexus"))
        assertTrue(SyncEngine.plain(HttpError(404, "Unknown address.")).contains("isn't set up there yet"))
        assertEquals("This device isn't on Orbit's list on Nexus yet.", SyncEngine.plain(HttpError(403, "This device isn't on Orbit's list on Nexus yet.")))
        assertTrue(SyncEngine.plain(HttpError(500, "boom")).contains("try again"))
    }

    @Test fun aFailedSyncKeepsEverythingWaiting() {
        val t = ThoughtStore.capture("Keep me", Kind.GEAR)
        val down = object : SyncLink by nexus {
            override fun post(path: String, body: JSONObject): JSONObject = throw IOException("no route")
        }
        runCatching { runBlocking { SyncEngine.syncOnce(down) } }
        assertTrue(ThoughtStore.get(t.id)!!.dirty)
        assertTrue(SyncEngine.status.value.error!!.startsWith("Couldn't reach Nexus"))
        sync()
        assertFalse(ThoughtStore.get(t.id)!!.dirty)
        assertNull(SyncEngine.status.value.error)
    }

    @Test fun notesAndTheirTopicsSync() {
        val made = NoteStore.capture("Garage shelf metal brackets\nGarage shelf wood", perLine = true)
        assertEquals(2, made.size)
        val topic = made.first().topicUid
        assertTrue(topic.isNotBlank())
        sync()
        assertEquals("Garage shelf metal brackets", nexus.records["note:${made[0].uid}"]!!.fields.getString("text"))
        assertTrue(nexus.records.containsKey("topic:$topic"))
        assertTrue(NoteStore.pendingNotes().isEmpty() && NoteStore.pendingTopics().isEmpty())

        // A note filed on the tablet into a topic made there arrives with its topic.
        val later = System.currentTimeMillis() + 60_000
        nexus.edit("topic", "auto-tab", later, JSONObject().put("name", "Solar").put("nameFrom", "YOU").put("deleted", 0))
        nexus.edit("note", "tab-1", later, JSONObject().put("text", "Solar panel quotes").put("createdAt", later)
            .put("topicUid", "auto-tab").put("topicPinned", true).put("deleted", 0))
        sync()
        val n = NoteStore.note("tab-1")!!
        assertEquals("auto-tab", n.topicUid)
        assertEquals("Solar", NoteStore.topic("auto-tab")!!.name)
        assertFalse(n.dirty)
    }

    @Test fun notesWaitWhenNexusDoesntKnowThemYet() {
        nexus.refuse = setOf("note", "topic")
        val made = NoteStore.capture("Call the roofer about the leak", perLine = true).single()
        val t = ThoughtStore.capture("Roof sensor", Kind.HOUSE)
        sync()
        // The idea went across; the note keeps waiting instead of being dropped.
        assertFalse(ThoughtStore.get(t.id)!!.dirty)
        assertTrue(NoteStore.note(made.uid)!!.dirty)
        // Once Nexus is updated, it goes.
        nexus.refuse = emptySet()
        sync()
        assertFalse(NoteStore.note(made.uid)!!.dirty)
        assertTrue(nexus.records.containsKey("note:${made.uid}"))
    }
}
