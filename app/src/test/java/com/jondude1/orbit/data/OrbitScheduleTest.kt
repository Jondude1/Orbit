package com.jondude1.orbit.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class OrbitScheduleTest {
    private val zone = ZoneId.of("America/New_York")
    private lateinit var savedZone: TimeZone

    @Before fun setZone() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After fun restoreZone() = TimeZone.setDefault(savedZone)

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private fun local(millis: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)

    @Test fun ladderSpacesReturnsOut() {
        assertEquals(3, Orbit.nextLonger(1))
        assertEquals(7, Orbit.nextLonger(3))
        assertEquals(90, Orbit.nextLonger(60))
        assertEquals(90, Orbit.nextLonger(90))
        assertEquals(60, Orbit.nextShorter(90))
        assertEquals(1, Orbit.nextShorter(3))
        assertEquals(1, Orbit.nextShorter(1))
    }

    @Test fun slotIsTodayWhenStillAhead() {
        val s = OrbitSettings(reviewHour = 19, reviewMinute = 30)
        val slot = Orbit.slotAtOrAfter(ms(2026, 12, 10, 9, 0), s) // Thursday morning
        assertEquals(ms(2026, 12, 10, 19, 30), slot)
    }

    @Test fun slotRollsToTomorrowAfterTheTime() {
        val s = OrbitSettings(reviewHour = 19, reviewMinute = 30)
        val slot = Orbit.slotAtOrAfter(ms(2026, 12, 10, 20, 0), s)
        assertEquals(ms(2026, 12, 11, 19, 30), slot)
    }

    @Test fun slotSkipsDaysThatAreOff() {
        // Weekends only.
        val s = OrbitSettings(reviewHour = 10, reviewMinute = 0, reviewDays = setOf(6, 7))
        val slot = local(Orbit.slotAtOrAfter(ms(2026, 12, 10, 9, 0), s))
        assertEquals(DayOfWeek.SATURDAY, slot.dayOfWeek)
        assertEquals(12, slot.dayOfMonth)
        assertEquals(10, slot.hour)
    }

    @Test fun weekendChoiceLandsOnSaturdayMorning() {
        val s = OrbitSettings()
        val (at, interval) = Orbit.at(Orbit.When.WEEKEND, ms(2026, 12, 10, 12, 0), s)
        val t = local(at)
        assertEquals(DayOfWeek.SATURDAY, t.dayOfWeek)
        assertEquals(10, t.hour)
        assertEquals(7, interval)
    }

    @Test fun laterIsAboutThreeMonthsOut() {
        val now = System.currentTimeMillis()
        val (at, interval) = Orbit.at(Orbit.When.LATER, now, OrbitSettings())
        assertEquals(90, interval)
        assertTrue(at - now >= 89 * Orbit.DAY)
    }
}
