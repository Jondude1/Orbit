package com.jondude1.orbit.data.db

import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Media
import com.jondude1.orbit.data.Part
import com.jondude1.orbit.data.Room
import com.jondude1.orbit.data.Season
import com.jondude1.orbit.data.Size
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Step
import com.jondude1.orbit.data.SyncFields
import com.jondude1.orbit.data.Thing
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.house.Placed
import com.jondude1.orbit.house.RoomShape
import com.jondude1.orbit.house.Spot
import com.jondude1.orbit.notes.NameFrom
import com.jondude1.orbit.notes.Note
import com.jondude1.orbit.notes.NoteTodo
import com.jondude1.orbit.notes.Topic
import org.json.JSONArray

fun Thought.toStored(): StoredThought = StoredThought(
    thought = ThoughtEntity(
        id = id,
        text = text,
        kind = kind.name,
        spark = spark,
        status = status.name,
        nextStep = nextStep,
        notes = notes,
        tagsJson = JSONArray(tags).toString(),
        createdAt = createdAt,
        updatedAt = updatedAt,
        surfaceAt = surfaceAt,
        intervalDays = intervalDays,
        surfacedCount = surfacedCount,
        lastSurfacedAt = lastSurfacedAt,
        spec = spec,
        repoUrl = repoUrl,
        size = size.name,
        place = place,
        toolsJson = JSONArray(tools).toString(),
        printJson = JSONArray(toPrint).toString(),
        questionsJson = JSONArray(questions).toString(),
        aiSource = aiSource,
        restNote = restNote,
        restedAt = restedAt,
        season = season.name,
        repeatDays = repeatDays,
        lastDoneAt = lastDoneAt,
        uid = uid,
        roomUid = roomUid,
        system = system,
        author = author,
        fieldTimes = SyncFields.timesToJson(fieldTimes),
        dirty = dirty,
        placementsJson = Placed.listToText(placements),
    ),
    parts = parts.mapIndexed { i, p ->
        PartEntity(p.id, id, i, p.name, p.quantity, p.costCents, p.costDate, p.owned, p.store, p.suggested)
    },
    steps = steps.mapIndexed { i, s -> StepEntity(s.id, id, i, s.text, s.done, s.suggested) },
    media = photos.mapIndexed { i, m ->
        MediaEntity(m.id, id, i, m.fileName, m.mime, m.width, m.height, m.createdAt)
    },
)

fun StoredThought.toThought(): Thought {
    val t = thought
    fun list(json: String): List<String> {
        val arr = runCatching { JSONArray(json) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    }
    return Thought(
        id = t.id,
        text = t.text,
        kind = Kind.from(t.kind),
        spark = t.spark.coerceIn(1, 3),
        status = Status.from(t.status),
        nextStep = t.nextStep,
        notes = t.notes,
        tags = list(t.tagsJson),
        createdAt = t.createdAt,
        updatedAt = t.updatedAt,
        surfaceAt = t.surfaceAt,
        intervalDays = t.intervalDays,
        surfacedCount = t.surfacedCount,
        lastSurfacedAt = t.lastSurfacedAt,
        spec = t.spec,
        repoUrl = t.repoUrl,
        size = Size.from(t.size),
        place = t.place,
        parts = parts.sortedBy { it.position }
            .map { Part(it.id, it.name, it.quantity, it.costCents, it.costDate, it.owned, it.store, it.suggested) },
        steps = steps.sortedBy { it.position }.map { Step(it.id, it.text, it.done, it.suggested) },
        photos = media.sortedBy { it.position }
            .map { Media(it.id, it.fileName, it.mime, it.width, it.height, it.createdAt) },
        tools = list(t.toolsJson),
        toPrint = list(t.printJson),
        questions = list(t.questionsJson),
        aiSource = t.aiSource,
        restNote = t.restNote,
        restedAt = t.restedAt,
        season = Season.from(t.season),
        repeatDays = t.repeatDays,
        lastDoneAt = t.lastDoneAt,
        uid = t.uid,
        roomUid = t.roomUid,
        system = t.system,
        author = t.author,
        fieldTimes = SyncFields.timesFromJson(t.fieldTimes),
        dirty = t.dirty,
        placements = Placed.listFromText(t.placementsJson),
    )
}

fun Room.toEntity() =
    RoomEntity(uid, name, floor, notes, haAreaId, createdAt, updatedAt, deletedAt, SyncFields.timesToJson(fieldTimes), dirty, shape.toText())

fun RoomEntity.toRoom() =
    Room(uid, name, floor, notes, haAreaId, createdAt, updatedAt, deletedAt, SyncFields.timesFromJson(fieldTimes), dirty, RoomShape.fromText(shape))

fun Thing.toEntity() =
    ThingEntity(uid, name, roomUid, system, model, maker, notes, haDeviceId, createdAt, updatedAt, deletedAt, SyncFields.timesToJson(fieldTimes), dirty, spot?.toText().orEmpty())

fun ThingEntity.toThing() =
    Thing(uid, name, roomUid, system, model, maker, notes, haDeviceId, createdAt, updatedAt, deletedAt, SyncFields.timesFromJson(fieldTimes), dirty, Spot.fromText(spot))

private fun uidList(json: String): List<String> {
    val arr = runCatching { JSONArray(json) }.getOrDefault(JSONArray())
    return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
}

fun Note.toEntity() = NoteEntity(
    uid = uid,
    text = text,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    topicUid = topicUid,
    topicPinned = topicPinned,
    ideaUids = JSONArray(ideaUids).toString(),
    unlinkedUids = JSONArray(unlinkedUids).toString(),
    todos = NoteTodo.listToText(todos),
    source = source,
    fieldTimes = SyncFields.timesToJson(fieldTimes),
    dirty = dirty,
)

fun NoteEntity.toNote() = Note(
    uid = uid,
    text = text,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    topicUid = topicUid,
    topicPinned = topicPinned,
    ideaUids = uidList(ideaUids),
    unlinkedUids = uidList(unlinkedUids),
    todos = NoteTodo.listFromText(todos),
    source = source,
    fieldTimes = SyncFields.timesFromJson(fieldTimes),
    dirty = dirty,
)

fun Topic.toEntity() = TopicEntity(
    uid, name, nameFrom.name, summary, summaryFrom, summaryAt, ideaUid, createdAt, updatedAt, deletedAt,
    SyncFields.timesToJson(fieldTimes), dirty,
)

fun TopicEntity.toTopic() = Topic(
    uid = uid,
    name = name,
    nameFrom = NameFrom.from(nameFrom),
    summary = summary,
    summaryFrom = summaryFrom,
    summaryAt = summaryAt,
    ideaUid = ideaUid,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    fieldTimes = SyncFields.timesFromJson(fieldTimes),
    dirty = dirty,
)
