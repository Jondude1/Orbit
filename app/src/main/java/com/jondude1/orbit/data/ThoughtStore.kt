package com.jondude1.orbit.data

import android.content.Context
import android.util.Log
import com.jondude1.orbit.data.db.MetaEntity
import com.jondude1.orbit.data.db.OrbitDao
import com.jondude1.orbit.data.db.OrbitDatabase
import com.jondude1.orbit.data.db.TombstoneEntity
import com.jondude1.orbit.data.db.toStored
import com.jondude1.orbit.data.db.toThought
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * All thoughts, kept in memory for the UI and saved to the Room database
 * (orbit.db). Saves are debounced and write only what changed, so typing in
 * the editor doesn't hammer the disk.
 *
 * Before version 1.1 Orbit kept everything in one JSON file. On the first
 * start with the database, that file is imported in one transaction, checked,
 * and then kept beside the database as thoughts-before-database.json. It is
 * never deleted.
 */
object ThoughtStore {
    private const val TAG = "ThoughtStore"
    const val LEGACY_FILE = "thoughts.json"
    const val LEGACY_KEPT = "thoughts-before-database.json"
    const val LEGACY_MARKER = "legacy_json_import"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var saveJob: Job? = null
    private var dao: OrbitDao? = null

    /** What the database holds, as of the last successful save. */
    private var persisted: Map<Long, Thought> = emptyMap()

    private val _thoughts = MutableStateFlow<List<Thought>>(emptyList())
    val thoughts: StateFlow<List<Thought>> = _thoughts

    private val _saveError = MutableStateFlow<String?>(null)
    /** Set when the last save failed; cleared by the next one that works. */
    val saveError: StateFlow<String?> = _saveError

    /** Ideas another device deleted; removing them here shouldn't be sent back as a new delete. */
    private val removedBySync: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    /** The database, for sync's own bookkeeping. */
    internal val database: OrbitDao? get() = dao

    /** Every field set now, as for something new or brought back. */
    private fun fresh(t: Thought, now: Long): Thought =
        t.copy(fieldTimes = SyncFields.all(t.syncFields(), now), dirty = true)

    /** After a local edit: changed fields get [now], and the idea waits to be sent. */
    private fun stamped(old: Thought, new: Thought, now: Long): Thought =
        new.copy(fieldTimes = SyncFields.stamp(old.syncFields(), new.syncFields(), old.fieldTimes, now), dirty = true)

    /** What happened to the old JSON file on this start, for tests and the about screen. */
    enum class LegacyResult { NONE, IMPORTED, UNREADABLE, ALREADY_DONE }

    fun init(context: Context) {
        val db = OrbitDatabase.open(context)
        initWith(db.dao(), context.filesDir)
        PhotoStore.init(context)
        PhotoStore.cleanUp(referenced = _thoughts.value.flatMap { t -> t.photos.map { it.fileName } }.toSet())
    }

    /**
     * Opens the store on [dao], importing the old JSON file from [dir] if it is
     * still there. Blocking, because everything else in the app reads the list.
     */
    fun initWith(dao: OrbitDao, dir: File): LegacyResult = runBlocking(Dispatchers.IO) {
        saveJob?.cancel()
        // Holding the save lock means no save can land between switching databases and loading.
        mutex.withLock {
            _saveError.value = null
            this@ThoughtStore.dao = dao
            val result = importLegacyIfNeeded(dao, dir)
            val loaded = dao.loadAll().map { it.toThought() }.sortedByDescending { it.createdAt }
            persisted = loaded.associateBy { it.id }
            val now = System.currentTimeMillis()
            // Anything without a sync id (an old backup, a first import) gets one and is sent on the next sync.
            _thoughts.value = loaded.map { if (it.uid.isBlank()) fresh(it.copy(uid = newId()), now) else it }
            removedBySync.clear()
            if (_thoughts.value != loaded) scheduleSave(immediate = true)
            result
        }
    }

