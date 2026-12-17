package com.jondude1.orbit.ar

import com.jondude1.orbit.house.Geo
import com.jondude1.orbit.house.Pt
import com.jondude1.orbit.house.RoomShape
import kotlin.math.abs
import kotlin.math.roundToInt

/** A point in the camera's world, in meters: x right, y up, z toward where the scan started. */
data class World(val x: Double, val y: Double, val z: Double) {
    /** The spot on the floor plan under this point, in inches. */
    val plan: Pt get() = Pt(x * ArMath.INCHES_PER_METER, z * ArMath.INCHES_PER_METER)
}

/** A point on screen, in pixels, with how far away it is. */
data class ScreenPt(val x: Float, val y: Float, val depth: Float)

/**
 * The sums that turn camera taps into a room, line a measured room up
 * with the real one, and put model points on the screen. No Android here,
 * so it is all unit tested.
 */
object ArMath {
    const val INCHES_PER_METER = 39.37007874

    fun inches(m: Double) = m * INCHES_PER_METER
    fun meters(inches: Double) = inches / INCHES_PER_METER

    // ---- Matrices (4x4, column-major, as ARCore and OpenGL give them) -------------------

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0 until 4) for (row in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[k * 4 + row] * b[col * 4 + k]
            out[col * 4 + row] = s
        }
        return out
    }

    /**
     * Puts a world point on a [width] by [height] screen through [viewProj]
     * (projection times view). Null when it is behind the camera.
     */
    fun project(viewProj: FloatArray, p: World, width: Float, height: Float): ScreenPt? {
        val x = p.x.toFloat()
        val y = p.y.toFloat()
        val z = p.z.toFloat()
        val cx = viewProj[0] * x + viewProj[4] * y + viewProj[8] * z + viewProj[12]
        val cy = viewProj[1] * x + viewProj[5] * y + viewProj[9] * z + viewProj[13]
        val cw = viewProj[3] * x + viewProj[7] * y + viewProj[11] * z + viewProj[15]
        if (cw <= 0.01f) return null
        val nx = cx / cw
        val ny = cy / cw
        return ScreenPt((nx + 1f) / 2f * width, (1f - ny) / 2f * height, cw)
    }

    // ---- Scanning ------------------------------------------------------------------------

    /**
     * The room traced by corner taps on the floor, as a plan in inches with
     * the first corner at 0,0 and the first wall running along +x. When every
     * corner is within [squareWithin] degrees of a right angle, the walls are
     * squared up, since a tap lands an inch or two off and real rooms are square.
     */
    fun outline(corners: List<World>, squareWithin: Double = 7.0): List<Pt> = scan(corners, squareWithin)?.outline.orEmpty()

    /** A traced room: its corners in its own plan, and how to bring other taps into that plan. */
    data class Scan(val outline: List<Pt>, val first: Pt, val turn: Double, val shift: Pt) {
        /** A tap on the camera's floor, in the room's own plan (inches). */
        fun local(p: World): Pt = (p.plan - first).rotated(turn) - shift
    }

    fun scan(corners: List<World>, squareWithin: Double = 7.0): Scan? {
        if (corners.size < 3) return null
        val raw = corners.map { it.plan }
        val first = raw[0]
        val turn = -(raw[1] - first).angle
        val squared = squareRaw(raw.map { (it - first).rotated(turn) }, squareWithin)
        val shift = squared[0]
        return Scan(squared.map { it - shift }, first, turn, shift)
    }

    /**
     * Squares the corners up when every turn is near a right angle: each wall
     * becomes exactly level or upright, sitting where its two taps averaged.
     * Otherwise the corners stay as tapped.
     */
    fun square(pts: List<Pt>, within: Double): List<Pt> {
        val out = squareRaw(pts, within)
        val o = out.firstOrNull() ?: return out
        return out.map { it - o }
    }

    private fun squareRaw(pts: List<Pt>, within: Double): List<Pt> {
        val n = pts.size
        if (n < 4 || n % 2 != 0) return pts
        val turns = (0 until n).map { i -> Geo.turn((pts[i] - pts[(i + n - 1) % n]).angle, (pts[(i + 1) % n] - pts[i]).angle) }
        if (turns.any { abs(abs(it) - 90.0) > within }) return pts
        // Walls alternate level and upright once every corner is square; wall 0 is level.
        val level = (0 until n).map { it % 2 == 0 }
        val at = (0 until n).map { i ->
            val a = pts[i]
            val b = pts[(i + 1) % n]
            if (level[i]) (a.y + b.y) / 2 else (a.x + b.x) / 2
        }
        // Corner i joins wall i-1 and wall i: the upright one gives its x, the level one its y.
        return (0 until n).map { i ->
            val before = (i + n - 1) % n
            if (level[i]) Pt(at[before], at[i]) else Pt(at[i], at[before])
        }
    }

    /** How tall the room is from a tap where a wall meets the ceiling, in inches. */
    fun ceiling(floorY: Double, tap: World): Double? {
        val h = inches(tap.y - floorY)
        return if (h in 60.0..240.0) (h * 2).roundToInt() / 2.0 else null
    }

    /**
     * A door marked by tapping its two sides at the floor: the wall it sits
     * on, how far along that wall its middle is, and how wide it is.
     */
    fun door(shape: RoomShape, a: Pt, b: Pt): Triple<Int, Double, Double>? {
        val mid = (a + b) * 0.5
        val (wall, along) = shape.snap(mid) ?: return null
        val w = shape.walls[wall]
        if (w.distTo(mid) > 18.0) return null
        val width = abs((b - a).dot(w.dir))
        if (width < 18.0) return null
        return Triple(wall, along, width)
    }

    // ---- Lining the model up with the real room ------------------------------------------

    /**
     * How the room's own plan sits on the camera's floor, from two taps: the
     * room's first corner, then any point along its first wall.
     */
    data class Fit(val origin: Pt, val turn: Double) {
        /** A point of the room's plan (inches) on the camera's floor (inches). */
        fun toCamera(p: Pt): Pt = origin + p.rotated(turn)

        /** A spot tapped on the camera's floor, in the room's own plan. */
        fun toRoom(p: Pt): Pt = (p - origin).rotated(-turn)

        /** A model point at height [z] inches as a world point, with the floor at [floorY] meters. */
        fun world(p: Pt, z: Double, floorY: Double): World {
            val c = toCamera(p)
            return World(meters(c.x), floorY + meters(z), meters(c.y))
        }

        /** Which way the room's own [deg] direction points on the camera's floor. */
        fun turned(deg: Double) = deg + turn
    }

    fun fit(shape: RoomShape, corner: Pt, alongWall: Pt): Fit? {
        val wall = shape.walls.firstOrNull() ?: return null
        if (corner.dist(alongWall) < 6.0) return null
        val turn = (alongWall - corner).angle - wall.dir.angle
        val origin = corner - wall.a.rotated(turn)
        return Fit(origin, turn)
    }
}
