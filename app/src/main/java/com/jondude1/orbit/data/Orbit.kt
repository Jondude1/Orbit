package com.jondude1.orbit.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * The resurfacing rules. Thoughts only come back at a "good time": the review
 * slot the person picked (e.g. 7:30 PM on chosen days). Returns are spaced out
 * like flash cards: each "not now" pushes a thought further out, each
 * "this still excites me" pulls it closer.
 */
object Orbit {
    const val DAY = 24L * 60 * 60 * 1000
    private val ladder = listOf(1, 3, 7, 14, 30, 60, 90)
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun nextLonger(days: Int): Int = ladder.firstOrNull { it > days } ?: ladder.last()
    fun nextShorter(days: Int): Int = ladder.lastOrNull { it < days } ?: ladder.first()

    /** The first review slot at or after [from]. */
    fun slotAtOrAfter(from: Long, s: OrbitSettings = Settings.current): Long {
        val time = LocalTime.of(s.reviewHour, s.reviewMinute)
        val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(from), zone)
        var date = start.toLocalDate()
        repeat(15) {
            val candidate = date.atTime(time)
            if (date.dayOfWeek in s.days && !candidate.isBefore(start)) {
                return candidate.atZone(zone).toInstant().toEpochMilli()
            }
            date = date.plusDays(1)
        }
        return from + DAY
    }

    /** The review slot on the day [days] from now (or the next allowed day after it). */
    fun slotInDays(days: Int, now: Long = System.currentTimeMillis(), s: OrbitSettings = Settings.current): Long {
        // Counted from [now], not the clock, so a time given in the past (or in a test) lands where it should.
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(days.toLong())
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        return slotAtOrAfter(maxOf(dayStart, now), s)
    }

    enum class When(val label: String) {
        TONIGHT("Tonight"),
        TOMORROW("Tomorrow"),
        WEEKEND("This weekend"),
        NEXT_WEEK("Next week"),
        NEXT_MONTH("Next month"),
        LATER("In 3 months"),
    }

    /** Returns (surfaceAt, intervalDays) for a "bring it back…" choice. */
    fun at(w: When, now: Long = System.currentTimeMillis(), s: OrbitSettings = Settings.current): Pair<Long, Int> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = LocalTime.of(s.reviewHour, s.reviewMinute)
        fun ms(d: LocalDate, t: LocalTime = time) = d.atTime(t).atZone(zone).toInstant().toEpochMilli()
        return when (w) {
            When.TONIGHT -> {
                val tonight = ms(today)
                (if (tonight > now) tonight else now + 60 * 60 * 1000L) to 1
            }
            When.TOMORROW -> ms(today.plusDays(1)) to 1
            When.WEEKEND -> {
                var sat = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
                if (ms(sat, LocalTime.of(10, 0)) <= now) sat = sat.plusWeeks(1)
                ms(sat, LocalTime.of(10, 0)) to 7
            }
            When.NEXT_WEEK -> slotInDays(7, now, s) to 7
            When.NEXT_MONTH -> slotInDays(30, now, s) to 30
            When.LATER -> slotInDays(90, now, s) to 90
        }
    }

    // ---- Seasons and upkeep --------------------------------------------------

    /** The months a season covers (meteorological, northern hemisphere). */
    fun monthsOf(season: Season): Set<Int> =
        if (season == Season.NONE) emptySet() else (0..2).map { (season.startMonth - 1 + it) % 12 + 1 }.toSet()

    fun isIn(season: Season, date: LocalDate): Boolean = date.monthValue in monthsOf(season)

    /** The first day of [season] that comes after the season [date] is in (or after [date]). */
    fun nextSeasonStart(season: Season, date: LocalDate): LocalDate {
        require(season != Season.NONE)
        var start = LocalDate.of(date.year, season.startMonth, 1)
        while (!start.isAfter(date)) start = start.plusYears(1)
        return start
    }

    /**
     * When an idea tied to [season] should come back: the next review slot if
     * we're in that season now, otherwise the first slot when it starts.
     */
    fun seasonSlot(season: Season, now: Long = System.currentTimeMillis(), s: OrbitSettings = Settings.current): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (isIn(season, today)) return slotAtOrAfter(now, s)
        val start = nextSeasonStart(season, today).atStartOfDay(zone).toInstant().toEpochMilli()
        return slotAtOrAfter(start, s)
    }

    /**
     * When upkeep that was just done comes back: next year's season for a
     * yearly seasonal job (gutters every fall), otherwise [repeatDays] later.
     */
    fun nextAfterDone(repeatDays: Int, season: Season, now: Long = System.currentTimeMillis(), s: OrbitSettings = Settings.current): Long {
        if (season != Season.NONE && repeatDays >= 365) {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            // Look a few months ahead, so a job done during (or just before) its
            // season waits for next year's rather than coming straight back.
            val start = nextSeasonStart(season, today.plusMonths(3)).atStartOfDay(zone).toInstant().toEpochMilli()
            return slotAtOrAfter(start, s)
        }
        return slotInDays(repeatDays.coerceAtLeast(1), now, s)
    }

    // ---- Friendly time text -------------------------------------------------

    private val dayFmt = DateTimeFormatter.ofPattern("EEE, MMM d")
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

    fun whenText(millis: Long, now: Long = System.currentTimeMillis()): String {
        val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
        val today = LocalDate.now(zone)
        val days = ChronoUnit.DAYS.between(today, t.toLocalDate())
        val time = t.format(timeFmt)
        return when {
            millis <= now -> "now"
            days == 0L -> "today at $time"
            days == 1L -> "tomorrow at $time"
            days < 7 -> "${t.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }} at $time"
            else -> t.format(dayFmt)
        }
    }

    fun agoText(millis: Long, now: Long = System.currentTimeMillis()): String {
        val mins = (now - millis) / 60_000
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "${mins}m ago"
            mins < 60 * 24 -> "${mins / 60}h ago"
            mins < 60 * 24 * 2 -> "yesterday"
            mins < 60 * 24 * 30 -> "${mins / (60 * 24)} days ago"
            mins < 60 * 24 * 365 -> "${mins / (60 * 24 * 30)} months ago"
            else -> "over a year ago"
        }
    }

    fun slotTimeText(s: OrbitSettings): String = LocalTime.of(s.reviewHour, s.reviewMinute).format(timeFmt)
}