    private suspend fun importLegacyIfNeeded(dao: OrbitDao, dir: File): LegacyResult {
        if (dao.meta(LEGACY_MARKER) != null) return LegacyResult.ALREADY_DONE
        val legacy = File(dir, LEGACY_FILE)
        if (!legacy.exists()) {
            dao.putMeta(MetaEntity(LEGACY_MARKER, "none"))
            return LegacyResult.NONE
        }
        val parsed = try {
            parse(legacy.readText())
        } catch (e: Exception) {
            // Keep a copy of anything we couldn't read rather than losing it.
            Log.e(TAG, "Old thoughts file could not be read", e)
            legacy.copyTo(File(dir, "thoughts-unreadable-${System.currentTimeMillis()}.json"), overwrite = true)
            dao.putMeta(MetaEntity(LEGACY_MARKER, "unreadable"))
            return LegacyResult.UNREADABLE
        }
        // If the same id shows up twice, keep the newest edit.
        val now = System.currentTimeMillis()
        val unique = parsed.groupBy { it.id }.map { (_, same) -> same.maxBy { it.updatedAt } }
            .map { fresh(it.copy(uid = it.uid.ifBlank { newId() }), now) }
        dao.importLegacy(unique.map { it.toStored() }, LEGACY_MARKER, "imported ${unique.size}")

        val stored = dao.loadAll().map { it.toThought() }.associateBy { it.id }
        val missing = unique.count { stored[it.id] != it }
        if (missing == 0) {
            val kept = File(dir, LEGACY_KEPT)
            if (!legacy.renameTo(kept)) {
                legacy.copyTo(kept, overwrite = true)
                legacy.delete()
            }
        } else {
            // Leave the file where it is so nothing is lost; the import marker stops a second import.
            Log.e(TAG, "$missing thoughts did not match after import; keeping $LEGACY_FILE in place")
        }
        return LegacyResult.IMPORTED
    }

