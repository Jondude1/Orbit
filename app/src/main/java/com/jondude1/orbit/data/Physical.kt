package com.jondude1.orbit.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** How far an idea has grown: one line, a filled-in card, or a full project. */
enum class Size(val label: String) {
    SPARK("Spark"),
    EXPANDED("Expanded"),
    PROJECT("Project");

    companion object {
        fun from(s: String?): Size = entries.firstOrNull { it.name == s } ?: SPARK
    }
}

fun newId(): String = UUID.randomUUID().toString()

/** Something an idea needs. Cost is an estimate in cents, dated when it was set. */
data class Part(
    val id: String = newId(),
    val name: String,
    val quantity: Int = 1,
    val costCents: Long? = null,
    val costDate: Long = 0L,
    val owned: Boolean = false,
    val store: String = "",
) {
    /** What's left to spend on this part (zero when owned or unpriced). */
    val toBuyCents: Long get() = if (owned) 0L else (costCents ?: 0L) * quantity.coerceAtLeast(0)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("quantity", quantity)
        if (costCents != null) put("costCents", costCents)
        put("costDate", costDate)
        put("owned", owned)
        put("store", store)
    }

    companion object {
        fun fromJson(o: JSONObject) = Part(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name"),
            quantity = o.optInt("quantity", 1).coerceAtLeast(0),
            costCents = if (o.has("costCents") && !o.isNull("costCents")) o.optLong("costCents") else null,
            costDate = o.optLong("costDate", 0L),
            owned = o.optBoolean("owned", false),
            store = o.optString("store"),
        )
    }
}

/** One step of a physical idea's plan. */
data class Step(
    val id: String = newId(),
    val text: String,
    val done: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("text", text).put("done", done)

    companion object {
        fun fromJson(o: JSONObject) = Step(
            id = o.optString("id").ifBlank { newId() },
            text = o.optString("text"),
            done = o.optBoolean("done", false),
        )
    }
}

/** A photo (or later a sketch or scan) kept as a file in app storage. */
data class Media(
    val id: String = newId(),
    /** File name inside the app's media folder. */
    val fileName: String,
    val mime: String = "image/jpeg",
    val width: Int = 0,
    val height: Int = 0,
    val createdAt: Long,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fileName", fileName)
        put("mime", mime)
        put("width", width)
        put("height", height)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Media(
            id = o.optString("id").ifBlank { newId() },
            fileName = o.optString("fileName"),
            mime = o.optString("mime", "image/jpeg"),
            width = o.optInt("width"),
            height = o.optInt("height"),
            createdAt = o.optLong("createdAt", 0L),
        )
    }
}

object Money {
    /** "$1,234.50" style text for cents, or "" when unknown. */
    fun text(cents: Long?): String {
        if (cents == null) return ""
        val dollars = cents / 100.0
        return if (cents % 100 == 0L) String.format(Locale.US, "$%,d", cents / 100)
        else String.format(Locale.US, "$%,.2f", dollars)
    }

    /** Parses what a person types ("12", "$12.50", "1,200") into cents, or null. */
    fun parse(input: String): Long? {
        val s = input.trim().removePrefix("$").replace(",", "").trim()
        if (s.isEmpty()) return null
        val v = s.toBigDecimalOrNull() ?: return null
        if (v.signum() < 0) return null
        return v.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
    }
}

internal fun <T> JSONArray?.mapObjects(block: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { i -> optJSONObject(i)?.let(block) }
}
