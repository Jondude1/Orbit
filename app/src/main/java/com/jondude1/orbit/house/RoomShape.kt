package com.jondude1.orbit.house

import com.jondude1.orbit.data.newId
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/** Ways through a wall. */
enum class OpeningKind(val label: String, val width: Double, val height: Double, val sill: Double) {
    DOOR("Door", 32.0, 80.0, 0.0),
    WINDOW("Window", 36.0, 48.0, 30.0),
    OPENING("Open doorway", 36.0, 80.0, 0.0);

    companion object {
        fun from(s: String?): OpeningKind = entries.firstOrNull { it.name == s } ?: DOOR
    }
}

/** Which way a door swings: which end of the opening its hinge is on, and into the room or out of it. */
enum class Swing(val label: String) {
    NONE("Doesn't swing"),
    IN_LEFT("Into the room, hinge left"),
    IN_RIGHT("Into the room, hinge right"),
    OUT("Out of the room");

    companion object {
        fun from(s: String?): Swing = entries.firstOrNull { it.name == s } ?: NONE
    }
}

/** A door, window or open doorway, placed on one wall of a room. */
data class Opening(
    val id: String = newId(),
    val kind: OpeningKind = OpeningKind.DOOR,
    /** Which wall: the side from corner [wall] to the next corner. */
    val wall: Int,
    /** Inches from that wall's starting corner to the middle of the opening. */
    val along: Double,
    val width: Double = kind.width,
    val height: Double = kind.height,
    /** Height of the bottom edge above the floor (a window's sill). */
    val sill: Double = kind.sill,
    val swing: Swing = if (kind == OpeningKind.DOOR) Swing.IN_LEFT else Swing.NONE,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind.name).put("wall", wall).put("along", along)
        .put("width", width).put("height", height).put("sill", sill).put("swing", swing.name)

    companion object {
        fun fromJson(o: JSONObject): Opening {
            val kind = OpeningKind.from(o.optString("kind"))
            return Opening(
                id = o.optString("id").ifBlank { newId() },
                kind = kind,
                wall = o.optInt("wall", 0),
                along = o.optDouble("along", 0.0).finiteOr(0.0),
                width = o.optDouble("width", kind.width).finiteOr(kind.width).coerceAtLeast(1.0),
                height = o.optDouble("height", kind.height).finiteOr(kind.height).coerceAtLeast(1.0),
                sill = o.optDouble("sill", kind.sill).finiteOr(kind.sill).coerceAtLeast(0.0),
                swing = Swing.from(o.optString("swing")),
            )
        }
    }
}

/** Fixed things on the walls or ceiling that ideas care about. */
enum class FixtureKind(val label: String, val height: Double) {
    OUTLET("Outlet", 14.0),
    SWITCH("Light switch", 48.0),
    VENT("Vent", 6.0),
    RADIATOR("Radiator or baseboard heat", 0.0),
    LIGHT("Ceiling light", -1.0),
    DATA("Network jack", 14.0);

    companion object {
        fun from(s: String?): FixtureKind = entries.firstOrNull { it.name == s } ?: OUTLET
    }
}

/** An outlet, switch, vent or the like, at a point in the room ([at]) and a height ([z]) above the floor. */
data class Fixture(
    val id: String = newId(),
    val kind: FixtureKind = FixtureKind.OUTLET,
    val at: Pt,
    val z: Double = kind.height,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind.name).put("x", at.x).put("y", at.y).put("z", z)

    companion object {
        fun fromJson(o: JSONObject): Fixture {
            val kind = FixtureKind.from(o.optString("kind"))
            return Fixture(
                id = o.optString("id").ifBlank { newId() },
                kind = kind,
                at = Pt(o.optDouble("x", 0.0).finiteOr(0.0), o.optDouble("y", 0.0).finiteOr(0.0)),
                z = o.optDouble("z", kind.height).finiteOr(kind.height),
            )
        }
    }
}

/** How a room's size was found, so the model can say how far to trust it. */
enum class Measured(val label: String) {
    TYPED("Typed in"),
    SCANNED("Scanned with the phone"),
    TAPED("Checked with a tape");

    companion object {
        fun from(s: String?): Measured = entries.firstOrNull { it.name == s } ?: TYPED
    }
}

/**
 * The measured shape of a room: its outline (corners in order, in inches),
 * its ceiling height, the doors and windows in its walls and the outlets and
 * vents around it. [origin] and [turn] place the room on its floor's plan, so
 * joined rooms line up.
 */
