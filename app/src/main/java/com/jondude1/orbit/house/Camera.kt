package com.jondude1.orbit.house

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A point in the room's space: plan x and y in inches, and z up from the floor. */
data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = V3(x * k, y * k, z * k)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Double get() = sqrt(dot(this))
    fun unit(): V3 = length.let { if (it == 0.0) this else this * (1 / it) }

    companion object {
        fun at(p: Pt, z: Double = 0.0) = V3(p.x, p.y, z)
    }
}

/** Where a point lands on the screen, in pixels, and how far in front of the eye it is. */
data class Screen(val x: Double, val y: Double, val depth: Double)

/**
 * A camera looking down into the model from outside, like at a dollhouse.
 * Plan points keep their screen sense: x to the right and y down the screen
 * when seen from straight above, so the 3D view matches the plan.
 */
data class Camera(
    val target: V3,
    /** Degrees around the model. */
    val yaw: Double = -60.0,
    /** Degrees above the floor, 90 being straight down. */
    val pitch: Double = 50.0,
    val distance: Double = 400.0,
    val width: Double = 1000.0,
    val height: Double = 800.0,
) {
    private val focal: Double get() = minOf(width, height) * 1.1
    private val cx: Double get() = width / 2
    private val cy: Double get() = height / 2

    /** World space flips y so the picture isn't mirrored against the plan. */
    private fun w(p: V3) = V3(p.x, -p.y, p.z)
    private fun unw(p: V3) = V3(p.x, -p.y, p.z)

    val eye: V3
        get() {
            val yr = yaw * PI / 180
            val pr = pitch.coerceIn(5.0, 89.9) * PI / 180
            return w(target) + V3(cos(pr) * cos(yr), cos(pr) * sin(yr), sin(pr)) * distance
        }

    /** The eye's position on the plan. */
    val eyeOnPlan: Pt get() = unw(eye).let { Pt(it.x, it.y) }

    private val forward: V3 get() = (w(target) - eye).unit()
    private val right: V3
        get() {
            val r = forward.cross(V3(0.0, 0.0, 1.0))
            return if (r.length < 1e-9) V3(1.0, 0.0, 0.0) else r.unit()
        }
    private val up: V3 get() = right.cross(forward)

    /** Where [p] appears on screen, or null when it's behind the eye. */
    fun project(p: V3): Screen? {
        val d = w(p) - eye
        val z = d.dot(forward)
        if (z < 1.0) return null
        return Screen(cx + focal * d.dot(right) / z, cy - focal * d.dot(up) / z, z)
    }

    /** The spot on the floor (height [z]) under a screen point, or null when the ray misses it. */
    fun toPlan(sx: Double, sy: Double, z: Double = 0.0): Pt? {
        val dir = (forward + right * ((sx - cx) / focal) + up * (-(sy - cy) / focal)).unit()
        val e = eye
        if (kotlin.math.abs(dir.z) < 1e-9) return null
        val t = (z - e.z) / dir.z
        if (t <= 0) return null
        val hit = unw(e + dir * t)
        return Pt(hit.x, hit.y)
    }

    /** Moves where the camera looks by a screen drag of [dx], [dy] pixels, along the floor. */
    fun panned(dx: Double, dy: Double): Camera {
        val a = toPlan(cx, cy) ?: return this
        val b = toPlan(cx - dx, cy - dy) ?: return this
        val d = b - a
        return copy(target = V3(target.x + d.x, target.y + d.y, target.z))
    }

    companion object {
        /** A camera that shows the whole of [outline], from a corner, a little above. */
        fun framing(outline: List<Pt>, width: Double, height: Double, ceiling: Double = 96.0): Camera {
            val (lo, hi) = Geo.bounds(outline)
            val c = Pt((lo.x + hi.x) / 2, (lo.y + hi.y) / 2)
            val size = maxOf(hi.x - lo.x, hi.y - lo.y, ceiling, 60.0)
            return Camera(V3(c.x, c.y, ceiling * 0.25), distance = size * 1.7, width = width, height = height)
        }
    }
}
