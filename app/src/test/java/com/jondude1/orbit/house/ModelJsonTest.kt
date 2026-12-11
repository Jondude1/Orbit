package com.jondude1.orbit.house

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Room shapes, placed ideas and things' spots survive being saved and synced as text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ModelJsonTest {
    @Test fun aRoomShapeComesBackTheSame() {
        val shape = RoomShape.rectangle(180.0, 156.0).copy(
            ceiling = 102.0,
            openings = listOf(Opening(kind = OpeningKind.DOOR, wall = 0, along = 30.0, swing = Swing.IN_RIGHT), Opening(kind = OpeningKind.WINDOW, wall = 2, along = 90.0)),
            fixtures = listOf(Fixture(kind = FixtureKind.OUTLET, at = Pt(0.0, 40.0))),
            origin = Pt(12.0, -4.0),
            turn = 90.0,
            measured = Measured.SCANNED,
        )
        assertEquals(shape, RoomShape.fromText(shape.toText()))
    }

    @Test fun anEmptyShapeIsSavedAsNothing() {
        assertEquals("", RoomShape.EMPTY.toText())
        assertEquals(RoomShape.EMPTY, RoomShape.fromText(""))
        assertEquals(RoomShape.EMPTY, RoomShape.fromText("not json"))
    }

    @Test fun placedIdeasComeBackTheSame() {
        val list = listOf(
            Placed.starter("r-1", "Camera over the door", Pt(20.0, 20.0)).copy(
                verdict = Verdict(Call.MAYBE, "Sees most of the room", "Nexus hub", "abcd1234", 99L),
            ),
            Placed(roomUid = "r-1", name = "Cable", shape = PlacedShape.LINE, points = listOf(Pt(0.0, 0.0), Pt(40.0, 0.0))),
        )
        assertEquals(list, Placed.listFromText(Placed.listToText(list)))
    }

    @Test fun badNumbersInSyncedTextFallBackSafely() {
        val back = Placed.listFromText("""[{"id":"x","roomUid":"r","w":"NaN","range":-5}]""")
        assertEquals(1, back.size)
        assertTrue(back[0].w > 0)
        assertTrue(back[0].range >= 0)
    }

    @Test fun aSpotComesBackTheSame() {
        val s = Spot(at = Pt(30.0, 60.0), w = 84.0, d = 36.0, h = 32.0, turn = 180.0, router = true)
        assertEquals(s, Spot.fromText(s.toText()))
        assertNull(Spot.fromText(""))
    }
}
