package com.jondude1.orbit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyAndPhotoMathTest {
    @Test fun parsesWhatPeopleType() {
        assertEquals(1200L, Money.parse("12"))
        assertEquals(1250L, Money.parse("$12.50"))
        assertEquals(120000L, Money.parse("1,200"))
        assertEquals(1L, Money.parse("0.005"))
        assertNull(Money.parse(""))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse("-4"))
    }

    @Test fun formatsCents() {
        assertEquals("$12", Money.text(1200))
        assertEquals("$12.50", Money.text(1250))
        assertEquals("$1,200", Money.text(120000))
        assertEquals("", Money.text(null))
    }

    @Test fun partTotalsSkipOwnedAndUnpriced() {
        val parts = listOf(
            Part(name = "Shelf board", quantity = 2, costCents = 1500),
            Part(name = "Brackets", quantity = 4, costCents = 250, owned = true),
            Part(name = "Screws"),
        )
        assertEquals(3000L, parts.sumOf { it.toBuyCents })
    }

    @Test fun samplingNeverGoesBelowTheTargetEdge() {
        assertEquals(1, PhotoStore.sampleSizeFor(2000, 1500, 2560))
        assertEquals(1, PhotoStore.sampleSizeFor(4000, 3000, 2560))
        assertEquals(2, PhotoStore.sampleSizeFor(6000, 4000, 2560))
        assertEquals(4, PhotoStore.sampleSizeFor(12000, 9000, 2560))
    }

    @Test fun fittingKeepsTheShape() {
        assertEquals(2560 to 1920, PhotoStore.fitWithin(4000, 3000, 2560))
        assertEquals(1440 to 2560, PhotoStore.fitWithin(2250, 4000, 2560))
        assertEquals(800 to 600, PhotoStore.fitWithin(800, 600, 2560))
    }
}