    fun parse(json: String): List<Thought> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        val arr = if (trimmed.startsWith("{")) JSONObject(trimmed).getJSONArray("thoughts") else JSONArray(trimmed)
        return (0 until arr.length()).map { Thought.fromJson(arr.getJSONObject(it)) }
    }

    fun exportJson(): String = JSONObject().apply {
        put("app", "Orbit")
        put("version", 2)
        put("exportedAt", System.currentTimeMillis())
        put("note", "Photos are listed by name only; the image files stay on the device.")
        put("thoughts", JSONArray().apply { _thoughts.value.forEach { put(it.toJson()) } })
    }.toString(2)

    /** Merge a backup in. Newer edits win; returns how many thoughts were added or changed. */
    fun importJson(json: String): Int {
        val incoming = parse(json)
        var changed = 0
        _thoughts.update { list ->
            val byId = list.associateBy { it.id }.toMutableMap()
            for (t in incoming) {
                val existing = byId[t.id]
                if (existing == null || t.updatedAt > existing.updatedAt) {
                    // A backup from another device can't bring its photo files along.
                    val uid = existing?.uid ?: t.uid.ifBlank { newId() }
                    byId[t.id] = fresh(t.copy(uid = uid, photos = existing?.photos ?: emptyList()), System.currentTimeMillis())
                    changed++
                }
            }
            byId.values.sortedByDescending { it.createdAt }
        }
        scheduleSave(immediate = true)
        return changed
    }

    private fun scheduleSave(immediate: Boolean = false) {
        if (dao == null) return
        saveJob?.cancel()
        saveJob = scope.launch {
            if (!immediate) delay(400)
            persist()
        }
    }

    /** Writes any pending change now. Safe to call from anywhere. */
    fun flushAsync() {
        if (dao == null) return
        saveJob?.cancel()
        saveJob = scope.launch { persist() }
    }

    /** Writes any pending change and waits for it. For tests and shutdown paths. */
    suspend fun flush() {
        saveJob?.cancel()
        persist()
    }

    private suspend fun persist(): Unit = mutex.withLock {
        val d = dao ?: return@withLock
        val now = _thoughts.value
        val byId = now.associateBy { it.id }
        val changed = now.filter { persisted[it.id] != it }
        val deleted = persisted.keys.filterNot { it in byId }
        if (changed.isEmpty() && deleted.isEmpty()) return@withLock
        try {
            d.save(changed.map { it.toStored() }, deleted)
            val gone = deleted.mapNotNull { persisted[it]?.uid }.filter { it.isNotBlank() && it !in removedBySync }
            if (gone.isNotEmpty()) {
                val at = System.currentTimeMillis()
                d.putTombstones(gone.map { TombstoneEntity(it, at) })
            }
            // Brought back (undo) before the delete was sent: nothing to tell the others.
            changed.map { it.uid }.filter { it.isNotBlank() }.chunked(500).forEach { d.clearTombstones(it) }
            persisted = byId
            _saveError.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Save failed", e)
            _saveError.value = e.message ?: e.javaClass.simpleName
            // Keep trying in the background until a save goes through.
            scope.launch {
                delay(5_000)
                if (_saveError.value != null) persist()
            }
        }
    }

    fun get(id: Long): Thought? = _thoughts.value.firstOrNull { it.id == id }

    // ---- Capture & edit ----------------------------------------------------

    fun capture(
        text: String,
        kind: Kind = Kind.THOUGHT,
        spark: Int = 1,
        photos: List<Media> = emptyList(),
        roomUid: String = "",
        system: String = "",
    ): Thought {
        val now = System.currentTimeMillis()
        val id = maxOf(now, (_thoughts.value.maxOfOrNull { it.id } ?: 0L) + 1)
        // A guest adds to the house side only, and her ideas say they're hers.
        val me = Household.me.value
        val t = fresh(Thought(
            id = id,
            text = text.trim(),
            kind = if (me.guest && !kind.physical) Kind.HOUSE else kind,
            author = if (me.guest) me.name else "",
            spark = spark.coerceIn(1, 3),
            createdAt = now,
            updatedAt = now,
            // A fresh idea comes back at the next review slot that's at least
            // a few hours away, so it gets a second look while it's still warm.
            surfaceAt = Orbit.slotAtOrAfter(now + 4 * 60 * 60 * 1000L),
            intervalDays = 1,
            photos = photos,
            uid = newId(),
            roomUid = roomUid,
            system = system,
        ), now)
        _thoughts.update { listOf(t) + it }
        scheduleSave()
        return t
    }

    fun update(id: Long, block: (Thought) -> Thought) {
        val now = System.currentTimeMillis()
        _thoughts.update { list ->
            list.map { if (it.id == id) stamped(it, block(it).copy(updatedAt = now), now) else it }
        }
        scheduleSave()
    }

    fun setPinned(id: Long, on: Boolean) = update(id) { it.withPinned(on) }

    fun delete(id: Long) {
        _thoughts.update { list -> list.filterNot { it.id == id } }
        scheduleSave()
    }

    fun restore(t: Thought) {
        val back = fresh(t.copy(uid = t.uid.ifBlank { newId() }), System.currentTimeMillis())
        _thoughts.update { list -> (list.filterNot { it.id == t.id } + back).sortedByDescending { it.createdAt } }
        scheduleSave()
    }

    // ---- Sync --------------------------------------------------------------

    /** What another device sent: one idea's fields and when each was set. */
    data class Incoming(val uid: String, val fields: JSONObject, val times: Map<String, Long>)

    /** Ideas changed here since the last sync, as they would be sent. */
    fun pending(): List<Thought> = _thoughts.value.filter { it.dirty }

    /**
     * Merges ideas from other devices, field by field. Doesn't count as an edit
     * here: nothing is stamped and an idea only stays waiting to be sent if it
     * already was. Returns how many ideas changed.
     */
    fun applyRemote(incoming: List<Incoming>): Int {
        if (incoming.isEmpty()) return 0
        var changed = 0
        _thoughts.update { list ->
            val byUid = LinkedHashMap<String, Thought>()
            list.forEach { byUid[it.uid] = it }
            var nextId = (list.maxOfOrNull { it.id } ?: 0L) + 1
            for (r in incoming) {
                val local = byUid[r.uid]
                val merged = SyncFields.merge(local?.syncFields(), local?.fieldTimes ?: emptyMap(), r.fields, r.times)
                if (local != null && !merged.changed && merged.times == local.fieldTimes) continue
                if (merged.fields.optLong("deleted", 0L) > 0L) {
                    if (local != null) {
                        byUid.remove(r.uid)
                        removedBySync += r.uid
                        changed++
                    }
                    continue
                }
                val id = local?.id ?: nextId++
                val obj = merged.fields.put("id", id).put("uid", r.uid)
                byUid[r.uid] = Thought.fromJson(obj).copy(fieldTimes = merged.times, dirty = local?.dirty ?: false)
                changed++
            }
            byUid.values.sortedByDescending { it.createdAt }
        }
        if (changed > 0) scheduleSave(immediate = true)
        return changed
    }

    /** After a sync: ideas that haven't changed since they were sent stop waiting. */
    fun markSent(sent: Map<String, Map<String, Long>>) {
        if (sent.isEmpty()) return
        _thoughts.update { list ->
            list.map { t -> if (t.dirty && sent[t.uid] == t.fieldTimes) t.copy(dirty = false) else t }
        }
        scheduleSave(immediate = true)
    }

    // ---- Review ------------------------------------------------------------

    private const val STALE_ACTIVE = 7 * Orbit.DAY

    fun isStaleActive(t: Thought, now: Long = System.currentTimeMillis()) =
        t.status == Status.ACTIVE && now - t.updatedAt > STALE_ACTIVE && now - t.lastSurfacedAt > STALE_ACTIVE

    /** Everything that has come back around and is waiting for a look. */
    fun due(now: Long = System.currentTimeMillis(), list: List<Thought> = _thoughts.value): List<Thought> =
        list.filter {
            ((it.status == Status.INBOX || it.status == Status.ORBITING) && it.surfaceAt <= now) || isStaleActive(it, now)
        }.sortedWith(compareByDescending<Thought> { it.spark }.thenBy { it.surfaceAt })

    private fun surfaced(t: Thought, now: Long) = t.copy(surfacedCount = t.surfacedCount + 1, lastSurfacedAt = now)

    /** "This still excites me": spark up, come back sooner. */
    fun sparked(id: Long) {
        val now = System.currentTimeMillis()
        update(id) {
            val interval = Orbit.nextShorter(it.intervalDays)
            surfaced(it, now).copy(
                spark = (it.spark + 1).coerceAtMost(3),
                status = if (it.status == Status.INBOX) Status.ORBITING else it.status,
                intervalDays = interval,
                surfaceAt = Orbit.slotInDays(interval, now),
            )
        }
    }

    /** "Not now": push it further out. */
    fun notNow(id: Long) {
        val now = System.currentTimeMillis()
        update(id) {
            val interval = Orbit.nextLonger(it.intervalDays)
            surfaced(it, now).copy(
                status = Status.ORBITING,
                intervalDays = interval,
                surfaceAt = Orbit.slotInDays(interval, now),
            )
        }
    }

    fun bringBack(id: Long, w: Orbit.When) {
        val now = System.currentTimeMillis()
        val (at, interval) = Orbit.at(w, now)
        update(id) {
            surfaced(it, now).copy(
                status = if (it.status == Status.ACTIVE || it.status == Status.INBOX || !it.isOpen) Status.ORBITING else it.status,
                intervalDays = interval,
                surfaceAt = at,
            )
        }
    }

    fun start(id: Long, nextStep: String? = null) {
        val now = System.currentTimeMillis()
        update(id) {
            surfaced(it, now).copy(
                status = Status.ACTIVE,
                nextStep = nextStep?.takeIf { s -> s.isNotBlank() } ?: it.nextStep,
            )
        }
    }

    /** For things in motion: "yes, still on it". */
    fun stillGoing(id: Long) {
        val now = System.currentTimeMillis()
        update(id) { surfaced(it, now) }
    }

    fun park(id: Long) = bringBack(id, Orbit.When.NEXT_WEEK)

    fun done(id: Long) = putToRest(id, Status.DONE)

    fun letGo(id: Long) = putToRest(id, Status.RELEASED)

    /**
     * Done, Let go or Not here, with an optional one line on why. Upkeep that
     * repeats isn't closed when it's done: it records the date, clears its
     * checklist and comes back at its next due time.
     */
    fun putToRest(id: Long, status: Status, note: String = "", now: Long = System.currentTimeMillis()) {
        require(status == Status.DONE || status == Status.RELEASED || status == Status.NOT_HERE)
        update(id) {
            val t = surfaced(it, now)
            val why = note.trim()
            if (status == Status.DONE && t.repeats) {
                t.copy(
                    status = Status.ORBITING,
                    lastDoneAt = now,
                    surfaceAt = Orbit.nextAfterDone(t.repeatDays, t.season, now),
                    steps = t.steps.map { s -> s.copy(done = false) },
                    restNote = why.ifEmpty { t.restNote },
                )
            } else {
                t.copy(status = status, restNote = why, restedAt = now)
            }
        }
    }

    /** Ties an idea to a season; an open idea is rescheduled to come back when it starts. */
    fun setSeason(id: Long, season: Season, now: Long = System.currentTimeMillis()) = update(id) {
        val reschedule = season != Season.NONE && (it.status == Status.INBOX || it.status == Status.ORBITING)
        it.copy(
            season = season,
            status = if (reschedule) Status.ORBITING else it.status,
            surfaceAt = if (reschedule) Orbit.seasonSlot(season, now) else it.surfaceAt,
        )
    }

    fun setRepeat(id: Long, days: Int) = update(id) { it.copy(repeatDays = days.coerceAtLeast(0)) }

    /** Accept every AI suggestion on a card. */
    fun acceptSuggestions(id: Long) = update(id) { t ->
        t.copy(parts = t.parts.map { it.copy(suggested = false) }, steps = t.steps.map { it.copy(suggested = false) })
    }

    /** Drop every AI suggestion on a card that hasn't been accepted. */
    fun dropSuggestions(id: Long) = update(id) { t ->
        t.copy(parts = t.parts.filterNot { it.suggested }, steps = t.steps.filterNot { it.suggested })
    }

    fun setStatus(id: Long, status: Status) {
        val now = System.currentTimeMillis()
        update(id) {
            when (status) {
                Status.DONE, Status.RELEASED, Status.NOT_HERE -> it.copy(status = status, restedAt = now)
                Status.ORBITING, Status.INBOX ->
                    if (it.isOpen && it.status != Status.ACTIVE) it.copy(status = status)
                    else it.copy(status = status, intervalDays = 7, surfaceAt = Orbit.slotInDays(7, now))
                else -> it.copy(status = status)
            }
        }
    }

    fun activeCount(): Int = _thoughts.value.count { it.status == Status.ACTIVE }
}
