package com.jondude1.orbit.data

import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.data.db.OrbitDatabase
import com.jondude1.orbit.notes.NameFrom
import com.jondude1.orbit.notes.NoteTodo
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NoteStoreTest {
    private lateinit var db: OrbitDatabase

    @Before fun open() {
        db = OrbitDatabase.inMemory(ApplicationProvider.getApplicationContext())
        NoteStore.initWith(db.dao())
        NoteStore.ideas = { emptyList() }
    }

    @After fun close() {
        runBlocking { NoteStore.flush() }
        db.close()
    }

    private fun reopen() {
        runBlocking { NoteStore.flush() }
        NoteStore.initWith(db.dao())
    }

    @Test fun manyThoughtsAtOnceBecomeManyNotesFiledTogether() {
        val made = NoteStore.capture(
            "Garage shelf metal brackets\nI need to call mom on Sunday\nGarage shelf wood",
            perLine = true, now = 100,
        )
        assertEquals(3, made.size)
        assertEquals(listOf("Garage shelf metal brackets", "I need to call mom on Sunday", "Garage shelf wood"), made.map { it.text })
        // The two about the shelf share a topic; the call is a to-do and stays unsorted.
        val shelf = made[0].topicUid
        assertTrue(shelf.isNotBlank())
        assertEquals(shelf, made[2].topicUid)
        assertEquals("", made[1].topicUid)
        assertEquals(listOf(NoteTodo("Call mom on Sunday")), made[1].todos)
        assertTrue(made.all { it.dirty })

        reopen()
        assertEquals(3, NoteStore.live().size)
        assertEquals(shelf, NoteStore.liveTopics().single().uid)
    }

    @Test fun oneNoteWhenLinesStayTogether() {
        val made = NoteStore.capture("Shelf plan\nuse 2x4s", perLine = false, now = 100)
        assertEquals("Shelf plan\nuse 2x4s", made.single().text)
        assertTrue(NoteStore.capture("   \n  ", perLine = true).isEmpty())
    }

    @Test fun editingKeepsTicksOnToDosStillThere() {
        val n = NoteStore.capture("[ ] buy brackets", perLine = false, now = 100).single()
        NoteStore.setTodo(n.uid, "Buy brackets", true, now = 200)
        NoteStore.edit(n.uid, "[ ] buy brackets\n[ ] order wood", now = 300)
        assertEquals(
            listOf(NoteTodo("Buy brackets", done = true), NoteTodo("Order wood")),
            NoteStore.note(n.uid)!!.todos,
        )
    }

    @Test fun whereThePersonFilesANoteSticks() {
        val made = NoteStore.capture("Garage shelf metal brackets\nGarage shelf wood", perLine = true, now = 100)
        val solar = NoteStore.newTopic("Solar", now = 150)
        NoteStore.moveTo(made[1].uid, solar.uid, now = 200)
        NoteStore.organize(now = 300)
        val moved = NoteStore.note(made[1].uid)!!
        assertEquals(solar.uid, moved.topicUid)
        assertTrue(moved.topicPinned)
        // Handing it back lets Orbit file it again.
        NoteStore.letOrbitSort(made[1].uid, now = 400)
        assertEquals(made[0].topicUid, NoteStore.note(made[1].uid)!!.topicUid)
    }

    @Test fun removingATopicKeepsItsNotes() {
        val made = NoteStore.capture("Garage shelf metal brackets\nGarage shelf wood", perLine = true, now = 100)
        val topic = made[0].topicUid
        NoteStore.removeTopic(topic, now = 200)
        assertNull(NoteStore.topic(topic))
        val notes = NoteStore.live()
        assertEquals(2, notes.size)
        assertTrue(notes.all { it.topicUid == "" && it.topicPinned })
        // And Orbit doesn't make the same topic again.
        NoteStore.organize(now = 300)
        assertTrue(NoteStore.liveTopics().isEmpty())
    }

    @Test fun mergingMovesEveryNoteAcross() {
        val made = NoteStore.capture("Garage shelf metal brackets\nGarage shelf wood", perLine = true, now = 100)
        val from = made[0].topicUid
        val into = NoteStore.newTopic("Garage", now = 150)
        NoteStore.mergeTopic(from, into.uid, now = 200)
        assertNull(NoteStore.topic(from))
        assertTrue(NoteStore.live().all { it.topicUid == into.uid })
    }

    @Test fun renamingMakesTheNameYours() {
        val made = NoteStore.capture("Garage shelf metal brackets\nGarage shelf wood", perLine = true, now = 100)
        NoteStore.renameTopic(made[0].topicUid, " Garage build ", now = 200)
        val t = NoteStore.topic(made[0].topicUid)!!
        assertEquals("Garage build", t.name)
        assertEquals(NameFrom.YOU, t.nameFrom)
    }

    @Test fun deleteAndUndo() {
        val n = NoteStore.capture("Paint the hall", perLine = true, now = 100).single()
        NoteStore.delete(n.uid, now = 200)
        assertNull(NoteStore.note(n.uid))
        assertEquals(200L, NoteStore.notes.value.single().deletedAt)
        NoteStore.restore(n.uid, now = 300)
        assertEquals("Paint the hall", NoteStore.note(n.uid)!!.text)
    }

    @Test fun ideasAboutTheSameThingAreLinkedUntilUnlinked() {
        NoteStore.ideas = { listOf(com.jondude1.orbit.notes.IdeaRef("i1", "Smart garage door opener with Zigbee")) }
        val n = NoteStore.capture("Zigbee relay for the garage door opener", perLine = true, now = 100).single()
        assertEquals(listOf("i1"), n.ideaUids)
        NoteStore.unlink(n.uid, "i1", now = 200)
        NoteStore.organize(now = 300)
        assertTrue(NoteStore.note(n.uid)!!.ideaUids.isEmpty())
    }

    @Test fun onlyWhatWasntEditedSinceStopsWaiting() {
        val n = NoteStore.capture("Paint the hall", perLine = true, now = 100).single()
        val sent = NoteStore.note(n.uid)!!.fieldTimes
        NoteStore.edit(n.uid, "Paint the hall sage green", now = 200)
        NoteStore.markSent(mapOf(n.uid to sent), emptyMap())
        assertTrue(NoteStore.note(n.uid)!!.dirty)
        NoteStore.markSent(mapOf(n.uid to NoteStore.note(n.uid)!!.fieldTimes), emptyMap())
        assertFalse(NoteStore.note(n.uid)!!.dirty)
    }

    @Test fun remoteEditsMergeFieldByField() {
        val n = NoteStore.capture("Paint the hall", perLine = true, now = 100).single()
        NoteStore.edit(n.uid, "Paint the hall white", now = 300)
        // The tablet reworded it at 250 (older than the edit here) and filed it at 350 (newer).
        NoteStore.applyRemoteNotes(listOf(ThoughtStore.Incoming(
            n.uid,
            JSONObject().put("text", "Paint the hall sage green").put("topicPinned", true),
            mapOf("text" to 250L, "topicPinned" to 350L),
        )))
        val merged = NoteStore.note(n.uid)!!
        assertEquals("Paint the hall white", merged.text)
        assertTrue(merged.topicPinned)
        assertTrue(merged.dirty)
    }

    @Test fun backupsBringNotesBack() {
        NoteStore.capture("Garage shelf metal brackets\nGarage shelf wood", perLine = true, now = 100)
        val backup = NoteStore.exportTo(JSONObject())
        val other = OrbitDatabase.inMemory(ApplicationProvider.getApplicationContext())
        try {
            NoteStore.initWith(other.dao())
            assertEquals(2, NoteStore.importFrom(JSONObject(backup.toString()), now = 500))
            assertEquals(2, NoteStore.live().size)
            assertEquals(1, NoteStore.liveTopics().size)
            // Bringing the same backup in twice adds nothing.
            assertEquals(0, NoteStore.importFrom(JSONObject(backup.toString()), now = 600))
            runBlocking { NoteStore.flush() }
        } finally {
            other.close()
            NoteStore.initWith(db.dao())
        }
    }
}
