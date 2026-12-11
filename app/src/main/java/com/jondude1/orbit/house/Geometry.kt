package com.jondude1.orbit.house

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Measurement math for the house model. Everything is in inches, on a flat
 * plan where x runs to the right and y runs away from you, with height (z)
 * measured up from the floor. The app measures; nothing here guesses.
 */

/** A point on the floor plan, in inches. */
data class Pt(val x: Double, val y: Double) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Double) = Pt(x * k, y * k)
    fun dot(o: Pt) = x * o.x + y * o.y
    fun cross(o: Pt) = x * o.y - y * o.x
    val length: Double get() = hypot(x, y)
    fun dist(o: Pt) = hypot(x - o.x, y - o.y)
    fun unit(): Pt = length.let { if (it == 0.0) Pt(0.0, 0.0) else Pt(x / it, y / it) }

    /** Turned [deg] degrees counterclockwise about the origin. */
    fun rotated(deg: Double): Pt {
        val r = deg * PI / 180.0
        val c = cos(r)
        val s = sin(r)
        return Pt(x * c - y * s, x * s + y * c)
    }

    /** Direction in degrees, 0 along +x, counterclockwise. */
    val angle: Double get() = atan2(y, x) * 180.0 / PI

    companion object {
        val ZERO = Pt(0.0, 0.0)
    }
}

/** A straight piece of wall, cord or line, from [a] to [b]. */
data class Seg(val a: Pt, val b: Pt) {
    val length: Double get() = a.dist(b)
    fun at(t: Double): Pt = a + (b - a) * t
    val mid: Pt get() = at(0.5)
    val dir: Pt get() = (b - a).unit()

    /** Shortest distance from [p] to this segment. */
    fun distTo(p: Pt): Double = p.dist(closest(p))

    fun closest(p: Pt): Pt {
        val d = b - a
        val len2 = d.dot(d)
        if (len2 == 0.0) return a
        val t = ((p - a).dot(d) / len2).coerceIn(0.0, 1.0)
        return at(t)
    }

    /** How far along the segment (0 to its length) the point nearest [p] is. */
    fun along(p: Pt): Double {
        val d = b - a
        val len2 = d.dot(d)
        if (len2 == 0.0) return 0.0
        return ((p - a).dot(d) / len2).coerceIn(0.0, 1.0) * sqrt(len2)
    }
}

object Geo {
    const val EPS = 1e-9

    /** Signed area; positive when the corners run counterclockwise. */
    fun signedArea(poly: List<Pt>): Double {
        if (poly.size < 3) return 0.0
        var s = 0.0
        for (i in poly.indices) s += poly[i].cross(poly[(i + 1) % poly.size])
        return s / 2.0
    }

    fun area(poly: List<Pt>): Double = abs(signedArea(poly))

    fun perimeter(poly: List<Pt>): Double = edges(poly).sumOf { it.length }

    fun edges(poly: List<Pt>): List<Seg> =
        if (poly.size < 2) emptyList() else poly.indices.map { Seg(poly[it], poly[(it + 1) % poly.size]) }

    fun centroid(poly: List<Pt>): Pt {
        val a = signedArea(poly)
        if (abs(a) < EPS) return if (poly.isEmpty()) Pt.ZERO else Pt(poly.sumOf { it.x } / poly.size, poly.sumOf { it.y } / poly.size)
        var cx = 0.0
        var cy = 0.0
        for (i in poly.indices) {
            val p = poly[i]
            val q = poly[(i + 1) % poly.size]
            val f = p.cross(q)
            cx += (p.x + q.x) * f
            cy += (p.y + q.y) * f
        }
        return Pt(cx / (6 * a), cy / (6 * a))
    }

