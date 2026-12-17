package com.jondude1.orbit.data

import com.jondude1.orbit.house.Placed
import org.json.JSONArray
import org.json.JSONObject

enum class Kind(val label: String, val physical: Boolean = false) {
    APP("App idea"),
    PROJECT("Project"),
    THOUGHT("Thought"),
    LEARN("Learn"),

    /** A change to the home. */
    HOUSE("House", physical = true),

    /** Something to make, often 3D printed. */
    BUILD("Build", physical = true),

    /** A repair or a maintenance job. */
    FIX("Fix", physical = true),

    /** Something to buy. */
    GEAR("Gear", physical = true);

    companion object {
        fun from(s: String?): Kind = entries.firstOrNull { it.name == s } ?: THOUGHT
    }
}

enum class Status(val label: String) {
    INBOX("New"),
    ORBITING("Orbiting"),
    ACTIVE("In motion"),
    DONE("Done"),
    RELEASED("Let go"),

    /** A fine idea, just not for this house or this spot. */
    NOT_HERE("Not here");

    companion object {
        fun from(s: String?): Status = entries.firstOrNull { it.name == s } ?: INBOX
    }
}

/**
 * One captured thought. Everything about when it comes back lives here:
 * [surfaceAt] is the next time it shows up in review, [intervalDays] is how
 * far apart its returns are currently spaced.
 */
