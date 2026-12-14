package com.jondude1.orbit.notes

import org.json.JSONArray
import org.json.JSONObject

/** Something to do that was written inside a note, e.g. "need to call the electrician". */
data class NoteTodo(val text: String, val done: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("text", text).put("done", done)

    companion object {
        fun fromJson(o: JSONObject): NoteTodo = NoteTodo(o.optString("text").trim(), o.optBoolean("done", false))

        fun listToText(list: List<NoteTodo>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromText(text: String?): List<NoteTodo> = listFromJson(runCatching { JSONArray(text ?: "[]") }.getOrNull())

        fun listFromJson(arr: JSONArray?): List<NoteTodo> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::fromJson) }
                .filter { it.text.isNotEmpty() }
        }
    }
}

/** How a topic got its name. Orbit only renames topics it named itself. */
enum class NameFrom {
    /** Picked from the words in its notes. */
    AUTO,

    /** Named by the Nexus hub when tidying. */
    AI,

    /** Typed by the person. Never changed for them. */
    YOU;

    companion object {
        fun from(s: String?): NameFrom = entries.firstOrNull { it.name == s } ?: AUTO
    }
}

/**
 * A quick note: whatever was on someone's mind, in their own words. Orbit
 * files it under a [Topic], links it to related ideas and pulls out anything
 * that reads like a to-do, so the person never has to organize it by hand.
 */
data class Note(
    val uid: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    /** When it was deleted (0 while it's live). Kept so the delete reaches every device. */
    val deletedAt: Long = 0L,
    /** The topic it's filed under, or "" while it isn't sorted yet. */
    val topicUid: String = "",
    /** True when the person chose the topic (or chose "no topic"); Orbit then leaves it alone. */
    val topicPinned: Boolean = false,
    /** Ideas (by sync id) this note is about. */
    val ideaUids: List<String> = emptyList(),
    /** Ideas the person unlinked; Orbit never links them again on its own. */
    val unlinkedUids: List<String> = emptyList(),
    val todos: List<NoteTodo> = emptyList(),
    /** "typed", "voice" or "shared". */
    val source: String = "typed",
    val fieldTimes: Map<String, Long> = emptyMap(),
    val dirty: Boolean = false,
) {
    val live: Boolean get() = deletedAt == 0L

    val sorted: Boolean get() = topicUid.isNotBlank()

    /** The first line, cut to a readable length. */
    val title: String
        get() {
            val first = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            return if (first.length <= 80) first else first.take(77).trimEnd() + "…"
        }

    val openTodos: List<NoteTodo> get() = todos.filterNot { it.done }

    fun syncFields(): JSONObject = JSONObject().apply {
        put("text", text)
        put("createdAt", createdAt)
        put("deleted", deletedAt)
        put("topicUid", topicUid)
        put("topicPinned", topicPinned)
        put("ideaUids", JSONArray(ideaUids))
        put("unlinkedUids", JSONArray(unlinkedUids))
        put("todos", JSONArray().apply { todos.forEach { put(it.toJson()) } })
        put("source", source)
    }

    /** For backups: the sync fields plus its id and last edit. */
    fun toJson(): JSONObject = syncFields().put("uid", uid).put("updatedAt", updatedAt)

    companion object {
        fun fromSync(uid: String, o: JSONObject, local: Note?): Note = Note(
            uid = uid,
            text = o.optString("text", local?.text.orEmpty()),
            createdAt = o.optLong("createdAt", local?.createdAt ?: 0L),
            updatedAt = o.optLong("updatedAt", local?.updatedAt ?: 0L),
            deletedAt = o.optLong("deleted", 0L),
            topicUid = o.optString("topicUid"),
            topicPinned = o.optBoolean("topicPinned", false),
            ideaUids = strings(o.optJSONArray("ideaUids")),
            unlinkedUids = strings(o.optJSONArray("unlinkedUids")),
            todos = NoteTodo.listFromJson(o.optJSONArray("todos")),
            source = o.optString("source").ifBlank { "typed" },
            fieldTimes = local?.fieldTimes ?: emptyMap(),
            dirty = local?.dirty ?: false,
        )

        fun fromJson(o: JSONObject): Note? {
            val uid = o.optString("uid").takeIf { it.isNotBlank() } ?: return null
            return fromSync(uid, o, null)
        }
    }
}

/** A group of notes about the same thing, made by Orbit or the person. */
data class Topic(
    val uid: String,
    val name: String,
    val nameFrom: NameFrom = NameFrom.AUTO,
    /** "What you've been thinking", written by the Nexus hub on request. */
    val summary: String = "",
    /** Which AI wrote the summary, e.g. "Nexus hub · qwen2.5". */
    val summaryFrom: String = "",
    val summaryAt: Long = 0L,
    /** The idea this topic was turned into, if any. */
    val ideaUid: String = "",
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val deletedAt: Long = 0L,
    val fieldTimes: Map<String, Long> = emptyMap(),
    val dirty: Boolean = false,
) {
    val live: Boolean get() = deletedAt == 0L

    fun syncFields(): JSONObject = JSONObject().apply {
        put("name", name)
        put("nameFrom", nameFrom.name)
        put("summary", summary)
        put("summaryFrom", summaryFrom)
        put("summaryAt", summaryAt)
        put("ideaUid", ideaUid)
        put("createdAt", createdAt)
        put("deleted", deletedAt)
    }

    fun toJson(): JSONObject = syncFields().put("uid", uid).put("updatedAt", updatedAt)

    companion object {
        fun fromSync(uid: String, o: JSONObject, local: Topic?): Topic = Topic(
            uid = uid,
            name = o.optString("name").ifBlank { local?.name ?: "Topic" },
            nameFrom = NameFrom.from(o.optString("nameFrom")),
            summary = o.optString("summary"),
            summaryFrom = o.optString("summaryFrom"),
            summaryAt = o.optLong("summaryAt", 0L),
            ideaUid = o.optString("ideaUid"),
            createdAt = o.optLong("createdAt", local?.createdAt ?: 0L),
            updatedAt = o.optLong("updatedAt", local?.updatedAt ?: 0L),
            deletedAt = o.optLong("deleted", 0L),
            fieldTimes = local?.fieldTimes ?: emptyMap(),
            dirty = local?.dirty ?: false,
        )

        fun fromJson(o: JSONObject): Topic? {
            val uid = o.optString("uid").takeIf { it.isNotBlank() } ?: return null
            return fromSync(uid, o, null)
        }
    }
}

internal fun strings(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }
}
