package com.jondude1.orbit.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractTest {
    @Test fun everyLineIsItsOwnNote() {
        val parts = Extract.split("garage shelf needs brackets\n\n- call the plumber\n2) solar panel quotes\n", perLine = true)
        assertEquals(listOf("Garage shelf needs brackets", "Call the plumber", "Solar panel quotes"), parts)
    }

    @Test fun oneNoteWhenLinesAreKeptTogether() {
        val parts = Extract.split("Shelf plan\nuse 2x4s\n  brackets every 16in  ", perLine = false)
        assertEquals(listOf("Shelf plan\nuse 2x4s\n  brackets every 16in"), parts)
    }

    @Test fun sayingNextNoteSplitsDictation() {
        val parts = Extract.split("buy brackets for the shelf next note ask Jenna about paint colors. New thought solar quotes", perLine = false)
        assertEquals(listOf("Buy brackets for the shelf", "Ask Jenna about paint colors.", "Solar quotes"), parts)
    }

    @Test fun boxesStayOnTheirLines() {
        val parts = Extract.split("- [ ] buy brackets\n[x] measure the wall", perLine = true)
        assertEquals(listOf("[ ] Buy brackets", "[x] Measure the wall"), parts)
    }

    @Test fun nothingButSpaceIsNothing() {
        assertTrue(Extract.split("  \n \n", perLine = true).isEmpty())
        assertTrue(Extract.split("", perLine = false).isEmpty())
    }

    @Test fun picksOutToDosInThePersonsWords() {
        val todos = Extract.todos(
            "I need to call the plumber about the leak. The shelf has to be level.\n" +
                "[ ] buy brackets\n[x] measure the wall\nShould I paint it blue?\nThe garage is cold",
        )
        assertEquals(
            listOf(
                NoteTodo("Measure the wall", done = true),
                NoteTodo("Buy brackets"),
                NoteTodo("Call the plumber about the leak"),
                NoteTodo("The shelf has to be level"),
            ).sortedBy { it.text },
            todos.sortedBy { it.text },
        )
    }

    @Test fun plainThoughtsHaveNoToDos() {
        assertTrue(Extract.todos("The garage is cold in the morning").isEmpty())
        assertTrue(Extract.todos("Could the lights fade at sunset?").isEmpty())
    }

    @Test fun ticksSurviveAnEditThatKeepsTheWording() {
        val old = listOf(NoteTodo("Buy brackets", done = true), NoteTodo("Call Sam"))
        val fresh = listOf(NoteTodo("Buy brackets"), NoteTodo("Call Sam"), NoteTodo("Order wood"))
        assertEquals(
            listOf(NoteTodo("Buy brackets", done = true), NoteTodo("Call Sam"), NoteTodo("Order wood")),
            Extract.keepDone(old, fresh),
        )
    }
}
