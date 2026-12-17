package com.jondude1.orbit.sync

import com.jondude1.orbit.builder.HttpError
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.NoteStore
import com.jondude1.orbit.data.PhotoStore
import com.jondude1.orbit.data.SyncFields
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.data.db.MetaEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Keeps this device in step with the others through Orbit's sync service on
 * Nexus. Each run sends what changed here (photos first, so an idea never
 * arrives before its pictures), then takes in what changed elsewhere since the
 * last run. Every field keeps the time it was last set and the newest wins,
 * so editing different parts of one idea on two devices keeps both edits.
 */
object SyncEngine {
    const val SEQ_KEY = "sync.seq"
    const val UPLOADED_KEY = "sync.uploaded"

    data class Status(
        val running: Boolean = false,
        val lastOkAt: Long = 0L,
        val error: String? = null,
        /** Photos another device has that haven't come across yet. */
        val photosWaiting: Int = 0,
    )

    data class Result(val sent: Int, val received: Int, val photosSent: Int, val photosReceived: Int, val photosWaiting: Int)

    private val mutex = Mutex()
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    /** Restores the last good sync time so the screen can say when it was. */
    fun restore(lastOkAt: Long) {
        _status.value = _status.value.copy(lastOkAt = lastOkAt)
    }

    /** One full sync. Throws on failure; [plain] turns the error into words for the screen. */
    suspend fun syncOnce(link: SyncLink, now: () -> Long = System::currentTimeMillis): Result = withContext(Dispatchers.IO) {
        mutex.withLock {
            _status.value = _status.value.copy(running = true)
            try {
                val r = run(link)
                _status.value = Status(lastOkAt = now(), photosWaiting = r.photosWaiting)
                r
            } catch (e: Exception) {
                _status.value = _status.value.copy(running = false, error = plain(e))
                throw e
            }
        }
    }

