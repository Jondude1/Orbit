package com.jondude1.orbit.house

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private val square = listOf(Pt(0.0, 0.0), Pt(100.0, 0.0), Pt(100.0, 100.0), Pt(0.0, 100.0))
    private val ell = listOf(Pt(0.0, 0.0), Pt(200.0, 0.0), Pt(200.0, 100.0), Pt(100.0, 100.0), Pt(100.0, 200.0), Pt(0.0, 200.0))

    @Test
    fun areaAndPerimeter() {
        assertEquals(10_000.0, Geo.area(square), 1e-9)
        assertEquals(400.0, Geo.perimeter(square), 1e-9)
        assertEquals(30_000.0, Geo.area(ell), 1e-9)
        assertEquals(Geo.area(square), Geo.area(square.reversed()), 1e-9)
    }

    @Test
    fun containsCountsTheEdgeButNotOutside() {
        assertTrue(Geo.contains(square, Pt(50.0, 50.0)))
        assertTrue(Geo.contains(square, Pt(100.0, 50.0)))
        assertFalse(Geo.contains(square, Pt(101.0, 50.0)))
        // The cut-out corner of the L is outside.
        assertFalse(Geo.contains(ell, Pt(150.0, 150.0)))
        assertTrue(Geo.contains(ell, Pt(50.0, 150.0)))
    }

    @Test
    fun boxAgainstAWallFitsButOneThroughItDoesNot() {
        val against = Geo.rect(Pt(12.0, 50.0), 24.0, 12.0, 0.0)
        assertTrue(Geo.inside(against, square))
        val through = Geo.rect(Pt(5.0, 50.0), 24.0, 12.0, 0.0)
        assertFalse(Geo.inside(through, square))
        // In an L-shaped room, a long box can't bridge the inside corner.
        val bridge = Geo.rect(Pt(150.0, 120.0), 80.0, 20.0, 0.0)
        assertFalse(Geo.inside(bridge, ell))
    }

    @Test
    fun overlapAndGap() {
        val a = Geo.rect(Pt(0.0, 0.0), 10.0, 10.0, 0.0)
        val b = Geo.rect(Pt(8.0, 0.0), 10.0, 10.0, 0.0)
        val c = Geo.rect(Pt(30.0, 0.0), 10.0, 10.0, 0.0)
        val inner = Geo.rect(Pt(0.0, 0.0), 2.0, 2.0, 45.0)
        val touching = Geo.rect(Pt(10.0, 0.0), 10.0, 10.0, 0.0)
        assertTrue(Geo.overlaps(a, b))
        assertFalse(Geo.overlaps(a, c))
        assertTrue(Geo.overlaps(a, inner))
        assertTrue(Geo.overlaps(inner, a))
        assertFalse(Geo.overlaps(a, touching))
        assertEquals(20.0, Geo.gap(a, c), 1e-9)
        assertEquals(0.0, Geo.gap(a, b), 1e-9)
    }

    @Test
    fun rotatedRectKeepsItsSize() {
        val r = Geo.rect(Pt(10.0, 10.0), 30.0, 12.0, 37.0)
        assertEquals(360.0, Geo.area(r), 1e-6)
        assertEquals(30.0, r[0].dist(r[1]), 1e-9)
    }

    @Test
    fun lineOfSightStopsAtTheInsideCorner() {
        assertTrue(Geo.sees(ell, Pt(10.0, 10.0), Pt(190.0, 90.0)))
        assertFalse(Geo.sees(ell, Pt(190.0, 90.0), Pt(90.0, 190.0)))
        assertTrue(Geo.sees(ell, Pt(50.0, 10.0), Pt(50.0, 190.0)))
    }

    @Test
    fun turnsTheShortWay() {
        assertEquals(20.0, Geo.turn(350.0, 10.0), 1e-9)
        assertEquals(-20.0, Geo.turn(10.0, 350.0), 1e-9)
        assertEquals(90.0, Pt(0.0, 5.0).angle, 1e-9)
        val p = Pt(1.0, 0.0).rotated(90.0)
        assertEquals(0.0, p.x, 1e-9)
        assertEquals(1.0, p.y, 1e-9)
    }

    @Test
    fun gridCoversOnlyTheFloor() {
        val g = Geo.grid(ell, 10.0)
        assertEquals(300, g.size)
        assertTrue(g.all { Geo.contains(ell, it) })
    }

    @Test
    fun readsLengthsTheWayTheyAreTyped() {
        assertEquals(63.0, Length.parse("63")!!, 1e-9)
        assertEquals(63.0, Length.parse("63\"")!!, 1e-9)
        assertEquals(60.0, Length.parse("5'")!!, 1e-9)
        assertEquals(63.0, Length.parse("5'3")!!, 1e-9)
        assertEquals(63.0, Length.parse("5' 3\"")!!, 1e-9)
        assertEquals(63.5, Length.parse("5 ft 3½ in")!!, 1e-9)
        assertEquals(63.0, Length.parse("5-3")!!, 1e-9)
        assertEquals(63.0, Length.parse("160.02 cm")!!, 1e-6)
        assertEquals(39.370, Length.parse("1m")!!, 1e-3)
        assertNull(Length.parse(""))
        assertNull(Length.parse("tall"))
        assertNull(Length.parse("0"))
        assertNull(Length.parse("-4"))
    }

    @Test
    fun writesLengthsTheWayATapeReads() {
        assertEquals("5' 3\"", Length.text(63.0))
        assertEquals("5½\"", Length.text(5.5))
        assertEquals("10' 0\"", Length.text(120.0))
        assertEquals("0\"", Length.text(0.1))
        assertEquals("8.0 ft", Length.feet(96.0))
        assertEquals("30 ft", Length.feet(360.0))
        assertEquals("195 sq ft", Length.sqft(180.0 * 156.0))
    }
}