    /** True when [p] is inside the polygon or on its edge (within [tol] inches). */
    fun contains(poly: List<Pt>, p: Pt, tol: Double = 0.01): Boolean {
        if (poly.size < 3) return false
        if (edges(poly).any { it.distTo(p) <= tol }) return true
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /** True when the two segments cross or touch. */
    fun intersects(s: Seg, t: Seg): Boolean = crossing(s, t) != null || touching(s, t)

    /** Where two segments cross at a single point, or null. */
    fun crossing(s: Seg, t: Seg): Pt? {
        val r = s.b - s.a
        val q = t.b - t.a
        val den = r.cross(q)
        if (abs(den) < EPS) return null
        val u = (t.a - s.a).cross(q) / den
        val v = (t.a - s.a).cross(r) / den
        if (u < -EPS || u > 1 + EPS || v < -EPS || v > 1 + EPS) return null
        return s.at(u)
    }

    private fun touching(s: Seg, t: Seg): Boolean =
        t.distTo(s.a) < 1e-6 || t.distTo(s.b) < 1e-6 || s.distTo(t.a) < 1e-6 || s.distTo(t.b) < 1e-6

    /** True when the segments cross somewhere other than at their ends (a cord passing through a wall). */
    fun crossesInside(s: Seg, t: Seg): Boolean {
        val r = s.b - s.a
        val q = t.b - t.a
        val den = r.cross(q)
        if (abs(den) < EPS) return false
        val u = (t.a - s.a).cross(q) / den
        val v = (t.a - s.a).cross(r) / den
        val e = 1e-6
        return u > e && u < 1 - e && v > e && v < 1 - e
    }

    /** True when the two areas share any floor (more than a hairline). */
    fun overlaps(p: List<Pt>, q: List<Pt>): Boolean {
        if (p.size < 3 || q.size < 3) return false
        val pe = edges(p)
        val qe = edges(q)
        if (pe.any { a -> qe.any { b -> crossesInside(a, b) } }) return true
        // One inside the other, or they share edges exactly: test points a little inside each.
        if (inner(p).any { contains(q, it, tol = -1.0) } || inner(q).any { contains(p, it, tol = -1.0) }) return true
        return false
    }

    /** A few points just inside the polygon: its centroid and each corner pulled toward it. */
    private fun inner(poly: List<Pt>): List<Pt> {
        val c = centroid(poly)
        return listOf(c) + poly.map { it + (c - it) * 0.02 }
    }

    /** True when the whole polygon [inner] sits inside [outer] (touching the edge is fine). */
    fun inside(inner: List<Pt>, outer: List<Pt>, tol: Double = 0.25): Boolean {
        if (inner.any { !contains(outer, it, tol) }) return false
        val oe = edges(outer)
        return edges(inner).none { a -> oe.any { b -> crossesInside(a, b) } }
    }

    /** Smallest gap between two areas, 0 when they touch or overlap. */
    fun gap(p: List<Pt>, q: List<Pt>): Double {
        if (overlaps(p, q)) return 0.0
        val pe = edges(p)
        val qe = edges(q)
        var best = Double.MAX_VALUE
        for (a in pe) for (b in qe) {
            if (intersects(a, b)) return 0.0
            best = min(best, min(min(a.distTo(b.a), a.distTo(b.b)), min(b.distTo(a.a), b.distTo(a.b))))
        }
        return best
    }

    /** Corners of a rectangle [w] wide (x) and [d] deep (y), centered on [c], turned [deg]. */
    fun rect(c: Pt, w: Double, d: Double, deg: Double): List<Pt> {
        val hw = w / 2
        val hd = d / 2
        return listOf(Pt(-hw, -hd), Pt(hw, -hd), Pt(hw, hd), Pt(-hw, hd)).map { c + it.rotated(deg) }
    }

    /** A fan of points from [apex] facing [deg], [spread] degrees wide and [range] long (a sensor's view). */
    fun sector(apex: Pt, deg: Double, spread: Double, range: Double, steps: Int = 24): List<Pt> {
        if (spread >= 359.0) return (0 until steps * 2).map { apex + Pt(range, 0.0).rotated(it * 360.0 / (steps * 2)) }
        val start = deg - spread / 2
        return listOf(apex) + (0..steps).map { apex + Pt(range, 0.0).rotated(start + spread * it / steps) }
    }

    /** The quarter circle a door sweeps, from its hinge, [radius] wide, between two directions. */
    fun swing(hinge: Pt, from: Double, to: Double, radius: Double, steps: Int = 12): List<Pt> {
        var sweep = to - from
        while (sweep > 180) sweep -= 360
        while (sweep < -180) sweep += 360
        return listOf(hinge) + (0..steps).map { hinge + Pt(radius, 0.0).rotated(from + sweep * it / steps) }
    }

    /** Smallest turn from direction [a] to direction [b], in degrees (-180 to 180). */
    fun turn(a: Double, b: Double): Double {
        var d = (b - a) % 360.0
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return d
    }

    /** True when the straight line from [a] to [b] stays inside the room (no wall in between). */
    fun sees(room: List<Pt>, a: Pt, b: Pt): Boolean {
        val s = Seg(a, b)
        if (edges(room).any { crossesInside(s, it) }) return false
        return contains(room, s.mid)
    }

    /** Points on a grid across the polygon, [step] inches apart, for measuring coverage. */
    fun grid(poly: List<Pt>, step: Double): List<Pt> {
        if (poly.size < 3 || step <= 0) return emptyList()
        val minX = poly.minOf { it.x }
        val maxX = poly.maxOf { it.x }
        val minY = poly.minOf { it.y }
        val maxY = poly.maxOf { it.y }
        val out = ArrayList<Pt>()
        var y = minY + step / 2
        while (y < maxY) {
            var x = minX + step / 2
            while (x < maxX) {
                val p = Pt(x, y)
                if (contains(poly, p, tol = -1.0)) out += p
                x += step
            }
            y += step
        }
        return out
    }

    fun bounds(points: List<Pt>): Pair<Pt, Pt> =
        if (points.isEmpty()) Pt.ZERO to Pt.ZERO
        else Pt(points.minOf { it.x }, points.minOf { it.y }) to Pt(points.maxOf { it.x }, points.maxOf { it.y })

    fun polylineLength(points: List<Pt>): Double = points.zipWithNext().sumOf { (a, b) -> a.dist(b) }

    fun clamp01(v: Double) = max(0.0, min(1.0, v))
}

/** Reading and writing lengths the way a tape measure reads. */
object Length {
    /** 63.0 -> 5' 3", 5.5 -> 5½", 120 -> 10' 0". */
    fun text(inches: Double): String {
        if (inches.isNaN()) return ""
        val neg = inches < 0
        val halves = (abs(inches) * 2).roundToLong()
        val feet = halves / 24
        val restHalves = halves % 24
        val inch = restHalves / 2
        val half = if (restHalves % 2 == 1L) "½" else ""
        val body = if (feet == 0L) "$inch$half\"" else "$feet' $inch$half\""
        return if (neg) "-$body" else body
    }

