package com.jondude1.orbit.ai

import com.jondude1.orbit.builder.AiProvider
import com.jondude1.orbit.builder.BuildConfigState
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Part
import com.jondude1.orbit.data.Size
import com.jondude1.orbit.data.Step
import com.jondude1.orbit.data.Thought
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AiTest {
    private val both = BuildConfigState(provider = AiProvider.CLAUDE, claudeKey = "k", localUrl = "http://nexus:11434", localModel = "qwen")
    private val nexusOnly = both.copy(claudeKey = "")
    private val claudeOnly = both.copy(localUrl = "")

    private fun thought(text: String = "Motion light in the hall", kind: Kind = Kind.HOUSE) =
        Thought(id = 1, text = text, kind = kind, createdAt = 0, updatedAt = 0, surfaceAt = 0)

    private val reply = """
        <think>Let me plan this.</think>
        ```json
        {"summary": "A plug-in motion light by the stairs.",
         "parts": [{"name": "Motion sensor", "quantity": 2, "each_usd": 19.99, "store": "Amazon"},
                   {"name": "LED strip", "each_usd": "$12.50"},
                   {"name": ""}, "Screws"],
         "tools": ["Drill", "drill"],
         "steps": ["Pick the spot", "Mount the sensor", "Pick the spot"],
         "print": ["Sensor bracket"],
         "questions": ["Hardwired or battery?"],
         "size": "project"}
        ```
    """.trimIndent()

    // ---- Who answers ---------------------------------------------------------

    @Test fun nexusIsAskedFirstThenClaude() {
        assertEquals(listOf(Ai.Brain.NEXUS, Ai.Brain.CLAUDE), Ai.plan(both))
        assertEquals(listOf(Ai.Brain.NEXUS), Ai.plan(nexusOnly))
        assertEquals(listOf(Ai.Brain.CLAUDE), Ai.plan(claudeOnly))
        assertEquals(emptyList<Ai.Brain>(), Ai.plan(BuildConfigState()))
    }

    @Test fun nexusAnswerIsUsedWhenGood() {
        val asked = mutableListOf<Ai.Brain>()
        val a = Ai.ask("s", "p", cfg = both, call = { b, _, _, _, _, _ -> asked += b; "fine" })
        assertEquals("fine", a.text)
        assertEquals("Nexus · qwen", a.source)
        assertEquals(listOf(Ai.Brain.NEXUS), asked)
    }

    @Test fun claudeStepsInWhenNexusFails() {
        val a = Ai.ask("s", "p", cfg = both, call = { b, _, _, _, _, _ ->
            if (b == Ai.Brain.NEXUS) throw java.io.IOException("Nexus is asleep") else "from claude"
        })
        assertEquals("from claude", a.text)
        assertEquals("Claude", a.source)
    }

    @Test fun claudeStepsInWhenNexusAnswerIsThin() {
        val a = Ai.ask("s", "p", cfg = both, good = { Expander.parse(it)?.useful == true }, call = { b, _, _, _, _, _ ->
            if (b == Ai.Brain.NEXUS) "{\"summary\": \"hmm\"}" else reply
        })
        assertEquals("Claude", a.source)
    }

    @Test fun noBrainSaysWhatToSetUp() {
        try {
            Ai.ask("s", "p", cfg = BuildConfigState(), call = { _, _, _, _, _, _ -> "x" })
            fail("expected AiUnavailable")
        } catch (e: AiUnavailable) {
            assertTrue(e.message!!.contains("Settings"))
        }
    }

    @Test fun everyFailureIsReported() {
        try {
            Ai.ask("s", "p", cfg = both, call = { b, _, _, _, _, _ -> throw java.io.IOException("down $b") })
            fail("expected AiUnavailable")
        } catch (e: AiUnavailable) {
            assertTrue(e.message!!.contains("down NEXUS"))
            assertTrue(e.message!!.contains("down CLAUDE"))
        }
    }

    // ---- Expand ---------------------------------------------------------------

    @Test fun expansionParsesLooseReplies() {
        val e = Expander.parse(Ai.clean(reply))!!
        assertEquals("A plug-in motion light by the stairs.", e.summary)
        assertEquals(listOf("Motion sensor", "LED strip", "Screws"), e.parts.map { it.name })
        assertEquals(2, e.parts[0].quantity)
        assertEquals(1999L, e.parts[0].costCents)
        assertEquals("Amazon", e.parts[0].store)
        assertEquals(1250L, e.parts[1].costCents)
        assertNull(e.parts[2].costCents)
        assertEquals(Size.PROJECT, e.size)
        assertEquals(listOf("Hardwired or battery?"), e.questions)
        assertTrue(e.useful)
    }

    @Test fun nonsenseIsNotAnExpansion() {
        assertNull(Expander.parse("Sorry, I can't help with that."))
        assertFalse(Expander.parse("{\"summary\": \"x\"}")!!.useful)
    }

    @Test fun expansionComesInAsSuggestions() {
        val start = thought().copy(
            parts = listOf(Part(name = "motion sensor", owned = true)),
            steps = listOf(Step(text = "Mount the sensor", done = true)),
            tools = listOf("Drill"),
        )
        val e = Expander.parse(Ai.clean(reply))!!
        val t = Expander.apply(start, e, "Claude", now = 1234L)

        // What was already there is untouched; the AI's duplicates are dropped.
        assertEquals(listOf("motion sensor", "LED strip", "Screws"), t.parts.map { it.name })
        assertFalse(t.parts[0].suggested)
        assertTrue(t.parts.drop(1).all { it.suggested })
        assertEquals(1234L, t.parts[1].costDate)
        assertEquals(0L, t.parts[2].costDate)
        assertEquals(listOf("Mount the sensor", "Pick the spot"), t.steps.map { it.text })
        assertTrue(t.steps[0].done && !t.steps[0].suggested)
        assertTrue(t.steps[1].suggested)
        assertEquals(listOf("Drill"), t.tools)
        assertEquals(listOf("Sensor bracket"), t.toPrint)
        assertEquals(Size.PROJECT, t.size)
        assertEquals("Claude", t.aiSource)
        assertEquals("A plug-in motion light by the stairs.", t.notes)
        assertEquals(3, t.suggestionCount)
    }

    @Test fun expandingAgainNeverShrinksTheCard() {
        val big = thought().copy(size = Size.PROJECT, notes = "my notes")
        val t = Expander.apply(big, Expansion(steps = listOf("x"), size = Size.EXPANDED), "Nexus · qwen")
        assertEquals(Size.PROJECT, t.size)
        assertEquals("my notes", t.notes)
        val spark = Expander.apply(thought(), Expansion(steps = listOf("x")), "Nexus · qwen")
        assertEquals(Size.EXPANDED, spark.size)
    }

    @Test fun promptCarriesWhatTheCardKnows() {
        val p = Expander.prompt(thought("Shelf for the printer\nsomething sturdy", Kind.BUILD).copy(place = "garage"))
        assertTrue(p.contains("Idea: Shelf for the printer"))
        assertTrue(p.contains("More: something sturdy"))
        assertTrue(p.contains("Where it goes: garage"))
        assertTrue(p.contains("3D print"))
    }

    // ---- Naming a photo -------------------------------------------------------

    @Test fun photoGuessBecomesTheTitle() {
        val g = CardReader.parse("""{"title": "Fix the loose stair rail", "kind": "FIX (repair)", "place": "stairs", "tags": ["safety", "rail"]}""")!!
        assertEquals(Kind.FIX, g.kind)
        val t = CardReader.apply(thought("Photo idea", Kind.THOUGHT), g, "Claude")
        assertEquals("Fix the loose stair rail\nPhoto idea", t.text)
        assertEquals(Kind.FIX, t.kind)
        assertEquals("stairs", t.place)
        assertEquals(listOf("safety", "rail"), t.tags)
        assertEquals("Claude", t.aiSource)
    }

    @Test fun photoGuessKeepsWhatYouAlreadySaid() {
        val g = CardReader.parse("""{"title": "Hall light", "kind": "NONSENSE", "place": "hall", "tags": []}""")!!
        assertNull(g.kind)
        val t = CardReader.apply(thought("Hall light", Kind.HOUSE).copy(place = "upstairs hall"), g, "Claude")
        assertEquals("Hall light", t.text)
        assertEquals(Kind.HOUSE, t.kind)
        assertEquals("upstairs hall", t.place)
        assertNull(CardReader.parse("""{"title": ""}"""))
    }
}