    private suspend fun run(link: SyncLink): Result {
        val dao = ThoughtStore.database ?: throw IllegalStateException("Orbit's database isn't open yet")
        ThoughtStore.flush()
        HouseStore.flush()
        NoteStore.flush()

        // What to send, with the field times as they stand now.
        val thoughts = ThoughtStore.pending()
        val tombstones = dao.tombstones()
        val rooms = HouseStore.pendingRooms()
        val things = HouseStore.pendingThings()
        val topics = NoteStore.pendingTopics()
        val notes = NoteStore.pendingNotes()
        val changes = JSONArray()
        fun add(type: String, uid: String, fields: JSONObject, times: Map<String, Long>) {
            changes.put(JSONObject().put("type", type).put("uid", uid).put("fields", fields)
                .put("times", JSONObject(SyncFields.timesToJson(times))))
        }
        thoughts.forEach { add("thought", it.uid, it.syncFields(), it.fieldTimes) }
        tombstones.forEach { add("thought", it.uid, JSONObject().put("deleted", it.deletedAt), mapOf("deleted" to it.deletedAt)) }
        rooms.forEach { add("room", it.uid, it.syncFields(), it.fieldTimes) }
        things.forEach { add("thing", it.uid, it.syncFields(), it.fieldTimes) }
        topics.forEach { add("topic", it.uid, it.syncFields(), it.fieldTimes) }
        notes.forEach { add("note", it.uid, it.syncFields(), it.fieldTimes) }

        // Photos go up before the ideas that show them.
        val uploaded = (dao.meta(UPLOADED_KEY) ?: "").split('\n').filter { it.isNotBlank() }.toMutableSet()
        var photosSent = 0
        for (m in thoughts.flatMap { it.photos }.distinctBy { it.fileName }) {
            if (m.fileName in uploaded) continue
            val f = PhotoStore.file(m)
            if (!f.exists()) continue
            if (!link.hasMedia(m.fileName)) {
                link.putMedia(m.fileName, f)
                photosSent++
            }
            uploaded += m.fileName
        }
        if (photosSent > 0 || uploaded.isNotEmpty()) dao.putMeta(MetaEntity(UPLOADED_KEY, uploaded.joinToString("\n")))

        val since = dao.meta(SEQ_KEY)?.toLongOrNull() ?: 0L
        val reply = link.post("/orbit/sync", JSONObject().put("since", since).put("changes", changes))

        reply.optJSONObject("you")?.let { Household.set(it.optString("name"), it.optString("role")) }

        // Whatever Nexus answered for (taken or turned down) stops waiting, unless it was edited here since.
        // Done before taking in other devices' changes, which move field times without being edits here.
        val answered = buildSet {
            for (key in listOf("accepted", "rejected")) {
                val a = reply.optJSONArray(key) ?: continue
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it.optString("type") + ":" + it.optString("uid")) }
            }
        }
        ThoughtStore.markSent(thoughts.filter { "thought:${it.uid}" in answered }.associate { it.uid to it.fieldTimes })
        HouseStore.markSent(
            rooms.filter { "room:${it.uid}" in answered }.associate { it.uid to it.fieldTimes },
            things.filter { "thing:${it.uid}" in answered }.associate { it.uid to it.fieldTimes },
        )
        // Notes and topics stop waiting only once Nexus has taken them. A Nexus that
        // predates notes turns them down, and they go across once it's updated.
        val taken = buildSet {
            val a = reply.optJSONArray("accepted") ?: JSONArray()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it.optString("type") + ":" + it.optString("uid")) }
        }
        NoteStore.markSent(
            notes.filter { "note:${it.uid}" in taken }.associate { it.uid to it.fieldTimes },
            topics.filter { "topic:${it.uid}" in taken }.associate { it.uid to it.fieldTimes },
        )
        // Take in what changed elsewhere (this includes our own changes coming back, which merge to nothing).
        val incoming = reply.optJSONArray("changes") ?: JSONArray()
        val byType = (0 until incoming.length()).map { incoming.getJSONObject(it) }.groupBy { it.optString("type") }
        fun list(type: String) = byType[type].orEmpty().mapNotNull { o ->
            val uid = o.optString("uid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val fields = o.optJSONObject("fields") ?: return@mapNotNull null
            ThoughtStore.Incoming(uid, fields, SyncFields.timesFromJson(o.optJSONObject("times")))
        }
        var received = 0
        // Rooms first, so an idea that names a new room finds it.
        received += HouseStore.applyRemoteRooms(list("room"))
        received += HouseStore.applyRemoteThings(list("thing"))
        received += ThoughtStore.applyRemote(list("thought"))
        // Topics before notes, so a note arriving in a new topic finds it.
        received += NoteStore.applyRemoteTopics(list("topic"))
        received += NoteStore.applyRemoteNotes(list("note"))

        tombstones.map { it.uid }.filter { "thought:$it" in answered }.chunked(500).forEach { dao.clearTombstones(it) }
        if (reply.has("seq")) dao.putMeta(MetaEntity(SEQ_KEY, reply.optLong("seq").toString()))

        // Bring over photos other devices added. One that fails now is tried again next time.
        var photosReceived = 0
        var waiting = 0
        for (m in ThoughtStore.thoughts.value.flatMap { it.photos }.distinctBy { it.fileName }) {
            val f = PhotoStore.file(m)
            if (f.exists()) continue
            try {
                link.getMedia(m.fileName, f)
                uploaded += m.fileName
                photosReceived++
            } catch (e: Exception) {
                waiting++
            }
        }
        if (photosReceived > 0) dao.putMeta(MetaEntity(UPLOADED_KEY, uploaded.joinToString("\n")))
        ThoughtStore.flush()
        HouseStore.flush()
        NoteStore.flush()
        return Result(changes.length(), received, photosSent, photosReceived, waiting)
    }

    /** Asks Nexus to read the rooms and devices from Home Assistant, then syncs them here. */
    suspend fun refreshHomeAssistant(link: SyncLink): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val r = link.post("/orbit/ha/refresh", JSONObject())
        syncOnce(link)
        r.optInt("rooms") to r.optInt("things")
    }

    /** A sync failure in words someone can act on. */
    fun plain(e: Throwable): String = when {
        e is HttpError && e.code == 403 -> e.message?.takeIf { it.isNotBlank() && !it.startsWith("HTTP") }
            ?: "Nexus doesn't know this device yet. It needs adding to Orbit's list on Nexus."
        e is HttpError && e.code == 404 -> "Nexus answered, but Orbit's sync service isn't set up there yet."
        e is HttpError && e.code == 503 -> e.message ?: "Nexus isn't ready for that yet."
        e is HttpError && e.code >= 500 -> "Nexus had trouble syncing just now. Orbit will try again."
        e is HttpError -> e.message ?: "Nexus turned the sync down."
        e is IOException -> "Couldn't reach Nexus. Check that this device is on Tailscale and Nexus is awake."
        else -> e.message ?: "Sync didn't work."
    }
}
