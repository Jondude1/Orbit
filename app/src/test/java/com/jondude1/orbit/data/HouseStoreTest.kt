package com.jondude1.orbit.data

import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.data.db.OrbitDatabase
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
class HouseStoreTest {
    private lateinit var db: OrbitDatabase

    @Before fun open() {
        db = OrbitDatabase.inMemory(ApplicationProvider.getApplicationContext())
        HouseStore.initWith(db.dao())
    }

    @After fun close() {
        runBlocking { HouseStore.flush() }
        db.close()
    }

    private fun reopen() {
        runBlocking { HouseStore.flush() }
        HouseStore.initWith(db.dao())
    }

    @Test fun roomsAndThingsAreSavedAndComeBack() {
        val r = HouseStore.addRoom(" Living room ", "Ground", now = 100)
        val t = HouseStore.addThing("TV", r.uid, HouseSystem.SMART_HOME.name, now = 100)
        HouseStore.updateThing(t.uid, now = 200) { it.copy(maker = "LG", model = "C3") }
        reopen()
        val room = HouseStore.liveRooms().single()
        assertEquals("Living room", room.name)
        assertEquals("Ground", room.floor)
        val thing = HouseStore.liveThings().single()
        assertEquals(r.uid, thing.roomUid)
        assertEquals("LG", thing.maker)
        assertTrue(room.dirty && thing.dirty)
        // Only the fields that changed get the later time.
        assertEquals(200L, thing.fieldTimes["maker"])
        assertEquals(100L, thing.fieldTimes["name"])
    }

    @Test fun anEditThatChangesNothingIsNotAnEdit() {
        val r = HouseStore.addRoom("Hall", now = 100)
        HouseStore.markSent(mapOf(r.uid to r.fieldTimes), emptyMap())
        HouseStore.updateRoom(r.uid, now = 500) { it.copy(name = "Hall") }
        assertFalse(HouseStore.room(r.uid)!!.dirty)
    }

    @Test fun removingARoomKeepsItsThingsAndTellsTheOthers() {
        val r = HouseStore.addRoom("Den", now = 100)
        val t = HouseStore.addThing("Lamp", r.uid, now = 100)
        HouseStore.deleteRoom(r.uid, now = 300)
        assertNull(HouseStore.room(r.uid))
        assertTrue(HouseStore.liveRooms().isEmpty())
        // Still in the table, marked removed, so the removal syncs.
        val gone = HouseStore.allRooms.value.single()
        assertEquals(300L, gone.deletedAt)
        assertTrue(gone.dirty)
        val lamp = HouseStore.liveThings().single { it.uid == t.uid }
        assertEquals("", lamp.roomUid)
    }

    @Test fun remoteRoomsMergeFieldByField() {
        val r = HouseStore.addRoom("Kitchen", now = 100)
        HouseStore.updateRoom(r.uid, now = 300) { it.copy(notes = "Blue tiles") }
        // Another device renamed it at 200 and changed the notes at 250: the name is newer there, the notes newer here.
        HouseStore.applyRemoteRooms(listOf(ThoughtStore.Incoming(
            r.uid,
            JSONObject().put("name", "Kitchen and diner").put("notes", "Old notes").put("floor", ""),
            mapOf("name" to 200L, "notes" to 250L, "floor" to 100L),
        )))
        val merged = HouseStore.room(r.uid)!!
        assertEquals("Kitchen and diner", merged.name)
        assertEquals("Blue tiles", merged.notes)
        // Still waiting to send the notes.
        assertTrue(merged.dirty)
    }

    @Test fun aRoomFromAnotherDeviceArrivesClean() {
        HouseStore.applyRemoteRooms(listOf(ThoughtStore.Incoming(
            "ha-area-living_room",
            JSONObject().put("name", "Living Room").put("floor", "Ground").put("haAreaId", "living_room"),
            mapOf("name" to 5L, "floor" to 5L, "haAreaId" to 5L),
        )))
        val r = HouseStore.room("ha-area-living_room")!!
        assertTrue(r.fromHomeAssistant)
        assertFalse(r.dirty)
        reopen()
        assertEquals("Living Room", HouseStore.room("ha-area-living_room")!!.name)
    }

    @Test fun aRemovalFromAnotherDeviceHidesTheRoom() {
        val r = HouseStore.addRoom("Attic", now = 100)
        HouseStore.applyRemoteRooms(listOf(ThoughtStore.Incoming(r.uid, JSONObject().put("deleted", 400L), mapOf("deleted" to 400L))))
        assertNull(HouseStore.room(r.uid))
    }
}