data class Thought(
    val id: Long,
    val text: String,
    val kind: Kind = Kind.THOUGHT,
    val spark: Int = 1,
    val status: Status = Status.INBOX,
    val nextStep: String = "",
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long,
    val surfaceAt: Long,
    val intervalDays: Int = 1,
    val surfacedCount: Int = 0,
    val lastSurfacedAt: Long = 0L,
    /** AI-written one-page spec (markdown), made from the Build panel. */
    val spec: String = "",
    /** GitHub repo created for this idea, if any. */
    val repoUrl: String = "",
    // ---- Physical side (only shown for physical kinds) ----
    val size: Size = Size.SPARK,
    /** Where in the house it goes, in the person's words (a room page link comes later). */
    val place: String = "",
    val parts: List<Part> = emptyList(),
    val steps: List<Step> = emptyList(),
    val photos: List<Media> = emptyList(),
    /** Tools the job needs (from Expand or typed). */
    val tools: List<String> = emptyList(),
    /** Things worth 3D printing for it. */
    val toPrint: List<String> = emptyList(),
    /** What AI couldn't answer and wants the person to decide. */
    val questions: List<String> = emptyList(),
    /** Which AI last filled the card in, e.g. "Nexus · qwen2.5" or "Claude". */
    val aiSource: String = "",
    /** The one line on why it was finished, let go or put aside. */
    val restNote: String = "",
    val restedAt: Long = 0L,
    /** Comes back when this season starts. */
    val season: Season = Season.NONE,
    /** Maintenance: after it's done, come back this many days later (0 = once). */
    val repeatDays: Int = 0,
    val lastDoneAt: Long = 0L,
    // ---- The house and sync (database version 3) ----
    /** The same idea's id on every device. Set by the store when blank. */
    val uid: String = "",
    /** The room it belongs to, if any. */
    val roomUid: String = "",
    /** The house system it belongs to ([HouseSystem] name), if any. */
    val system: String = "",
    /** Who added it when it wasn't you, e.g. "Jenna". */
    val author: String = "",
    /** When each synced field was last set on this device. Not part of backups. */
    val fieldTimes: Map<String, Long> = emptyMap(),
    /** Changed here since the last sync. */
    val dirty: Boolean = false,
    // ---- The measured model (database version 4) ----
    /** Objects this idea puts into rooms, at real size. */
    val placements: List<Placed> = emptyList(),
) {
    val title: String
        get() = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    val body: String
        get() {
            val lines = text.lines()
            val first = lines.indexOfFirst { it.isNotBlank() }
            return if (first < 0) "" else lines.drop(first + 1).joinToString("\n").trim()
        }

    /** Money still to spend on parts not owned yet, in cents. */
    val toBuyCents: Long get() = parts.sumOf { it.toBuyCents }

    /** True when any part has a cost, so a total means something. */
    val hasCosts: Boolean get() = parts.any { it.costCents != null }

    val stepsDone: Int get() = steps.count { it.done }

    /** True when the card has anything on its physical side worth showing. */
    val hasPhysical: Boolean
        get() = kind.physical || place.isNotBlank() || parts.isNotEmpty() || steps.isNotEmpty() || photos.isNotEmpty()

    /** True for upkeep that comes back after it's done, like a furnace filter. */
    val repeats: Boolean get() = repeatDays > 0

    /** AI additions still waiting to be accepted. */
    val suggestionCount: Int get() = parts.count { it.suggested } + steps.count { it.suggested }

    val isOpen: Boolean
        get() = status == Status.INBOX || status == Status.ORBITING || status == Status.ACTIVE

    /** Pinned ideas stay at the top of Home. Kept as a reserved tag so it syncs with no database change. */
    val pinned: Boolean get() = tags.any { it.equals(PIN_TAG, ignoreCase = true) }

    /** The tags a person typed, without the reserved pin tag. */
    val visibleTags: List<String> get() = tags.filterNot { it.equals(PIN_TAG, ignoreCase = true) }

    /** The same idea pinned or not, keeping every other tag as it was. */
    fun withPinned(on: Boolean): Thought = copy(tags = if (on) visibleTags + PIN_TAG else visibleTags)

    /** New typed tags, keeping the pin as it was. */
    fun withVisibleTags(typed: List<String>): Thought {
        val clean = typed.map(String::trim).filter { it.isNotEmpty() && !it.equals(PIN_TAG, ignoreCase = true) }
        return copy(tags = if (pinned) clean + PIN_TAG else clean)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("text", text)
        put("kind", kind.name)
        put("spark", spark)
        put("status", status.name)
        put("nextStep", nextStep)
        put("notes", notes)
        put("tags", JSONArray(tags))
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("surfaceAt", surfaceAt)
        put("intervalDays", intervalDays)
        put("surfacedCount", surfacedCount)
        put("lastSurfacedAt", lastSurfacedAt)
        put("spec", spec)
        put("repoUrl", repoUrl)
        put("size", size.name)
        put("place", place)
        put("parts", JSONArray().apply { parts.forEach { put(it.toJson()) } })
        put("steps", JSONArray().apply { steps.forEach { put(it.toJson()) } })
        put("photos", JSONArray().apply { photos.forEach { put(it.toJson()) } })
        put("tools", JSONArray(tools))
        put("toPrint", JSONArray(toPrint))
        put("questions", JSONArray(questions))
        put("aiSource", aiSource)
        put("restNote", restNote)
        put("restedAt", restedAt)
        put("season", season.name)
        put("repeatDays", repeatDays)
        put("lastDoneAt", lastDoneAt)
        put("uid", uid)
        put("roomUid", roomUid)
        put("system", system)
        put("author", author)
        put("placements", JSONArray().apply { placements.forEach { put(it.toJson()) } })
    }

    /** The fields that travel between devices: everything in a backup except this device's own id. */
    fun syncFields(): JSONObject = toJson().apply {
        remove("id")
        remove("uid")
        put("deleted", 0)
    }

    companion object {
        /** The reserved tag behind [pinned]. */
        const val PIN_TAG = "pinned"

        fun fromJson(o: JSONObject): Thought {
            val tagsArr = o.optJSONArray("tags")
            val tags = buildList {
                if (tagsArr != null) for (i in 0 until tagsArr.length()) add(tagsArr.optString(i))
            }.filter { it.isNotBlank() }
            val now = System.currentTimeMillis()
            return Thought(
                id = o.getLong("id"),
                text = o.optString("text"),
                kind = Kind.from(o.optString("kind")),
                spark = o.optInt("spark", 1).coerceIn(1, 3),
                status = Status.from(o.optString("status")),
                nextStep = o.optString("nextStep"),
                notes = o.optString("notes"),
                tags = tags,
                createdAt = o.optLong("createdAt", now),
                updatedAt = o.optLong("updatedAt", now),
                surfaceAt = o.optLong("surfaceAt", now),
                intervalDays = o.optInt("intervalDays", 1),
                surfacedCount = o.optInt("surfacedCount", 0),
                lastSurfacedAt = o.optLong("lastSurfacedAt", 0L),
                spec = o.optString("spec"),
                repoUrl = o.optString("repoUrl"),
                size = Size.from(o.optString("size")),
                place = o.optString("place"),
                parts = o.optJSONArray("parts").mapObjects(Part::fromJson),
                steps = o.optJSONArray("steps").mapObjects(Step::fromJson),
                photos = o.optJSONArray("photos").mapObjects(Media::fromJson).filter { it.fileName.isNotBlank() },
                tools = o.optJSONArray("tools").strings(),
                toPrint = o.optJSONArray("toPrint").strings(),
                questions = o.optJSONArray("questions").strings(),
                aiSource = o.optString("aiSource"),
                restNote = o.optString("restNote"),
                restedAt = o.optLong("restedAt", 0L),
                season = Season.from(o.optString("season")),
                repeatDays = o.optInt("repeatDays", 0).coerceAtLeast(0),
                lastDoneAt = o.optLong("lastDoneAt", 0L),
                uid = o.optString("uid"),
                roomUid = o.optString("roomUid"),
                system = o.optString("system"),
                author = o.optString("author"),
                placements = Placed.listFromJson(o.optJSONArray("placements")),
            )
        }
    }
}
