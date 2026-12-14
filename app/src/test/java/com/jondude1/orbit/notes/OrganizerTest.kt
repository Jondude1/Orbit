package com.jondude1.orbit.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizerTest {
    private var clock = 1_000L
    private fun note(uid: String, text: String, topic: String = "", pinned: Boolean = false) =
        Note(uid = uid, text = text, createdAt = clock++, topicUid = topic, topicPinned = pinned)

    @Test fun twoNotesAboutTheSameThingStartATopic() {
        val notes = listOf(
            note("a", "Garage shelf metal brackets"),
            note("b", "Call mom on Sunday"),
            note("c", "Garage shelf wood"),
        )
        val plan = Organizer.plan(notes, emptyList(), emptyList(), now = 5_000)
        val topic = plan.newTopics.single()
        // Named after the seed note, so two devices sorting the same notes make the same topic.
        assertEquals("auto-a", topic.uid)
        assertEquals(mapOf("a" to "auto-a", "c" to "auto-a"), plan.moves)
        assertTrue(topic.name.contains("Garage", ignoreCase = true) || topic.name.contains("Shelf", ignoreCase = true))
        assertEquals(NameFrom.AUTO, topic.nameFrom)
    }

    @Test fun aNewNoteJoinsTheTopicItFits() {
        val topic = Topic(uid = "t1", name = "Solar", nameFrom = NameFrom.YOU, createdAt = 1)
        val notes = listOf(
            note("a", "Solar panel quotes from two installers", topic = "t1"),
            note("b", "Solar battery size for the panel setup"),
        )
        val plan = Organizer.plan(notes, listOf(topic), emptyList(), now = 5_000)
        assertEquals(mapOf("b" to "t1"), plan.moves)
        assertTrue(plan.newTopics.isEmpty())
        // A name the person chose is never changed.
        assertFalse("t1" in plan.renames)
    }

    @Test fun whereThePersonPutANoteIsLeftAlone() {
        val notes = listOf(
            note("a", "Garage shelf metal brackets"),
            note("b", "Garage shelf wood", pinned = true),
        )
        val plan = Organizer.plan(notes, emptyList(), emptyList(), now = 5_000)
        assertTrue(plan.moves.isEmpty())
        assertTrue(plan.newTopics.isEmpty())
    }

    @Test fun aRemovedTopicIsNotMadeAgain() {
        val removed = Topic(uid = "auto-a", name = "Garage", createdAt = 1, deletedAt = 2)
        val notes = listOf(
            note("a", "Garage shelf metal brackets"),
            note("c", "Garage shelf wood"),
        )
        val plan = Organizer.plan(notes, listOf(removed), emptyList(), now = 5_000)
        assertTrue(plan.newTopics.isEmpty())
        assertTrue(plan.moves.isEmpty())
    }

    @Test fun aNoteWaitsForATopicStillOnItsWay() {
        // Filed on another device into a topic this one hasn't received yet.
        val notes = listOf(note("a", "Garage shelf brackets", topic = "auto-x"), note("b", "Garage shelf wood"))
        val plan = Organizer.plan(notes, emptyList(), emptyList(), now = 5_000)
        assertFalse("a" in plan.moves)
    }

    @Test fun notesLinkToIdeasAboutTheSameThing() {
        val ideas = listOf(IdeaRef("i1", "Smart garage door opener with Zigbee"), IdeaRef("i2", "Pepper ghost hologram box"))
        val notes = listOf(
            note("a", "Zigbee relay for the garage door opener"),
            note("b", "Hologram box needs a bigger phone"),
        )
        val plan = Organizer.plan(notes, emptyList(), ideas, now = 5_000)
        assertEquals(listOf("i1"), plan.links["a"])
        assertEquals(listOf("i2"), plan.links["b"])
        // An idea the person unlinked stays unlinked.
        val unlinked = Organizer.plan(listOf(notes[0].copy(unlinkedUids = listOf("i1"))), emptyList(), ideas, now = 5_000)
        assertFalse("a" in unlinked.links)
    }

    @Test fun youngAutoTopicsGetRenamedAsTheyGrow() {
        val topic = Topic(uid = "auto-a", name = "Garage shelf needs metal", createdAt = 1)
        val notes = listOf(
            note("a", "Garage shelf metal brackets", topic = "auto-a"),
            note("b", "Garage shelf wood", topic = "auto-a"),
        )
        val plan = Organizer.plan(notes, listOf(topic), emptyList(), now = 5_000)
        val name = plan.renames["auto-a"]
        assertTrue("got $name", name != null && (name.contains("Garage") || name.contains("Shelf") || name.contains("shelf")))
    }

    @Test fun nameForPrefersSharedWords() {
        val texts = listOf("Solar battery size", "Solar panel quotes")
        val corpus = Corpus(texts)
        val v = texts.map { corpus.vec(it).unit() }.fold(Vec.EMPTY, Vec::plus)
        assertTrue(Organizer.nameFor(texts, v).startsWith("Solar"))
    }
}
