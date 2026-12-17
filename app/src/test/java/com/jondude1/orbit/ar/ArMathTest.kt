package com.jondude1.orbit.ar

import com.jondude1.orbit.house.Geo
import com.jondude1.orbit.house.Pt
import com.jondude1.orbit.house.RoomShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArMathTest {
    private fun w(xIn: Double, zIn: Double) = World(ArMath.meters(xIn), -1.2, ArMath.meters(zIn))

    @Test fun cornerTapsBecomeASquaredRoomWithTheFirstWallAlongX() {
        // A 180" by 156" room, tapped a little off, turned 30 degrees in the camera's world.
        val true4 = listOf(Pt(0.0, 0.0), Pt(180.0, 0.0), Pt(180.0, 156.0), Pt(0.0, 156.0))
        val noise = listOf(Pt(0.8, -0.5), Pt(-1.1, 0.6), Pt(0.4, 1.2), Pt(-0.9, -0.7))
        val taps = true4.zip(noise).map { (p, e) -> (p + e).rotated(30.0) + Pt(40.0, -20.0) }.map { w(it.x, it.y) }
        val out = ArMath.outline(taps)
        assertEquals(4, out.size)
        assertEquals(Pt.ZERO, out[0])
        assertEquals(0.0, out[1].y, 1e-9)
        assertEquals(0.0, out[3].x, 1e-9)
        assertEquals(180.0, out[1].x, 2.5)
        assertEquals(156.0, out[2].y, 2.5)
        assertEquals(180.0 * 156.0, Geo.area(out), 600.0)
    }

    @Test fun anLShapedRoomSquaresUpToo() {
        val l = listOf(Pt(0.0, 0.0), Pt(200.0, 0.0), Pt(200.0, 100.0), Pt(100.0, 100.0), Pt(100.0, 200.0), Pt(0.0, 200.0))
        val taps = l.mapIndexed { i, p -> p + Pt(if (i % 2 == 0) 0.7 else -0.6, if (i % 3 == 0) -0.8 else 0.5) }.map { w(it.x, it.y) }
        val out = ArMath.outline(taps)
        assertEquals(6, out.size)
        for (i in out.indices) {
            val a = out[i]
            val b = out[(i + 1) % out.size]
            assertTrue("wall $i is level or upright", kotlin.math.abs(a.x - b.x) < 1e-9 || kotlin.math.abs(a.y - b.y) < 1e-9)
        }
        assertEquals(30000.0, Geo.area(out), 500.0)
    }

    @Test fun aRoomWithASlantedWallKeepsItsTaps() {
        val taps = listOf(Pt(0.0, 0.0), Pt(150.0, 0.0), Pt(120.0, 120.0), Pt(0.0, 120.0)).map { w(it.x, it.y) }
        val out = ArMath.outline(taps)
        assertEquals(120.0, out[2].x, 1e-6)
        assertEquals(120.0, out[2].y, 1e-6)
    }

    @Test fun tapsAfterTheScanLandInTheRoomsOwnPlan() {
        val taps = listOf(Pt(10.0, 10.0), Pt(10.0, 130.0), Pt(-90.0, 130.0), Pt(-90.0, 10.0)).map { w(it.x, it.y) }
        val scan = ArMath.scan(taps)!!
        assertEquals(Pt.ZERO, scan.outline[0])
        val doorSide = scan.local(w(10.0, 70.0))
        assertEquals(60.0, doorSide.x, 1e-6)
        assertEquals(0.0, doorSide.y, 1e-6)
    }

    @Test fun tooFewCornersIsNoRoom() {
        assertTrue(ArMath.outline(listOf(w(0.0, 0.0), w(10.0, 0.0))).isEmpty())
    }

    @Test fun ceilingHeightComesFromTheTapAboveTheFloor() {
        assertEquals(96.0, ArMath.ceiling(-1.2, World(0.0, -1.2 + ArMath.meters(96.1), 0.0))!!, 0.01)
        assertNull(ArMath.ceiling(-1.2, World(0.0, -1.0, 0.0)))
    }

    @Test fun aDoorTappedAtItsSidesLandsOnTheNearestWall() {
        val room = RoomShape.rectangle(180.0, 156.0)
        val d = ArMath.door(room, Pt(40.0, 1.5), Pt(72.5, -1.0))
        assertNotNull(d)
        val (wall, along, width) = d!!
        assertEquals(0, wall)
        assertEquals(56.25, along, 0.01)
        assertEquals(32.5, width, 0.01)
        assertNull(ArMath.door(room, Pt(80.0, 80.0), Pt(110.0, 80.0)))
    }

    @Test fun twoTapsLineTheModelUpWithTheRealRoom() {
        val room = RoomShape.rectangle(180.0, 156.0)
        // In the camera's world the room's first corner is at (50, 10), its first wall pointing 90 degrees round.
        val fit = ArMath.fit(room, Pt(50.0, 10.0), Pt(50.0, 100.0))!!
        val c = fit.toCamera(Pt(180.0, 156.0))
        assertEquals(50.0 - 156.0, c.x, 1e-6)
        assertEquals(10.0 + 180.0, c.y, 1e-6)
        val back = fit.toRoom(c)
        assertEquals(180.0, back.x, 1e-6)
        assertEquals(156.0, back.y, 1e-6)
        assertNull(ArMath.fit(room, Pt(0.0, 0.0), Pt(1.0, 1.0)))
    }

    @Test fun aPointInFrontOfTheCameraLandsOnScreenAndBehindItDoesNot() {
        // Camera at the origin looking down -z, a plain perspective projection.
        val n = 0.1f
        val f = 100f
        val proj = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, -(f + n) / (f - n), -1f,
            0f, 0f, -2f * f * n / (f - n), 0f,
        )
        val view = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        val vp = ArMath.multiply(proj, view)
        val center = ArMath.project(vp, World(0.0, 0.0, -2.0), 1000f, 2000f)!!
        assertEquals(500f, center.x, 0.01f)
        assertEquals(1000f, center.y, 0.01f)
        val right = ArMath.project(vp, World(1.0, 1.0, -2.0), 1000f, 2000f)!!
        assertEquals(750f, right.x, 0.01f)
        assertEquals(500f, right.y, 0.01f)
        assertNull(ArMath.project(vp, World(0.0, 0.0, 2.0), 1000f, 2000f))
    }
}
