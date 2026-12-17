package com.jondude1.orbit.data

import android.util.Log
import com.jondude1.orbit.data.db.OrbitDao
import com.jondude1.orbit.data.db.toEntity
import com.jondude1.orbit.data.db.toNote
import com.jondude1.orbit.data.db.toTopic
import com.jondude1.orbit.notes.Extract
import com.jondude1.orbit.notes.IdeaRef
import com.jondude1.orbit.notes.NameFrom
import com.jondude1.orbit.notes.Note
import com.jondude1.orbit.notes.Organizer
import com.jondude1.orbit.notes.Topic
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

/**
 * Notes and their topics, saved beside the ideas in orbit.db and synced
 * through Nexus like everything else. A deleted note or topic keeps its row
 * with the time it was removed, so the removal reaches the other devices; the
 * lists the screens use leave them out.
 *
 * Every change runs the [Organizer], so notes are filed and linked the moment
 * they're written.
 */
object NoteStore {
    private const val TAG = "NoteStore"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var saveJob: Job? = null
    private var organizeJob: Job? = null
    private var dao: OrbitDao? = null
    private var savedNotes: Map<String, Note> = emptyMap()
    private var savedTopics: Map<String, Topic> = emptyMap()

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    private val _topics = MutableStateFlow<List<Topic>>(emptyList())

    /** Every note, deleted ones included. Use [live] for what to show. */
    val notes: StateFlow<List<Note>> = _notes
    val topics: StateFlow<List<Topic>> = _topics

    /** The ideas notes can be linked to. Swapped out in tests. */
    var ideas: () -> List<IdeaRef> = {
        ThoughtStore.thoughts.value.filter { it.uid.isNotBlank() }
            .map { IdeaRef(it.uid, listOf(it.text, it.notes, it.tags.joinToString(" ")).joinToString("\n")) }
    }

    fun live(list: List<Note> = _notes.value): List<Note> = list.filter { it.live }.sortedByDescending { it.createdAt }

    /** Topics worth showing: live ones with at least one note, and any the person made themselves. */
    fun liveTopics(topics: List<Topic> = _topics.value, notes: List<Note> = _notes.value): List<Topic> {
        val counts = notes.filter { it.live }.groupingBy { it.topicUid }.eachCount()
        return topics.filter { it.live && ((counts[it.uid] ?: 0) > 0 || it.nameFrom == NameFrom.YOU) }
    }

    fun note(uid: String): Note? = _notes.value.firstOrNull { it.uid == uid && it.live }
    fun topic(uid: String): Topic? = _topics.value.firstOrNull { it.uid == uid && it.live }

    /** Opens the store on [dao]. Blocking, like the idea store, so the screen starts with the notes in place. */
    fun initWith(dao: OrbitDao) = runBlocking(Dispatchers.IO) {
        saveJob?.cancel()
        organizeJob?.cancel()
        mutex.withLock {
            this@NoteStore.dao = dao
            val notes = dao.notes().map { it.toNote() }
            val topics = dao.topics().map { it.toTopic() }
            savedNotes = notes.associateBy { it.uid }
            savedTopics = topics.associateBy { it.uid }
            _notes.value = notes
            _topics.value = topics
        }
    }

    // ---- Writing -----------------------------------------------------------

    /** Every field set now, as for something new. */
    private fun fresh(n: Note, now: Long) = n.copy(fieldTimes = SyncFields.all(n.syncFields(), now), dirty = true)
    private fun fresh(t: Topic, now: Long) = t.copy(fieldTimes = SyncFields.all(t.syncFields(), now), dirty = true)

    private fun stamped(old: Note, new: Note, now: Long): Note {
        val n = new.copy(uid = old.uid, updatedAt = now)
        return if (n.syncFields().toString() == old.syncFields().toString()) old
        else n.copy(fieldTimes = SyncFields.stamp(old.syncFields(), n.syncFields(), old.fieldTimes, now), dirty = true)
    }

    private fun stamped(old: Topic, new: Topic, now: Long): Topic {
        val t = new.copy(uid = old.uid, updatedAt = now)
        return if (t.syncFields().toString() == old.syncFields().toString()) old
        else t.copy(fieldTimes = SyncFields.stamp(old.syncFields(), t.syncFields(), old.fieldTimes, now), dirty = true)
    }

    private fun editNote(uid: String, now: Long, block: (Note) -> Note) {
        _notes.update { list -> list.map { if (it.uid == uid) stamped(it, block(it), now) else it } }
    }

    private fun editTopic(uid: String, now: Long, block: (Topic) -> Topic) {
        _topics.update { list -> list.map { if (it.uid == uid) stamped(it, block(it), now) else it } }
    }

    /**
     * Saves what was typed or said. With [perLine], every line becomes its own
     * note; saying "next note" while dictating also starts a new one. Returns
     * the notes as filed.
     */
    fun capture(raw: String, perLine: Boolean, source: String = "typed", now: Long = System.currentTimeMillis()): List<Note> {
        val parts = Extract.split(raw, perLine)
        if (parts.isEmpty()) return emptyList()
        // One millisecond apart keeps them in the order they were written.
        val made = parts.mapIndexed { i, text ->
            fresh(Note(uid = newId(), text = text, createdAt = now + i, todos = Extract.todos(text), source = source), now)
        }
        _notes.update { it + made }
        organize(now)
        scheduleSave()
        val ids = made.map { it.uid }.toSet()
        return _notes.value.filter { it.uid in ids }.sortedBy { it.createdAt }
    }

