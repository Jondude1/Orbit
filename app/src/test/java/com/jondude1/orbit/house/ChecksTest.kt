package com.jondude1.orbit.house

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The living room the first version is proved in: 15 by 13 feet, door in the corner, window across. */
class ChecksTest {
    private val door = Opening(kind = OpeningKind.DOOR, wall = 0, along = 24.0, swing = Swing.IN_LEFT)
    private val window = Opening(kind = OpeningKind.WINDOW, wall = 2, along = 90.0)
    private val living = RoomShape.rectangle(180.0, 156.0).copy(
        openings = listOf(door, window),
        fixtures = listOf(Fixture(kind = FixtureKind.OUTLET, at = Pt(180.0, 78.0)), Fixture(kind = FixtureKind.OUTLET, at = Pt(0.0, 120.0))),
    )
    private val scene = Scene(living, "Living room")

    private fun level(checks: List<Check>, name: String) = checks.first { it.name == name }.level

    @Test
    fun aShelfAlongTheSideWallFits() {
        val shelf = Placed(roomUid = "r", name = "Shelf", at = Pt(170.0, 78.0), w = 36.0, d = 12.0, h = 72.0, turn = 90.0, front = 24.0)
        val checks = Checks.run(shelf, scene)
        assertEquals(Level.OK, level(checks, "Fit"))
        assertEquals(Level.OK, level(checks, "Doors"))
        assertEquals(Level.OK, level(checks, "Walkway"))
        assertEquals(Call.YES, Checks.verdict(checks).call)
    }

    @Test
    fun aShelfInTheDoorsSwingIsANo() {
        val shelf = Placed(roomUid = "r", name = "Shelf", at = Pt(20.0, 20.0), w = 30.0, d = 12.0, h = 72.0)
        val checks = Checks.run(shelf, scene)
        assertEquals(Level.FAIL, level(checks, "Doors"))
        val v = Checks.verdict(checks)
        assertEquals(Call.NO, v.call)
        assertTrue(v.reason.contains("door"))
    }

    @Test
    fun throughTheWallAndTooTallAreNos() {
        val through = Placed(roomUid = "r", at = Pt(178.0, 78.0), w = 24.0, d = 12.0)
        assertEquals(Level.FAIL, level(Checks.run(through, scene), "Fit"))
        val tall = Placed(roomUid = "r", at = Pt(90.0, 78.0), h = 100.0)
        assertEquals(Level.FAIL, level(Checks.run(tall, scene), "Fit"))
    }

    @Test
    fun aTallCabinetInFrontOfTheWindowIsAMaybe() {
        val cab = Placed(roomUid = "r", at = Pt(90.0, 150.0), w = 30.0, d = 12.0, h = 60.0, turn = 180.0)
        val checks = Checks.run(cab, scene)
        assertEquals(Level.CONCERN, level(checks, "Windows"))
        assertEquals(Call.MAYBE, Checks.verdict(checks).call)
        val low = cab.copy(h = 24.0)
        assertEquals(Level.OK, level(Checks.run(low, scene), "Windows"))
    }

    @Test
    fun powerReachDependsOnTheCord() {
        val lamp = Placed(roomUid = "r", at = Pt(150.0, 78.0), w = 10.0, d = 10.0, h = 60.0, needsPower = true, cord = 72.0)
        assertEquals(Level.OK, level(Checks.run(lamp, scene), "Power"))
        val far = lamp.movedTo(Pt(90.0, 20.0))
        assertEquals(Level.CONCERN, level(Checks.run(far, scene), "Power"))
        val noOutlets = Scene(living.copy(fixtures = emptyList()))
        assertEquals(Level.CONCERN, level(Checks.run(lamp, noOutlets), "Power"))
    }

    @Test
    fun aCornerCameraSeesMoreThanOneFacingTheWall() {
        // In the far corner, aimed back across the room at the door.
        val corner = Placed(roomUid = "r", name = "Camera", at = Pt(176.0, 152.0), w = 4.0, d = 4.0, h = 4.0, z = 84.0, turn = 135.0,
            effect = Effect.CAMERA, range = 300.0, spread = 110.0)
        val wall = corner.copy(turn = -45.0)
        val good = Checks.run(corner, scene).first { it.name == "Reach" }
        val bad = Checks.run(wall, scene).first { it.name == "Reach" }
        assertEquals(Level.OK, good.level)
        assertTrue(good.detail, good.detail.contains("1 of 1 doorways"))
        assertEquals(Level.CONCERN, bad.level)
    }

