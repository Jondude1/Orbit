package com.jondude1.orbit.house

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTest {
    private val room = listOf(Pt(0.0, 0.0), Pt(180.0, 0.0), Pt(180.0, 156.0), Pt(0.0, 156.0))

    @Test
    fun aFloorPointComesBackFromTheScreen() {
        val cam = Camera.framing(room, 1200.0, 800.0)
        for (p in listOf(Pt(10.0, 10.0), Pt(90.0, 78.0), Pt(170.0, 140.0))) {
            val s = cam.project(V3.at(p))
            assertNotNull(s)
            val back = cam.toPlan(s!!.x, s.y)!!
            assertEquals(p.x, back.x, 1e-6)
            assertEquals(p.y, back.y, 1e-6)
        }
    }

    @Test
    fun fromStraightAboveItMatchesThePlan() {
        val cam = Camera(V3(90.0, 78.0, 0.0), yaw = -90.0, pitch = 89.9, distance = 500.0)
        val left = cam.project(V3.at(Pt(0.0, 78.0)))!!
        val right = cam.project(V3.at(Pt(180.0, 78.0)))!!
        val top = cam.project(V3.at(Pt(90.0, 0.0)))!!
        val bottom = cam.project(V3.at(Pt(90.0, 156.0)))!!
        assertTrue("x to the right", left.x < right.x)
        assertTrue("y down the screen", top.y < bottom.y)
    }

    @Test
    fun tallerThingsRiseOnScreen() {
        val cam = Camera.framing(room, 1200.0, 800.0)
        val floor = cam.project(V3(90.0, 78.0, 0.0))!!
        val high = cam.project(V3(90.0, 78.0, 90.0))!!
        assertTrue(high.y < floor.y)
    }

    @Test
    fun panningMovesTheFloorUnderTheFinger() {
        val cam = Camera.framing(room, 1200.0, 800.0)
        val before = cam.toPlan(600.0, 400.0)!!
        val moved = cam.panned(50.0, 0.0)
        val after = moved.toPlan(650.0, 400.0)!!
        assertEquals(before.x, after.x, 1e-6)
        assertEquals(before.y, after.y, 1e-6)
    }
}
