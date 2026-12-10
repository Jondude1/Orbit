package com.jondude1.orbit.data

import android.util.Log
import com.jondude1.orbit.data.db.OrbitDao
import com.jondude1.orbit.data.db.toEntity
import com.jondude1.orbit.data.db.toRoom
import com.jondude1.orbit.data.db.toThing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The rooms of the house and the things in them, saved beside the ideas in
 * orbit.db. A removed room or thing stays in the table with its removal time,
 * so the removal reaches the other devices; the lists below leave them out.
 */
object HouseStore {
    private const val TAG = "HouseStore"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var saveJob: Job? = null
    private var dao: OrbitDao? = null
    private var savedRooms: Map<String, Room> = emptyMap()
    private var savedThings: Map<String, Thing> = emptyMap()

    private val _allRooms = MutableStateFlow<List<Room>>(emptyList())
    private val _allThings = MutableStateFlow<List<Thing>>(emptyList())

    /** Every room, removed ones included. Use [live] for what to show. */
    val allRooms: StateFlow<List<Room>> = _allRooms
    val allThings: StateFlow<List<Thing>> = _allThings

    fun liveRooms(list: List<Room> = _allRooms.value): List<Room> =
        list.filter { it.deletedAt == 0L }.sortedWith(compareBy({ it.floor.lowercase() }, { it.name.lowercase() }))

    fun liveThings(list: List<Thing> = _allThings.value): List<Thing> =
        list.filter { it.deletedAt == 0L }.sortedBy { it.name.lowercase() }

    fun room(uid: String): Room? = _allRooms.value.firstOrNull { it.uid == uid && it.deletedAt == 0L }

    /** Opens the store on [dao]. Blocking, like the idea store, so screens start with the rooms in place. */
    fun initWith(dao: OrbitDao) = runBlocking(Dispatchers.IO) {
        saveJob?.cancel()
        mutex.withLock {
            this@HouseStore.dao = dao
            val rooms = dao.rooms().map { it.toRoom() }
            val things = dao.things().map { it.toThing() }
            savedRooms = rooms.associateBy { it.uid }
            savedThings = things.associateBy { it.uid }
            _allRooms.value = rooms
            _allThings.value = things
        }
    }

    // ---- Local edits -------------------------------------------------------

    fun addRoom(name: String, floor: String = "", now: Long = System.currentTimeMillis()): Room {
        val r = Room(name = name.trim().ifBlank { "Room" }, floor = floor.trim(), createdAt = now, updatedAt = now)
        val fresh = r.copy(fieldTimes = SyncFields.all(r.syncFields(), now), dirty = true)
        _allRooms.update { it + fresh }
        scheduleSave()
        return fresh
    }

    fun updateRoom(uid: String, now: Long = System.currentTimeMillis(), block: (Room) -> Room) {
        _allRooms.update { list ->
            list.map { old ->
                if (old.uid != uid) old else {
                    val new = block(old).copy(uid = old.uid, updatedAt = now)
                    if (new.syncFields().toString() == old.syncFields().toString()) old
                    else new.copy(fieldTimes = SyncFields.stamp(old.syncFields(), new.syncFields(), old.fieldTimes, now), dirty = true)
                }
            }
        }
        scheduleSave()
    }

    /** Removes a room. Things that were in it stay in the house, just not in a room. */
    fun deleteRoom(uid: String, now: Long = System.currentTimeMillis()) {
        updateRoom(uid, now) { it.copy(deletedAt = now) }
        _allThings.value.filter { it.roomUid == uid && it.deletedAt == 0L }.forEach { t ->
            updateThing(t.uid, now) { it.copy(roomUid = "") }
        }
    }

    fun addThing(name: String, roomUid: String = "", system: String = "", now: Long = System.currentTimeMillis()): Thing {
        val t = Thing(name = name.trim().ifBlank { "Thing" }, roomUid = roomUid, system = system, createdAt = now, updatedAt = now)
        val fresh = t.copy(fieldTimes = SyncFields.all(t.syncFields(), now), dirty = true)
        _allThings.update { it + fresh }
        scheduleSave()
        return fresh
    }

    fun updateThing(uid: String, now: Long = System.currentTimeMillis(), block: (Thing) -> Thing) {
        _allThings.update { list ->
            list.map { old ->
                if (old.uid != uid) old else {
                    val new = block(old).copy(uid = old.uid, updatedAt = now)
                    if (new.syncFields().toString() == old.syncFields().toString()) old
                    else new.copy(fieldTimes = SyncFields.stamp(old.syncFields(), new.syncFields(), old.fieldTimes, now), dirty = true)
                }
            }
        }
        scheduleSave()
    }

