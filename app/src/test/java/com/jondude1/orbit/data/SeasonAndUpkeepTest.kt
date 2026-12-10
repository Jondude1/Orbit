package com.jondude1.orbit.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class SeasonAndUpkeepTest {
    private val zone = ZoneId.of("America/New_York")
    private lateinit var savedZone: TimeZone
    private val s = OrbitSettings(reviewHour = 19, reviewMinute = 30)

    @Before fun setZone() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After fun restoreZone() = TimeZone.setDefault(savedZone)

    private fun ms(y: Int, mo: Int, d: Int, h: Int = 9) =
        LocalDateTime.of(y, mo, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    @Test fun seasonsCoverThreeMonthsEach() {
        assertEquals(setOf(12, 1, 2), Orbit.monthsOf(Season.WINTER))
        assertEquals(setOf(3, 4, 5), Orbit.monthsOf(Season.SPRING))
        assertEquals(emptySet<Int>(), Orbit.monthsOf(Season.NONE))
        assertTrue(Orbit.isIn(Season.WINTER, LocalDate.of(2027, 1, 15)))
        assertFalse(Orbit.isIn(Season.WINTER, LocalDate.of(2027, 3, 1)))
        // Every month belongs to exactly one season.
        val all = Season.entries.filter { it != Season.NONE }.flatMap { Orbit.monthsOf(it) }
        assertEquals((1..12).toList(), all.sorted())
    }

    @Test fun nextSeasonStartIsAlwaysAhead() {
        assertEquals(LocalDate.of(2027, 3, 1), Orbit.nextSeasonStart(Season.SPRING, LocalDate.of(2026, 12, 10)))
        assertEquals(LocalDate.of(2027, 12, 1), Orbit.nextSeasonStart(Season.WINTER, LocalDate.of(2026, 12, 10)))
        assertEquals(LocalDate.of(2027, 12, 1), Orbit.nextSeasonStart(Season.WINTER, LocalDate.of(2026, 12, 1)))
    }

    @Test fun inSeasonIdeaComesBackAtTheNextSlot() {
        val slot = Orbit.seasonSlot(Season.WINTER, ms(2026, 12, 10), s)
        assertEquals(LocalDate.of(2026, 12, 10), day(slot))
    }

    @Test fun outOfSeasonIdeaWaitsForItsSeason() {
        val slot = Orbit.seasonSlot(Season.SPRING, ms(2026, 12, 10), s)
        assertEquals(LocalDate.of(2027, 3, 1), day(slot))
        assertEquals(19, Instant.ofEpochMilli(slot).atZone(zone).hour)
    }

    @Test fun yearlySeasonalUpkeepWaitsForNextYear() {
        // Gutters, every fall: done in October, back next September.
        assertEquals(LocalDate.of(2027, 9, 1), day(Orbit.nextAfterDone(365, Season.FALL, ms(2026, 10, 20), s)))
        // Done a little early, in August: still next year's fall, not three weeks later.
        assertEquals(LocalDate.of(2027, 9, 1), day(Orbit.nextAfterDone(365, Season.FALL, ms(2026, 8, 10), s)))
    }

    @Test fun otherUpkeepComesBackAfterItsDays() {
        assertEquals(LocalDate.of(2027, 3, 10), day(Orbit.nextAfterDone(90, Season.NONE, ms(2026, 12, 10), s)))
        // A monthly job tied to a season still runs on its days.
        assertEquals(LocalDate.of(2027, 1, 9), day(Orbit.nextAfterDone(30, Season.SPRING, ms(2026, 12, 10), s)))
    }
}
