package com.jondude1.orbit.data

import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.data.db.OrbitDatabase
import com.jondude1.orbit.data.db.toThought
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PutToRestTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: OrbitDatabase

    @Before fun open() {
        db = OrbitDatabase.inMemory(ApplicationProvider.getApplicationContext())
        ThoughtStore.initWith(db.dao(), tmp.newFolder("files"))
    }

    @After fun close() {
        runBlocking { ThoughtStore.flush() }
        db.close()
    }

    private fun stored(id: Long) = runBlocking { ThoughtStore.flush(); db.dao().loadAll().map { it.toThought() }.single { it.id == id } }

    @Test fun doneKeepsTheReason() {
        val t = ThoughtStore.capture("Hang the shelf", Kind.HOUSE)
        ThoughtStore.putToRest(t.id, Status.DONE, "  Took an hour  ", now = 5000)
        val s = stored(t.id)
        assertEquals(Status.DONE, s.status)
        assertEquals("Took an hour", s.restNote)
        assertEquals(5000L, s.restedAt)
        assertFalse(s.isOpen)
    }

    @Test fun notHereIsItsOwnVerdict() {
        val t = ThoughtStore.capture("Hot tub on the deck", Kind.HOUSE)
        ThoughtStore.putToRest(t.id, Status.NOT_HERE, "Deck can't take the weight")
        val s = stored(t.id)
        assertEquals(Status.NOT_HERE, s.status)
        assertEquals("Deck can't take the weight", s.restNote)
    }

    @Test fun repeatingUpkeepComesBackInsteadOfClosing() {
        val t = ThoughtStore.capture("Change the furnace filter", Kind.FIX)
        ThoughtStore.setRepeat(t.id, 90)
        ThoughtStore.update(t.id) { it.copy(steps = listOf(Step(text = "Buy filter", done = true), Step(text = "Swap it", done = true))) }
        val now = System.currentTimeMillis()
        ThoughtStore.putToRest(t.id, Status.DONE, now = now)
        val s = stored(t.id)
        assertEquals(Status.ORBITING, s.status)
        assertEquals(now, s.lastDoneAt)
        assertTrue(s.surfaceAt > now + 80L * 24 * 60 * 60 * 1000)
        assertTrue(s.steps.none { it.done })
        assertTrue(s.isOpen)
        // Letting it go still closes it.
        ThoughtStore.putToRest(t.id, Status.RELEASED)
        assertEquals(Status.RELEASED, stored(t.id).status)
    }

    @Test fun aSeasonReschedulesOpenIdeas() {
        val t = ThoughtStore.capture("Plant a hedge", Kind.HOUSE)
        val now = System.currentTimeMillis()
        ThoughtStore.setSeason(t.id, Season.SPRING, now)
        val s = stored(t.id)
        assertEquals(Season.SPRING, s.season)
        assertEquals(Orbit.seasonSlot(Season.SPRING, now), s.surfaceAt)
        // A closed idea keeps its verdict.
        val done = ThoughtStore.capture("Paint the door", Kind.HOUSE)
        ThoughtStore.putToRest(done.id, Status.DONE)
        ThoughtStore.setSeason(done.id, Season.SUMMER, now)
        assertEquals(Status.DONE, stored(done.id).status)
    }

    @Test fun suggestionsAreKeptOrDropped() {
        val t = ThoughtStore.capture("Garage shelves", Kind.BUILD)
        fun withSuggestions() = ThoughtStore.update(t.id) {
            it.copy(
                parts = listOf(Part(name = "Mine"), Part(name = "AI's", suggested = true)),
                steps = listOf(Step(text = "AI step", suggested = true)),
            )
        }
        withSuggestions()
        ThoughtStore.dropSuggestions(t.id)
        assertEquals(listOf("Mine"), stored(t.id).parts.map { it.name })
        assertTrue(stored(t.id).steps.isEmpty())

        withSuggestions()
        assertEquals(2, stored(t.id).suggestionCount)
        ThoughtStore.acceptSuggestions(t.id)
        val s = stored(t.id)
        assertEquals(0, s.suggestionCount)
        assertEquals(listOf("Mine", "AI's"), s.parts.map { it.name })
    }

    @Test fun capturedPhotosArriveOnTheCard() {
        val m = Media(fileName = "a.jpg", createdAt = 1)
        val t = ThoughtStore.capture("Photo idea", Kind.HOUSE, photos = listOf(m))
        assertEquals(listOf(m), stored(t.id).photos)
    }

    @Test fun everyNewFieldSurvivesTheDatabaseAndABackup() {
        val t = ThoughtStore.capture("Porch light", Kind.HOUSE)
        ThoughtStore.update(t.id) {
            it.copy(
                tools = listOf("Drill"), toPrint = listOf("Bracket"), questions = listOf("Which bulb?"),
                aiSource = "Nexus · qwen", restNote = "why", restedAt = 9, season = Season.FALL,
                repeatDays = 365, lastDoneAt = 8, roomUid = "room-1", system = HouseSystem.SOLAR.name, author = "Jenna",
                parts = listOf(Part(name = "Bulb", suggested = true)),
                steps = listOf(Step(text = "Kill power", suggested = true)),
            )
        }
        val s = stored(t.id)
        assertEquals(ThoughtStore.get(t.id), s)
        // A backup carries everything but sync's own bookkeeping, which a restore sets afresh.
        assertEquals(s.copy(fieldTimes = emptyMap(), dirty = false), Thought.fromJson(JSONObject(s.toJson().toString())))
    }
}