    /** "8.2 ft" style, for big distances like a sensor's reach. */
    fun feet(inches: Double): String {
        val f = inches / 12.0
        return if (f >= 10) "${f.roundToInt()} ft" else String.format(Locale.US, "%.1f ft", f)
    }

    /** Square feet from square inches, rounded for reading. */
    fun sqft(sqIn: Double): String {
        val f = sqIn / 144.0
        return if (f >= 10) "${f.roundToInt()} sq ft" else String.format(Locale.US, "%.1f sq ft", f)
    }

    private val ft = Regex("""^(\d+(?:\.\d+)?)\s*(?:'|ft|feet|foot)\s*(?:(\d+(?:\.\d+)?)\s*(?:"|''|in|inch|inches)?)?$""")
    private val inch = Regex("""^(\d+(?:\.\d+)?)\s*(?:"|''|in|inch|inches)?$""")
    private val cm = Regex("""^(\d+(?:\.\d+)?)\s*cm$""")
    private val m = Regex("""^(\d+(?:\.\d+)?)\s*m$""")
    private val dash = Regex("""^(\d+)\s*-\s*(\d+(?:\.\d+)?)$""")

    /**
     * What a person types into inches: 63, 63", 5', 5'3, 5' 3", 5 ft 3 in, 5-3,
     * 160cm, 1.6m. Null when it can't be read or isn't positive.
     */
    fun parse(input: String): Double? {
        val s = input.trim().lowercase().replace("½", ".5").replace("”", "\"").replace("’", "'").replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        val v = ft.find(s)?.let { it.groupValues[1].toDouble() * 12 + (it.groupValues[2].toDoubleOrNull() ?: 0.0) }
            ?: dash.find(s)?.let { it.groupValues[1].toDouble() * 12 + it.groupValues[2].toDouble() }
            ?: inch.find(s)?.let { it.groupValues[1].toDouble() }
            ?: cm.find(s)?.let { it.groupValues[1].toDouble() / 2.54 }
            ?: m.find(s)?.let { it.groupValues[1].toDouble() * 100 / 2.54 }
            ?: return null
        return v.takeIf { it > 0 && it.isFinite() }
    }
}
