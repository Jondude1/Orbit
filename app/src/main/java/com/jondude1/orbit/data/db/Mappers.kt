package com.jondude1.orbit.data.db

import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Media
import com.jondude1.orbit.data.Part
import com.jondude1.orbit.data.Size
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Step
import com.jondude1.orbit.data.Thought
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
    ),
    parts = parts.mapIndexed { i, p ->
        PartEntity(p.id, id, i, p.name, p.quantity, p.costCents, p.costDate, p.owned, p.store)
    },
    steps = steps.mapIndexed { i, s -> StepEntity(s.id, id, i, s.text, s.done) },
    media = photos.mapIndexed { i, m ->
        MediaEntity(m.id, id, i, m.fileName, m.mime, m.width, m.height, m.createdAt)
    },
)

fun StoredThought.toThought(): Thought {
    val t = thought
    val tagsArr = runCatching { JSONArray(t.tagsJson) }.getOrDefault(JSONArray())
    return Thought(
        id = t.id,
        text = t.text,
        kind = Kind.from(t.kind),
        spark = t.spark.coerceIn(1, 3),
        status = Status.from(t.status),
        nextStep = t.nextStep,
        notes = t.notes,
        tags = (0 until tagsArr.length()).map { tagsArr.optString(it) }.filter { it.isNotBlank() },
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
            .map { Part(it.id, it.name, it.quantity, it.costCents, it.costDate, it.owned, it.store) },
        steps = steps.sortedBy { it.position }.map { Step(it.id, it.text, it.done) },
        photos = media.sortedBy { it.position }
            .map { Media(it.id, it.fileName, it.mime, it.width, it.height, it.createdAt) },
    )
}
