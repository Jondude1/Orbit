package com.jondude1.orbit.data

import com.jondude1.orbit.ui.openCounts
import com.jondude1.orbit.ui.pinnedOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PinTest {
    private fun t(id: Long, tags: List<String> = emptyList(), kind: Kind = Kind.THOUGHT, status: Status = Status.ORBITING, updated: Long = id) =
        Thought(id = id, text = "Idea $id", kind = kind, status = status, tags = tags, createdAt = id, updatedAt = updated, surfaceAt = 0L)

    @Test fun pinIsAReservedTagThatStaysHidden() {
        val pinned = t(1, listOf("wood", "garage")).withPinned(true)
        assertTrue(pinned.pinned)
        assertEquals(listOf("wood", "garage"), pinned.visibleTags)
        assertEquals(listOf("wood", "garage", Thought.PIN_TAG), pinned.tags)
    }

    @Test fun pinningTwiceKeepsOnePinAndUnpinRemovesIt() {
        val twice = t(1, listOf("Pinned")).withPinned(true).withPinned(true)
        assertEquals(1, twice.tags.count { it.equals(Thought.PIN_TAG, ignoreCase = true) })
        val off = twice.withPinned(false)
        assertFalse(off.pinned)
        assertEquals(emptyList<String>(), off.tags)
    }

    @Test fun typingTagsKeepsThePinAndDropsBlanksAndATypedPin() {
        val edited = t(1).withPinned(true).withVisibleTags(" shelf , ,pinned, oak ".split(','))
        assertTrue(edited.pinned)
        assertEquals(listOf("shelf", "oak"), edited.visibleTags)

        val unpinned = t(2).withVisibleTags(listOf("pinned", "x"))
        assertFalse("typing the word doesn't pin", unpinned.pinned)
        assertEquals(listOf("x"), unpinned.tags)
    }

    @Test fun pinSurvivesJson() {
        val back = Thought.fromJson(t(5, listOf("a")).withPinned(true).toJson())
        assertTrue(back.pinned)
        assertEquals(listOf("a"), back.visibleTags)
    }

    @Test fun homeShowsOpenPinsNewestFirst() {
        val all = listOf(
            t(1, updated = 10).withPinned(true),
            t(2, updated = 30).withPinned(true),
            t(3, updated = 20),
            t(4, updated = 40, status = Status.DONE).withPinned(true),
        )
        assertEquals(listOf(2L, 1L), pinnedOf(all).map { it.id })
    }

    @Test fun folderCountsOnlyOpenIdeas() {
        val all = listOf(
            t(1, kind = Kind.HOUSE), t(2, kind = Kind.HOUSE), t(3, kind = Kind.FIX),
            t(4, kind = Kind.FIX, status = Status.RELEASED), t(5, kind = Kind.APP, status = Status.DONE),
        )
        assertEquals(mapOf(Kind.HOUSE to 2, Kind.FIX to 1), openCounts(all))
    }
}
