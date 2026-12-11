package com.jondude1.orbit.house

import com.jondude1.orbit.data.newId
import org.json.JSONArray
import org.json.JSONObject

/** What shape an idea takes in the room. */
enum class PlacedShape(val label: String) {
    /** A shelf, a cabinet, a sensor: something with width, depth and height. */
    BOX("Box"),

    /** A wire run, a pipe, an LED strip. */
    LINE("Line"),

    /** A garden bed, a work zone, a rug. */
    AREA("Area");

    companion object {
        fun from(s: String?): PlacedShape = entries.firstOrNull { it.name == s } ?: BOX
    }
}

/** What a placed thing does around it, drawn in the model and checked. */
enum class Effect(val label: String, val spread: Double, val range: Double) {
    NONE("Nothing around it", 0.0, 0.0),
    CAMERA("Camera view", 110.0, 240.0),
    MOTION("Motion sensor", 100.0, 216.0),
    MMWAVE("Presence sensor (mmWave)", 120.0, 192.0),
    LIGHT("Light", 120.0, 144.0),
    ZIGBEE("Zigbee device", 360.0, 0.0),
    ZIGBEE_ROUTER("Zigbee router", 360.0, 0.0);

    val hasCone: Boolean get() = this == CAMERA || this == MOTION || this == MMWAVE || this == LIGHT

    companion object {
        fun from(s: String?): Effect = entries.firstOrNull { it.name == s } ?: NONE
    }
}

enum class Call(val label: String) {
    YES("Yes"),
    MAYBE("Maybe"),
    NO("No");

    companion object {
        fun from(s: String?): Call? = entries.firstOrNull { it.name.equals(s?.trim(), ignoreCase = true) }
    }
}

/**
 * The call on a placed idea: yes, maybe or no, with the one reason that
 * matters most. [checksKey] ties it to the measured checks it was made from,
 * so once the object moves the old call is known to be out of date.
 */
data class Verdict(
    val call: Call,
    val reason: String,
    val source: String = "",
    val checksKey: String = "",
    val at: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("call", call.name).put("reason", reason).put("source", source).put("checksKey", checksKey).put("at", at)

    companion object {
        fun fromJson(o: JSONObject?): Verdict? {
            if (o == null) return null
            val call = Call.from(o.optString("call")) ?: return null
            return Verdict(call, o.optString("reason"), o.optString("source"), o.optString("checksKey"), o.optLong("at"))
        }
    }
}

/**
 * One object an idea puts into a room, at real size. A box sits at [at]
 * (its middle), [w] wide, [d] deep and [h] tall, [z] above the floor, turned
 * [turn] degrees; its front faces along its depth. A line or an area uses
 * [points] instead.
 */