    fun deleteThing(uid: String, now: Long = System.currentTimeMillis()) = updateThing(uid, now) { it.copy(deletedAt = now) }

    // ---- Sync --------------------------------------------------------------

    fun pendingRooms(): List<Room> = _allRooms.value.filter { it.dirty }
    fun pendingThings(): List<Thing> = _allThings.value.filter { it.dirty }

    /** Merges rooms from other devices field by field. Returns how many changed here. */
    fun applyRemoteRooms(incoming: List<ThoughtStore.Incoming>): Int {
        if (incoming.isEmpty()) return 0
        var changed = 0
        _allRooms.update { list ->
            val byUid = LinkedHashMap<String, Room>().apply { list.forEach { put(it.uid, it) } }
            for (r in incoming) {
                val local = byUid[r.uid]
                val m = SyncFields.merge(local?.syncFields(), local?.fieldTimes ?: emptyMap(), r.fields, r.times)
                if (local != null && !m.changed && m.times == local.fieldTimes) continue
                byUid[r.uid] = Room.fromSync(r.uid, m.fields, local).copy(
                    fieldTimes = m.times,
                    updatedAt = maxOf(local?.updatedAt ?: 0L, m.times.values.maxOrNull() ?: 0L),
                    dirty = local?.dirty ?: false,
                )
                changed++
            }
            byUid.values.toList()
        }
        if (changed > 0) scheduleSave(immediate = true)
        return changed
    }

    fun applyRemoteThings(incoming: List<ThoughtStore.Incoming>): Int {
        if (incoming.isEmpty()) return 0
        var changed = 0
        _allThings.update { list ->
            val byUid = LinkedHashMap<String, Thing>().apply { list.forEach { put(it.uid, it) } }
            for (r in incoming) {
                val local = byUid[r.uid]
                val m = SyncFields.merge(local?.syncFields(), local?.fieldTimes ?: emptyMap(), r.fields, r.times)
                if (local != null && !m.changed && m.times == local.fieldTimes) continue
                byUid[r.uid] = Thing.fromSync(r.uid, m.fields, local).copy(
                    fieldTimes = m.times,
                    updatedAt = maxOf(local?.updatedAt ?: 0L, m.times.values.maxOrNull() ?: 0L),
                    dirty = local?.dirty ?: false,
                )
                changed++
            }
            byUid.values.toList()
        }
        if (changed > 0) scheduleSave(immediate = true)
        return changed
    }

    /** After a sync: what hasn't changed since it was sent stops waiting. */
    fun markSent(rooms: Map<String, Map<String, Long>>, things: Map<String, Map<String, Long>>) {
        if (rooms.isNotEmpty()) _allRooms.update { l -> l.map { if (it.dirty && rooms[it.uid] == it.fieldTimes) it.copy(dirty = false) else it } }
        if (things.isNotEmpty()) _allThings.update { l -> l.map { if (it.dirty && things[it.uid] == it.fieldTimes) it.copy(dirty = false) else it } }
        if (rooms.isNotEmpty() || things.isNotEmpty()) scheduleSave(immediate = true)
    }

    // ---- Saving ------------------------------------------------------------

    private fun scheduleSave(immediate: Boolean = false) {
        if (dao == null) return
        saveJob?.cancel()
        saveJob = scope.launch {
            if (!immediate) delay(400)
            persist()
        }
    }

    suspend fun flush() {
        saveJob?.cancel()
        persist()
    }

    private suspend fun persist(): Unit = mutex.withLock {
        val d = dao ?: return@withLock
        val rooms = _allRooms.value
        val things = _allThings.value
        val changedRooms = rooms.filter { savedRooms[it.uid] != it }
        val changedThings = things.filter { savedThings[it.uid] != it }
        if (changedRooms.isEmpty() && changedThings.isEmpty()) return@withLock
        try {
            if (changedRooms.isNotEmpty()) d.upsertRooms(changedRooms.map { it.toEntity() })
            if (changedThings.isNotEmpty()) d.upsertThings(changedThings.map { it.toEntity() })
            savedRooms = rooms.associateBy { it.uid }
            savedThings = things.associateBy { it.uid }
        } catch (e: Exception) {
            Log.e(TAG, "Save failed", e)
            scope.launch {
                delay(5_000)
                persist()
            }
        }
    }
}
