package com.jondude1.orbit.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ThoughtJsonTest {

    @Test fun readsAVersionOneThought() {
        val o = JSONObject(
            """{"id":1733860000000,"text":"Shelf over the desk\nfloating","kind":"PROJECT","spark":2,
            "status":"ORBITING","nextStep":"measure","notes":"oak","tags":["home","wood"],
            "createdAt":1,"updatedAt":2,"surfaceAt":3,"intervalDays":7,"surfacedCount":4,
            "lastSurfacedAt":5,"spec":"# Shelf","repoUrl":""}""",
        )
        val t = Thought.fromJson(o)
        assertEquals(1733860000000L, t.id)
        assertEquals("Shelf over the desk", t.title)
        assertEquals("floating", t.body)
        assertEquals(Kind.PROJECT, t.kind)
        assertEquals(Status.ORBITING, t.status)
        assertEquals(listOf("home", "wood"), t.tags)
        assertEquals(7, t.intervalDays)
        assertEquals(Size.SPARK, t.size)
        assertTrue(t.parts.isEmpty() && t.steps.isEmpty() && t.photos.isEmpty())
    }

    @Test fun unknownValuesFallBackSafely() {
        val t = Thought.fromJson(JSONObject("""{"id":9,"text":"x","kind":"SPACESHIP","status":"??","spark":9}"""))
        assertEquals(Kind.THOUGHT, t.kind)
        assertEquals(Status.INBOX, t.status)
        assertEquals(3, t.spark)
    }

    @Test fun physicalFieldsRoundTrip() {
        val t = Thought(
            id = 42, text = "Motion light in the hall", kind = Kind.HOUSE,
            createdAt = 1, updatedAt = 2, surfaceAt = 3,
            size = Size.EXPANDED, place = "Hallway",
            parts = listOf(Part(name = "Zigbee motion sensor", quantity = 1, costCents = 1999, costDate = 10, store = "Amazon")),
            steps = listOf(Step(text = "Find the router nearest the hall", done = true), Step(text = "Mount it")),
            photos = listOf(Media(fileName = "a.jpg", width = 10, height = 20, createdAt = 5)),
        )
        assertEquals(t, Thought.fromJson(JSONObject(t.toJson().toString())))
    }

    @Test fun physicalKindsAreMarked() {
        assertEquals(setOf(Kind.HOUSE, Kind.BUILD, Kind.FIX, Kind.GEAR), Kind.entries.filter { it.physical }.toSet())
    }

    @Test fun parseTakesBothBackupShapes() {
        val one = JSONObject().put("id", 1).put("text", "a")
        assertEquals(1, ThoughtStore.parse(JSONArray().put(one).toString()).size)
        assertEquals(1, ThoughtStore.parse(JSONObject().put("thoughts", JSONArray().put(one)).toString()).size)
        assertEquals(0, ThoughtStore.parse("  ").size)
    }
}