    @Test
    fun clashesWithWhatsThereAndWithOtherIdeas() {
        val couch = Obstacle("Couch", Geo.rect(Pt(90.0, 120.0), 84.0, 36.0, 0.0), 0.0, 34.0, existing = true)
        val rug = Obstacle("Rug idea", Geo.rect(Pt(90.0, 70.0), 60.0, 40.0, 0.0), 0.0, 1.0, existing = false)
        val table = Placed(roomUid = "r", name = "Table", at = Pt(90.0, 110.0), w = 40.0, d = 20.0, h = 18.0)
        assertEquals(Level.FAIL, level(Checks.run(table, scene.copy(others = listOf(couch))), "Clashes"))
        val onRug = table.movedTo(Pt(90.0, 70.0))
        assertEquals(Level.CONCERN, level(Checks.run(onRug, scene.copy(others = listOf(couch, rug))), "Clashes"))
        // A shelf hung above the couch doesn't clash with it.
        val hung = Placed(roomUid = "r", at = Pt(90.0, 150.0), w = 36.0, d = 8.0, h = 10.0, z = 50.0)
        assertEquals(Level.OK, level(Checks.run(hung, scene.copy(others = listOf(couch))), "Clashes"))
    }

    @Test
    fun zigbeeDistanceToTheNearestRouter() {
        val sensor = Placed(roomUid = "r", at = Pt(90.0, 78.0), w = 2.0, d = 2.0, h = 2.0, effect = Effect.ZIGBEE)
        val near = Scene(living, routers = listOf(Router("Plug", Pt(90.0, 0.0))))
        assertEquals(Level.OK, level(Checks.run(sensor, near), "Zigbee"))
        val far = Scene(living, routers = listOf(Router("Plug", Pt(90.0, 78.0 + 45 * 12))))
        assertEquals(Level.CONCERN, level(Checks.run(sensor, far), "Zigbee"))
        assertEquals(Level.CONCERN, level(Checks.run(sensor, Scene(living)), "Zigbee"))
    }

    @Test
    fun aWireRunAcrossTheDoorwayIsATripSpot() {
        val run = Placed(roomUid = "r", shape = PlacedShape.LINE, points = listOf(Pt(10.0, 2.0), Pt(60.0, 2.0)))
        assertEquals(Level.CONCERN, level(Checks.run(run, scene), "Doors"))
        val alongWall = run.copy(points = listOf(Pt(178.0, 20.0), Pt(178.0, 140.0)))
        assertEquals(Level.OK, level(Checks.run(alongWall, scene), "Doors"))
    }

    @Test
    fun movingItChangesTheVerdict() {
        val shelf = Placed(roomUid = "r", at = Pt(20.0, 20.0), w = 30.0, d = 12.0, h = 72.0)
        val before = Checks.run(shelf, scene)
        val after = Checks.run(shelf.copy(at = Pt(170.0, 78.0), turn = 90.0), scene)
        assertNotEquals(Checks.key(before), Checks.key(after))
        assertNotEquals(Checks.verdict(before).call, Checks.verdict(after).call)
        assertEquals(Checks.key(before), Checks.key(Checks.run(shelf, scene)))
    }

    @Test
    fun anUnmeasuredRoomSaysSo() {
        val checks = Checks.run(Placed(roomUid = "r"), Scene(RoomShape.EMPTY))
        assertEquals(1, checks.size)
        assertEquals(Call.MAYBE, Checks.verdict(checks).call)
    }

    @Test
    fun doorSwingIsAQuarterCircleInsideTheRoom() {
        val swing = living.swingArea(door)!!
        assertEquals(Math.PI * 32 * 32 / 4, Geo.area(swing), 40.0)
        assertTrue(swing.all { Geo.contains(living.outline, it, tol = 0.5) })
        val pass = living.passage(door)!!
        assertTrue(Geo.inside(pass, living.outline))
    }
}