data class Placed(
    val id: String = newId(),
    val roomUid: String,
    val name: String = "",
    val shape: PlacedShape = PlacedShape.BOX,
    val at: Pt = Pt.ZERO,
    val w: Double = 24.0,
    val d: Double = 12.0,
    val h: Double = 36.0,
    val z: Double = 0.0,
    val turn: Double = 0.0,
    val points: List<Pt> = emptyList(),
    val effect: Effect = Effect.NONE,
    /** How far its effect reaches, in inches (sensors, cameras, lights). */
    val range: Double = effect.range,
    /** How wide its effect fans out, in degrees. */
    val spread: Double = effect.spread,
    val needsPower: Boolean = false,
    /** How far its cord or wire reaches to an outlet, in inches. */
    val cord: Double = 72.0,
    /** Room it needs in front to use it (a drawer, a door, standing room), in inches. */
    val front: Double = 0.0,
    val verdict: Verdict? = null,
) {
    /** The floor it takes up. */
    fun footprint(): List<Pt> = when (shape) {
        PlacedShape.BOX -> Geo.rect(at, w, d, turn)
        PlacedShape.AREA -> points
        PlacedShape.LINE -> emptyList()
    }

    /** The way it faces: out from its front. */
    val facing: Double get() = turn + 90.0

    /** The strip in front of it that has to stay clear, or null when it needs none. */
    fun frontArea(): List<Pt>? {
        if (shape != PlacedShape.BOX || front <= 0) return null
        val fwd = Pt(0.0, 1.0).rotated(turn)
        val c = at + fwd * (d / 2 + front / 2)
        return Geo.rect(c, w, front, turn)
    }

    /** Where its effect starts: the front middle of a box, or the start of a line. */
    val source: Pt
        get() = when (shape) {
            PlacedShape.BOX -> at + Pt(0.0, 1.0).rotated(turn) * (d / 2)
            PlacedShape.LINE -> points.firstOrNull() ?: at
            PlacedShape.AREA -> if (points.size >= 3) Geo.centroid(points) else at
        }

    /** The floor its effect covers (a sensor's fan), or null. */
    fun effectArea(): List<Pt>? =
        if (effect.hasCone && range > 0) Geo.sector(source, facing, spread.coerceIn(1.0, 360.0), range) else null

    val top: Double get() = z + h

    /** Where it is, as a point to measure from. */
    val center: Pt
        get() = when (shape) {
            PlacedShape.BOX -> at
            PlacedShape.LINE -> if (points.isEmpty()) at else points[points.size / 2]
            PlacedShape.AREA -> if (points.size >= 3) Geo.centroid(points) else at
        }

    /** The same object moved so its middle lands on [p]. */
    fun movedTo(p: Pt): Placed {
        val delta = p - center
        return copy(at = at + delta, points = points.map { it + delta })
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("roomUid", roomUid)
        put("name", name)
        put("shape", shape.name)
        put("x", at.x)
        put("y", at.y)
        put("w", w)
        put("d", d)
        put("h", h)
        put("z", z)
        put("turn", turn)
        put("points", JSONArray().apply { points.forEach { put(JSONArray().put(it.x).put(it.y)) } })
        put("effect", effect.name)
        put("range", range)
        put("spread", spread)
        put("needsPower", needsPower)
        put("cord", cord)
        put("front", front)
        verdict?.let { put("verdict", it.toJson()) }
    }

    companion object {
        fun fromJson(o: JSONObject): Placed {
            val effect = Effect.from(o.optString("effect"))
            return Placed(
                id = o.optString("id").ifBlank { newId() },
                roomUid = o.optString("roomUid"),
                name = o.optString("name"),
                shape = PlacedShape.from(o.optString("shape")),
                at = Pt(o.optDouble("x", 0.0).finiteOr(0.0), o.optDouble("y", 0.0).finiteOr(0.0)),
                w = o.optDouble("w", 24.0).finiteOr(24.0).coerceAtLeast(0.5),
                d = o.optDouble("d", 12.0).finiteOr(12.0).coerceAtLeast(0.5),
                h = o.optDouble("h", 36.0).finiteOr(36.0).coerceAtLeast(0.0),
                z = o.optDouble("z", 0.0).finiteOr(0.0).coerceAtLeast(0.0),
                turn = o.optDouble("turn", 0.0).finiteOr(0.0),
                points = o.optJSONArray("points")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONArray(it)?.toPt() } } ?: emptyList(),
                effect = effect,
                range = o.optDouble("range", effect.range).finiteOr(effect.range).coerceAtLeast(0.0),
                spread = o.optDouble("spread", effect.spread).finiteOr(effect.spread).coerceIn(0.0, 360.0),
                needsPower = o.optBoolean("needsPower", false),
                cord = o.optDouble("cord", 72.0).finiteOr(72.0).coerceAtLeast(0.0),
                front = o.optDouble("front", 0.0).finiteOr(0.0).coerceAtLeast(0.0),
                verdict = Verdict.fromJson(o.optJSONObject("verdict")),
            )
        }

        fun listToText(list: List<Placed>): String =
            if (list.isEmpty()) "[]" else JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromText(s: String?): List<Placed> {
            val arr = runCatching { JSONArray(s ?: "[]") }.getOrDefault(JSONArray())
            return arr.objects().map(::fromJson)
        }

        fun listFromJson(arr: JSONArray?): List<Placed> = arr.objects().map(::fromJson)

        /** A starting object for a new idea, sized by what it sounds like. */
        fun starter(roomUid: String, name: String, at: Pt): Placed {
            val n = name.lowercase()
            fun has(vararg words: String) = words.any { it in n }
            return when {
                has("camera", "doorbell") -> Placed(roomUid = roomUid, name = name, at = at, w = 4.0, d = 4.0, h = 4.0, z = 84.0, effect = Effect.CAMERA, needsPower = true, cord = 120.0)
                has("mmwave", "presence") -> Placed(roomUid = roomUid, name = name, at = at, w = 3.0, d = 2.0, h = 3.0, z = 72.0, effect = Effect.MMWAVE, needsPower = true, cord = 72.0)
                has("motion", "sensor", "pir") -> Placed(roomUid = roomUid, name = name, at = at, w = 2.5, d = 1.5, h = 2.5, z = 84.0, effect = Effect.MOTION)
                has("light", "lamp", "led") -> Placed(roomUid = roomUid, name = name, at = at, w = 10.0, d = 10.0, h = 12.0, z = 0.0, effect = Effect.LIGHT, needsPower = true)
                has("shelf", "shelves", "bookcase") -> Placed(roomUid = roomUid, name = name, at = at, w = 36.0, d = 12.0, h = 72.0, front = 24.0)
                has("cabinet", "dresser", "drawer") -> Placed(roomUid = roomUid, name = name, at = at, w = 36.0, d = 20.0, h = 34.0, front = 30.0)
                has("desk", "table", "bench", "workbench") -> Placed(roomUid = roomUid, name = name, at = at, w = 60.0, d = 30.0, h = 30.0, front = 36.0)
                has("tv", "television", "monitor") -> Placed(roomUid = roomUid, name = name, at = at, w = 57.0, d = 3.0, h = 33.0, z = 30.0, needsPower = true, front = 72.0)
                has("couch", "sofa") -> Placed(roomUid = roomUid, name = name, at = at, w = 84.0, d = 36.0, h = 34.0, front = 18.0)
                has("speaker", "hub", "router") -> Placed(roomUid = roomUid, name = name, at = at, w = 5.0, d = 5.0, h = 6.0, z = 30.0, needsPower = true, effect = if (has("zigbee", "router", "hub")) Effect.ZIGBEE_ROUTER else Effect.NONE)
                else -> Placed(roomUid = roomUid, name = name, at = at)
            }
        }
    }
}

