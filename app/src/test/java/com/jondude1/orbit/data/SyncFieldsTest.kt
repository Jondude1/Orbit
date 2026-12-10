package com.jondude1.orbit.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SyncFieldsTest {
    @Test fun stampMovesOnlyChangedFields() {
        val old = JSONObject().put("a", 1).put("b", "x")
        val new = JSONObject().put("a", 2).put("b", "x").put("c", true)
        val times = SyncFields.stamp(old, new, mapOf("a" to 10L, "b" to 10L), now = 50)
        assertEquals(mapOf("a" to 50L, "b" to 10L, "c" to 50L), times)
    }

    @Test fun newerRemoteFieldWinsAndOlderLoses() {
        val local = JSONObject().put("text", "mine").put("notes", "old")
        val remote = JSONObject().put("text", "theirs").put("notes", "new")
        val m = SyncFields.merge(local, mapOf("text" to 30L, "notes" to 10L), remote, mapOf("text" to 20L, "notes" to 40L))
        assertEquals("mine", m.fields.getString("text"))
        assertEquals("new", m.fields.getString("notes"))
        assertEquals(mapOf("text" to 30L, "notes" to 40L), m.times)
        assertTrue(m.changed)
    }

    @Test fun sameValueAndTimeIsNoChange() {
        val o = JSONObject().put("text", "same")
        val m = SyncFields.merge(o, mapOf("text" to 5L), JSONObject(o.toString()), mapOf("text" to 5L))
        assertFalse(m.changed)
        assertEquals(mapOf("text" to 5L), m.times)
    }

    @Test fun fieldsWeHaveNeverSeenAreTaken() {
        val m = SyncFields.merge(null, emptyMap(), JSONObject().put("name", "Hall"), mapOf("name" to 1L))
        assertEquals("Hall", m.fields.getString("name"))
        assertTrue(m.changed)
    }

    @Test fun timesSurviveTheDatabase() {
        val t = mapOf("a" to 1L, "b" to 1_765_000_000_000L)
        assertEquals(t, SyncFields.timesFromJson(SyncFields.timesToJson(t)))
        assertEquals(emptyMap<String, Long>(), SyncFields.timesFromJson("not json"))
    }
}
