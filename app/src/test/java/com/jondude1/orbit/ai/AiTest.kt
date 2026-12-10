package com.jondude1.orbit.ai

import com.jondude1.orbit.builder.BuildConfigState
import com.jondude1.orbit.builder.HttpError
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Part
import com.jondude1.orbit.data.Size
import com.jondude1.orbit.data.Step
import com.jondude1.orbit.data.Thought
import org.json.JSONArray
import org.json.JSONObject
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
    private val hub = BuildConfigState(hubUrl = "http://nexus:8765/")

    private fun hubReply(text: String, model: String? = null) = JSONObject()
        .put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("role", "assistant").put("content", text))))
        .apply { if (model != null) put("model", model) }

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

    // ---- The Nexus hub -------------------------------------------------------

    @Test fun everythingGoesToTheHub() {
        assertEquals("http://nexus:8765/atlas/ask-claude", Ai.endpoint(hub))
        assertEquals("http://nexus:8765/atlas/ask-claude", Ai.endpoint(BuildConfigState(hubUrl = " http://nexus:8765/atlas/ask-claude ")))
        assertEquals("http://100.65.202.81:8765/atlas/ask-claude", Ai.endpoint(BuildConfigState()))
    }

    @Test fun requestIsOpenAiShaped() {
        var sentTo = ""
        var sent = JSONObject()
        val a = Ai.ask("sys", "plan it", images = listOf(byteArrayOf(1, 2, 3)), maxTokens = 99, cfg = hub, call = { url, body ->
            sentTo = url; sent = body; hubReply("fine", "hermes")
        })
        assertEquals("http://nexus:8765/atlas/ask-claude", sentTo)
        assertEquals(99, sent.getInt("max_tokens"))
        val messages = sent.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("sys", messages.getJSONObject(0).getString("content"))
        val parts = messages.getJSONObject(1).getJSONArray("content")
        assertEquals("plan it", parts.getJSONObject(0).getString("text"))
        assertTrue(parts.getJSONObject(1).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,"))
        assertFalse(sent.has("model"))
        assertEquals("fine", a.text)
        assertEquals("Nexus hub · hermes", a.source)
    }

    @Test fun noKeyOrTokenIsSent() {
        var sent = JSONObject()
        Ai.ask("s", "p", cfg = hub, call = { _, body -> sent = body; hubReply("ok") })
        val raw = sent.toString().lowercase()
        assertFalse(raw.contains("key"))
        assertFalse(raw.contains("token\""))
    }

    @Test fun replyWithoutAModelSaysTheHub() {
        assertEquals("Nexus hub", Ai.ask("s", "p", cfg = hub, call = { _, _ -> hubReply("ok") }).source)
    }

    @Test fun contentAsPartsIsRead() {
        val res = JSONObject().put("choices", JSONArray().put(JSONObject().put("message", JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "a")).put(JSONObject().put("type", "text").put("text", "b"))))))
        assertEquals("ab", Ai.parse(res).text)
        assertEquals("", Ai.parse(JSONObject()).text)
    }

    @Test fun photosAreDroppedWhenTheHubWontTakeThem() {
        val calls = mutableListOf<JSONObject>()
        val a = Ai.ask("s", "p", images = listOf(byteArrayOf(9)), cfg = hub, call = { _, body ->
            calls += body
            if (calls.size == 1) throw HttpError(413, "HTTP 413: too big") else hubReply("words only")
        })
        assertEquals("words only", a.text)
        assertEquals(2, calls.size)
        val second = calls[1].getJSONArray("messages").getJSONObject(1).get("content")
        assertTrue(second is String && second.contains("couldn't be sent"))
    }

    @Test fun nothingSetUpSaysWhatToDo() {
        assertUnavailable("Settings") { Ai.ask("s", "p", cfg = BuildConfigState(hubUrl = " "), call = { _, _ -> hubReply("x") }) }
    }

    @Test fun failuresComeBackAsPlainWords() {
        assertUnavailable("Tailscale") { Ai.ask("s", "p", cfg = hub, call = { _, _ -> throw java.net.ConnectException("refused") }) }
        assertUnavailable("Tailscale") { Ai.ask("s", "p", cfg = hub, call = { _, _ -> throw java.net.SocketTimeoutException("slow") }) }
        assertUnavailable("Neither Hermes nor the Nexus brain") { Ai.ask("s", "p", cfg = hub, call = { _, _ -> throw HttpError(503, "HTTP 503") }) }
        assertUnavailable("hub address") { Ai.ask("s", "p", cfg = hub, call = { _, _ -> throw HttpError(404, "HTTP 404") }) }
        assertUnavailable("too little") { Ai.ask("s", "p", cfg = hub, good = { false }, call = { _, _ -> hubReply("hmm") }) }
    }

    @Test fun thinAnswersDontCount() {
        assertUnavailable("too little") {
            Ai.ask("s", "p", cfg = hub, good = { Expander.parse(it)?.useful == true }, call = { _, _ -> hubReply("{\"summary\": \"hmm\"}") })
        }
        val ok = Ai.ask("s", "p", cfg = hub, good = { Expander.parse(it)?.useful == true }, call = { _, _ -> hubReply(reply) })
        assertTrue(Expander.parse(ok.text)!!.useful)
    }

    private fun assertUnavailable(says: String, block: () -> Unit) {
        try {
            block()
            fail("expected AiUnavailable")
        } catch (e: AiUnavailable) {
            assertTrue("\"${e.message}\" should mention $says", e.message!!.contains(says))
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
        val t = Expander.apply(big, Expansion(steps = listOf("x"), size = Size.EXPANDED), "Nexus hub")
        assertEquals(Size.PROJECT, t.size)
        assertEquals("my notes", t.notes)
        val spark = Expander.apply(thought(), Expansion(steps = listOf("x")), "Nexus hub")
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
