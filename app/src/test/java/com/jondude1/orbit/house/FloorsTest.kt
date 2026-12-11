package com.jondude1.orbit.house

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorsTest {
    private fun close(a: Pt, b: Pt, tol: Double = 1e-6) {
        assertEquals("x", a.x, b.x, tol)
        assertEquals("y", a.y, b.y, tol)
    }

    @Test
    fun joinedDoorwaysMeetAndTheRoomsDontOverlap() {
        val living = RoomShape.rectangle(180.0, 156.0)
        val livingDoor = Opening(kind = OpeningKind.OPENING, wall = 1, along = 60.0)
        val hall = RoomShape.rectangle(48.0, 120.0)
        val hallDoor = Opening(kind = OpeningKind.OPENING, wall = 0, along = 40.0)
        val placed = Floors.join(living, livingDoor, hall, hallDoor)
        assertNotNull(placed)
        placed!!
        close(living.toFloor(living.center(livingDoor)!!), placed.toFloor(placed.center(hallDoor)!!))
        val inA = living.inward(livingDoor.wall).rotated(living.turn)
        val inB = placed.inward(hallDoor.wall).rotated(placed.turn)
        close(inA * -1.0, inB)
        assertTrue(Floors.overlapping(listOf("living" to living, "hall" to placed)).isEmpty())
    }

    @Test
    fun joiningWorksWhenTheFixedRoomIsTurnedToo() {
        val a = RoomShape.rectangle(120.0, 120.0).copy(origin = Pt(500.0, -40.0), turn = 30.0)
        val aDoor = Opening(kind = OpeningKind.DOOR, wall = 2, along = 30.0)
        val b = RoomShape(outline = listOf(Pt(0.0, 0.0), Pt(0.0, 90.0), Pt(140.0, 90.0), Pt(140.0, 0.0)))
        val bDoor = Opening(kind = OpeningKind.DOOR, wall = 3, along = 70.0)
        val moved = Floors.join(a, aDoor, b, bDoor)!!
        close(a.toFloor(a.center(aDoor)!!), moved.toFloor(moved.center(bDoor)!!))
        close(a.inward(aDoor.wall).rotated(a.turn) * -1.0, moved.inward(bDoor.wall).rotated(moved.turn))
        assertTrue(Floors.overlapping(listOf("a" to a, "b" to moved)).isEmpty())
    }

    @Test
    fun spotsRoomsLaidOnTopOfEachOther() {
        val a = RoomShape.rectangle(120.0, 120.0)
        val b = RoomShape.rectangle(120.0, 120.0).copy(origin = Pt(60.0, 0.0))
        assertEquals(listOf("a" to "b"), Floors.overlapping(listOf("a" to a, "b" to b)))
    }

    @Test
    fun normalizingKeepsTheRoomWhereItWasOnTheFloor() {
        val r = RoomShape(outline = listOf(Pt(-10.0, -20.0), Pt(90.0, -20.0), Pt(90.0, 80.0)), turn = 45.0, origin = Pt(5.0, 5.0),
            fixtures = listOf(Fixture(at = Pt(0.0, 0.0))))
        val n = r.normalized()
        close(Pt(0.0, 0.0), n.outline[0])
        close(r.toFloor(r.outline[2]), n.toFloor(n.outline[2]))
        close(r.toFloor(r.fixtures[0].at), n.toFloor(n.fixtures[0].at))
    }
}