data class RoomShape(
    val outline: List<Pt> = emptyList(),
    val ceiling: Double = 96.0,
    val openings: List<Opening> = emptyList(),
    val fixtures: List<Fixture> = emptyList(),
    val origin: Pt = Pt.ZERO,
    /** Degrees the room is turned on its floor's plan. */
    val turn: Double = 0.0,
    val measured: Measured = Measured.TYPED,
) {
    val hasOutline: Boolean get() = outline.size >= 3 && Geo.area(outline) > 1.0

    val walls: List<Seg> get() = Geo.edges(outline)

    val area: Double get() = Geo.area(outline)

    /** The wall's direction pointing into the room. */
    fun inward(wall: Int): Pt {
        val w = walls.getOrNull(wall) ?: return Pt.ZERO
        return if (Geo.signedArea(outline) > 0) w.dir.rotated(90.0) else w.dir.rotated(-90.0)
    }

    /** The middle of an opening, on its wall. */
    fun center(o: Opening): Pt? {
        val w = walls.getOrNull(o.wall) ?: return null
        return w.a + w.dir * o.along.coerceIn(0.0, w.length)
    }

    /** The two ends of an opening along its wall. */
    fun ends(o: Opening): Seg? {
        val w = walls.getOrNull(o.wall) ?: return null
        val half = o.width / 2
        val c = o.along.coerceIn(0.0, w.length)
        return Seg(w.a + w.dir * max(0.0, c - half), w.a + w.dir * min(w.length, c + half))
    }

    /** The floor a door sweeps inside this room, or null when it doesn't swing in. */
    fun swingArea(o: Opening): List<Pt>? {
        if (o.kind != OpeningKind.DOOR) return null
        val e = ends(o) ?: return null
        val inDir = inward(o.wall).angle
        return when (o.swing) {
            Swing.IN_LEFT -> Geo.swing(e.a, (e.b - e.a).angle, inDir, e.length)
            Swing.IN_RIGHT -> Geo.swing(e.b, (e.a - e.b).angle, inDir, e.length)
            else -> null
        }
    }

    /** The floor just inside a door or doorway that has to stay clear to walk through ([depth] deep). */
    fun passage(o: Opening, depth: Double = 30.0): List<Pt>? {
        if (o.kind == OpeningKind.WINDOW) return null
        val e = ends(o) ?: return null
        val n = inward(o.wall) * depth
        return listOf(e.a, e.b, e.b + n, e.a + n)
    }

    /** Puts a point dropped near a wall onto that wall. Returns the wall and the distance along it. */
    fun snap(p: Pt): Pair<Int, Double>? {
        val w = walls
        if (w.isEmpty()) return null
        val i = w.indices.minByOrNull { w[it].distTo(p) } ?: return null
        return i to w[i].along(p)
    }

    /** This room's point [p] on its floor's plan. */
    fun toFloor(p: Pt): Pt = origin + p.rotated(turn)

    /** A point on the floor's plan, in this room's own measurements. */
    fun fromFloor(p: Pt): Pt = (p - origin).rotated(-turn)

    /** Moves every corner, opening and fixture so the first corner is at 0,0 and the room sits in positive space. */
    fun normalized(): RoomShape {
        if (outline.isEmpty()) return this
        val (lo, _) = Geo.bounds(outline)
        if (lo.x == 0.0 && lo.y == 0.0) return this
        return copy(
            outline = outline.map { it - lo },
            fixtures = fixtures.map { it.copy(at = it.at - lo) },
            origin = origin + lo.rotated(turn),
        )
    }

    /**
     * New corners, with openings kept on the wall they were on as long as that
     * wall still exists, and pulled back inside its length.
     */
    fun withOutline(points: List<Pt>): RoomShape {
        val fresh = copy(outline = points)
        val w = fresh.walls
        return fresh.copy(openings = openings.filter { it.wall in w.indices }.map { it.copy(along = it.along.coerceIn(0.0, w[it.wall].length)) })
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("outline", JSONArray().apply { outline.forEach { put(JSONArray().put(it.x).put(it.y)) } })
        put("ceiling", ceiling)
        put("openings", JSONArray().apply { openings.forEach { put(it.toJson()) } })
        put("fixtures", JSONArray().apply { fixtures.forEach { put(it.toJson()) } })
        put("origin", JSONArray().put(origin.x).put(origin.y))
        put("turn", turn)
        put("measured", measured.name)
    }

    fun toText(): String = if (this == EMPTY) "" else toJson().toString()

    companion object {
        val EMPTY = RoomShape()

        /** A simple rectangle [w] by [d] inches. */
        fun rectangle(w: Double, d: Double, ceiling: Double = 96.0): RoomShape =
            RoomShape(outline = listOf(Pt(0.0, 0.0), Pt(w, 0.0), Pt(w, d), Pt(0.0, d)), ceiling = ceiling)

        fun fromText(s: String?): RoomShape {
            if (s.isNullOrBlank()) return EMPTY
            val o = runCatching { JSONObject(s) }.getOrNull() ?: return EMPTY
            return fromJson(o)
        }

        fun fromJson(o: JSONObject): RoomShape {
            val pts = o.optJSONArray("outline")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONArray(i)?.toPt() }
            } ?: emptyList()
            return RoomShape(
                outline = pts,
                ceiling = o.optDouble("ceiling", 96.0).finiteOr(96.0).coerceIn(48.0, 480.0),
                openings = o.optJSONArray("openings").objects().map(Opening::fromJson),
                fixtures = o.optJSONArray("fixtures").objects().map(Fixture::fromJson),
                origin = o.optJSONArray("origin")?.toPt() ?: Pt.ZERO,
                turn = o.optDouble("turn", 0.0).finiteOr(0.0),
                measured = Measured.from(o.optString("measured")),
            )
        }
    }
}

internal fun Double.finiteOr(d: Double): Double = if (isFinite()) this else d

internal fun JSONArray.toPt(): Pt? {
    if (length() < 2) return null
    val x = optDouble(0)
    val y = optDouble(1)
    return if (x.isFinite() && y.isFinite()) Pt(x, y) else null
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