/**
 * Where something already in the house stands in its room, and how big it is,
 * so new ideas are checked against it. [router] marks a mains-powered Zigbee
 * device that relays for others.
 */
data class Spot(
    val at: Pt,
    val w: Double = 24.0,
    val d: Double = 24.0,
    val h: Double = 30.0,
    val z: Double = 0.0,
    val turn: Double = 0.0,
    val router: Boolean = false,
) {
    fun footprint(): List<Pt> = Geo.rect(at, w, d, turn)
    val top: Double get() = z + h

    fun toText(): String = JSONObject()
        .put("x", at.x).put("y", at.y).put("w", w).put("d", d).put("h", h).put("z", z).put("turn", turn).put("router", router)
        .toString()

    companion object {
        fun fromText(s: String?): Spot? {
            if (s.isNullOrBlank()) return null
            val o = runCatching { JSONObject(s) }.getOrNull() ?: return null
            if (!o.has("x") || !o.has("y")) return null
            return Spot(
                at = Pt(o.optDouble("x", 0.0).finiteOr(0.0), o.optDouble("y", 0.0).finiteOr(0.0)),
                w = o.optDouble("w", 24.0).finiteOr(24.0).coerceAtLeast(0.5),
                d = o.optDouble("d", 24.0).finiteOr(24.0).coerceAtLeast(0.5),
                h = o.optDouble("h", 30.0).finiteOr(30.0).coerceAtLeast(0.0),
                z = o.optDouble("z", 0.0).finiteOr(0.0).coerceAtLeast(0.0),
                turn = o.optDouble("turn", 0.0).finiteOr(0.0),
                router = o.optBoolean("router", false),
            )
        }
    }
}