    /** A change to a note's words. To-dos are read again; ticks stay on the ones still written the same way. */
    fun edit(uid: String, text: String, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { it.copy(text = text, todos = Extract.keepDone(it.todos, Extract.todos(text))) }
        scheduleSave()
        organizeSoon()
    }

    fun setTodo(uid: String, todoText: String, done: Boolean, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { n -> n.copy(todos = n.todos.map { if (it.text == todoText) it.copy(done = done) else it }) }
        scheduleSave()
    }

    /** Files a note where the person says. [topicUid] "" keeps it out of every topic. Orbit won't move it again. */
    fun moveTo(uid: String, topicUid: String, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { it.copy(topicUid = topicUid, topicPinned = true) }
        scheduleSave()
    }

    /** Lets Orbit file the note again on its own. */
    fun letOrbitSort(uid: String, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { it.copy(topicUid = "", topicPinned = false) }
        organize(now)
        scheduleSave()
    }

    fun newTopic(name: String, now: Long = System.currentTimeMillis()): Topic {
        val t = fresh(Topic(uid = newId(), name = name.trim().ifBlank { "New topic" }, nameFrom = NameFrom.YOU, createdAt = now), now)
        _topics.update { it + t }
        scheduleSave()
        return t
    }

    fun renameTopic(uid: String, name: String, now: Long = System.currentTimeMillis()) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        editTopic(uid, now) { it.copy(name = clean, nameFrom = NameFrom.YOU) }
        scheduleSave()
    }

    /** Puts every note of [from] into [into] and removes [from]. */
    fun mergeTopic(from: String, into: String, now: Long = System.currentTimeMillis()) {
        if (from == into || topic(into) == null) return
        _notes.value.filter { it.live && it.topicUid == from }.forEach { n ->
            editNote(n.uid, now) { it.copy(topicUid = into, topicPinned = true) }
        }
        editTopic(from, now) { it.copy(deletedAt = now) }
        scheduleSave()
    }

    /** Removes a topic. Its notes stay, unsorted, and Orbit doesn't file them away again on its own. */
    fun removeTopic(uid: String, now: Long = System.currentTimeMillis()) {
        _notes.value.filter { it.live && it.topicUid == uid }.forEach { n ->
            editNote(n.uid, now) { it.copy(topicUid = "", topicPinned = true) }
        }
        editTopic(uid, now) { it.copy(deletedAt = now) }
        scheduleSave()
    }

    fun link(uid: String, ideaUid: String, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { n -> n.copy(ideaUids = (n.ideaUids + ideaUid).distinct(), unlinkedUids = n.unlinkedUids - ideaUid) }
        scheduleSave()
    }

    fun unlink(uid: String, ideaUid: String, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { n -> n.copy(ideaUids = n.ideaUids - ideaUid, unlinkedUids = (n.unlinkedUids + ideaUid).distinct()) }
        scheduleSave()
    }

    fun delete(uid: String, now: Long = System.currentTimeMillis()) {
        editNote(uid, now) { it.copy(deletedAt = now) }
        scheduleSave()
    }

    /** Undo for a delete. */
    fun restore(uid: String, now: Long = System.currentTimeMillis()) {
        _notes.update { list -> list.map { if (it.uid == uid) stamped(it, it.copy(deletedAt = 0L), now) else it } }
        scheduleSave()
    }

    // ---- Sorting -----------------------------------------------------------

    private fun organizeSoon() {
        organizeJob?.cancel()
        organizeJob = scope.launch {
            delay(800)
            organize(System.currentTimeMillis())
            scheduleSave()
        }
    }

    /** Files loose notes, names young topics and links notes to ideas. */
    fun organize(now: Long = System.currentTimeMillis()) {
        val plan = try {
            Organizer.plan(_notes.value, _topics.value, ideas(), now)
        } catch (e: Exception) {
            // Sorting is a help, never a reason to lose a note.
            Log.e(TAG, "Sorting notes failed", e)
            return
        }
        if (plan.isEmpty) return
        if (plan.newTopics.isNotEmpty()) {
            val have = _topics.value.map { it.uid }.toSet()
            _topics.update { it + plan.newTopics.filter { t -> t.uid !in have }.map { t -> fresh(t, now) } }
        }
        plan.renames.forEach { (uid, name) ->
            editTopic(uid, now) { if (it.nameFrom == NameFrom.AUTO) it.copy(name = name) else it }
        }
        if (plan.moves.isNotEmpty() || plan.links.isNotEmpty()) {
            _notes.update { list ->
                list.map { n ->
                    val to = plan.moves[n.uid]?.takeIf { !n.topicPinned }
                    val links = plan.links[n.uid]?.filter { it !in n.unlinkedUids }
                    if (to == null && links == null) n
                    else stamped(n, n.copy(topicUid = to ?: n.topicUid, ideaUids = links?.let { (n.ideaUids + it).distinct() } ?: n.ideaUids), now)
                }
            }
        }
    }

    // ---- Sync --------------------------------------------------------------

    fun pendingNotes(): List<Note> = _notes.value.filter { it.dirty }
    fun pendingTopics(): List<Topic> = _topics.value.filter { it.dirty }

    /** Merges topics from other devices field by field. Returns how many changed here. */
    fun applyRemoteTopics(incoming: List<ThoughtStore.Incoming>): Int {
        if (incoming.isEmpty()) return 0
        var changed = 0
        _topics.update { list ->
            val byUid = LinkedHashMap<String, Topic>().apply { list.forEach { put(it.uid, it) } }
            for (r in incoming) {
                val local = byUid[r.uid]
                val m = SyncFields.merge(local?.syncFields(), local?.fieldTimes ?: emptyMap(), r.fields, r.times)
                if (local != null && !m.changed && m.times == local.fieldTimes) continue
                byUid[r.uid] = Topic.fromSync(r.uid, m.fields, local).copy(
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

    fun applyRemoteNotes(incoming: List<ThoughtStore.Incoming>): Int {
        if (incoming.isEmpty()) return 0
        var changed = 0
        _notes.update { list ->
            val byUid = LinkedHashMap<String, Note>().apply { list.forEach { put(it.uid, it) } }
            for (r in incoming) {
                val local = byUid[r.uid]
                val m = SyncFields.merge(local?.syncFields(), local?.fieldTimes ?: emptyMap(), r.fields, r.times)
                if (local != null && !m.changed && m.times == local.fieldTimes) continue
                byUid[r.uid] = Note.fromSync(r.uid, m.fields, local).copy(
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
    fun markSent(notes: Map<String, Map<String, Long>>, topics: Map<String, Map<String, Long>>) {
        if (notes.isNotEmpty()) _notes.update { l -> l.map { if (it.dirty && notes[it.uid] == it.fieldTimes) it.copy(dirty = false) else it } }
        if (topics.isNotEmpty()) _topics.update { l -> l.map { if (it.dirty && topics[it.uid] == it.fieldTimes) it.copy(dirty = false) else it } }
        if (notes.isNotEmpty() || topics.isNotEmpty()) scheduleSave(immediate = true)
    }

    // ---- Backups -----------------------------------------------------------

    /** Live notes and topics, for the backup file. */
    fun exportTo(o: JSONObject): JSONObject = o
        .put("notes", JSONArray().apply { live().forEach { put(it.toJson()) } })
        .put("topics", JSONArray().apply { _topics.value.filter { it.live }.forEach { put(it.toJson()) } })

    /** Brings notes and topics in from a backup. Ones already here are left as they are. Returns how many notes came in. */
    fun importFrom(o: JSONObject, now: Long = System.currentTimeMillis()): Int {
        val haveTopics = _topics.value.map { it.uid }.toSet()
        val haveNotes = _notes.value.map { it.uid }.toSet()
        val topics = o.optJSONArray("topics").objects().mapNotNull { Topic.fromJson(it) }.filter { it.uid !in haveTopics }
        val notes = o.optJSONArray("notes").objects().mapNotNull { Note.fromJson(it) }
            .filter { it.uid !in haveNotes && it.text.isNotBlank() }
        if (topics.isEmpty() && notes.isEmpty()) return 0
        _topics.update { it + topics.map { t -> fresh(t.copy(deletedAt = 0L), now) } }
        _notes.update { it + notes.map { n -> fresh(n.copy(deletedAt = 0L, updatedAt = maxOf(n.updatedAt, n.createdAt)), now) } }
        scheduleSave(immediate = true)
        return notes.size
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    // ---- Saving ------------------------------------------------------------

    private fun scheduleSave(immediate: Boolean = false) {
        if (dao == null) return
        saveJob?.cancel()
        saveJob = scope.launch {
            if (!immediate) delay(400)
            persist()
        }
    }

    /** Saves now without waiting, for when the app goes to the background. */
    fun flushAsync() {
        scope.launch { flush() }
    }

    suspend fun flush() {
        saveJob?.cancel()
        persist()
    }

    private suspend fun persist(): Unit = mutex.withLock {
        val d = dao ?: return@withLock
        val notes = _notes.value
        val topics = _topics.value
        val changedNotes = notes.filter { savedNotes[it.uid] != it }
        val changedTopics = topics.filter { savedTopics[it.uid] != it }
        if (changedNotes.isEmpty() && changedTopics.isEmpty()) return@withLock
        try {
            d.saveNotes(changedNotes.map { it.toEntity() }, changedTopics.map { it.toEntity() })
            savedNotes = savedNotes + changedNotes.associateBy { it.uid }
            savedTopics = savedTopics + changedTopics.associateBy { it.uid }
        } catch (e: Exception) {
            Log.e(TAG, "Save failed", e)
            scope.launch {
                delay(5_000)
                persist()
            }
        }
    }
}
