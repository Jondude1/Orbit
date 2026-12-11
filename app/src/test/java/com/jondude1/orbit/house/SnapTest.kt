package com.jondude1.orbit.house

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapTest {
    private val room = RoomShape.rectangle(180.0, 156.0)

    @Test
    fun aShelfNearAWallTurnsAndSitsAgainstIt() {
        val shelf = Placed(roomUid = "r", at = Pt(168.0, 70.0), w = 36.0, d = 12.0, turn = 10.0)
        val s = Snap.box(shelf, room)
        assertEquals(174.0, s.at.x, 1e-6)
        assertEquals(70.0, s.at.y, 1e-6)
        assertTrue(Geo.inside(s.footprint(), room.outline))
        // Its front faces into the room, away from the wall at x = 180.
        val fwd = Pt(0.0, 1.0).rotated(s.turn)
        assertEquals(-1.0, fwd.x, 1e-6)
        assertEquals(Level.OK, Checks.fit(s, room).level)
    }

    @Test
    fun itStaysPutInTheMiddleOfTheRoom() {
        val shelf = Placed(roomUid = "r", at = Pt(90.0, 70.0), w = 36.0, d = 12.0, turn = 10.0)
        assertEquals(shelf, Snap.box(shelf, room))
    }

    @Test
    fun itStaysWithinTheWallsLength() {
        val shelf = Placed(roomUid = "r", at = Pt(176.0, 2.0), w = 36.0, d = 12.0)
        val s = Snap.box(shelf, room)
        assertTrue(Geo.inside(s.footprint(), room.outline))
    }

    @Test
    fun anOutletLandsOnTheWall() {
        val p = Snap.onWall(Pt(170.0, 50.0), room)
        assertEquals(180.0, p.x, 1e-9)
        assertEquals(50.0, p.y, 1e-9)
    }

    @Test
    fun walkingTheWallsOfAnLShapedRoom() {
        val r = Walls.outline(listOf(
            Walls.Run(200.0), Walls.Run(100.0), Walls.Run(100.0, turnRight = false),
            Walls.Run(100.0), Walls.Run(100.0), Walls.Run(200.0),
        ))
        assertEquals(6, r.outline.size)
        assertEquals(0.0, r.gap, 1e-6)
        assertEquals(30_000.0, Geo.area(r.outline), 1e-6)
        val off = Walls.outline(listOf(Walls.Run(180.0), Walls.Run(156.0), Walls.Run(178.0), Walls.Run(156.0)))
        assertEquals(2.0, off.gap, 1e-6)
    }
}
