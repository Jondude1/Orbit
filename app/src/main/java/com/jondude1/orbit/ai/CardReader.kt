package com.jondude1.orbit.ai

import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Thought

/** What AI thinks a quick capture is. Shown to the person before anything changes. */
data class CardGuess(
    val title: String,
    val kind: Kind?,
    val place: String,
    val tags: List<String>,
)

/** Capture: turns a photo, sketch, voice note or link into a titled card with kind, place and tags. */
object CardReader {
    val system = """
        You tidy up a quick capture from someone's idea inbox. It may be a photo or sketch of
        something around their house, a few spoken words, or a shared link. Work out what the idea is.

        Reply with JSON only:
        {"title": "short plain title, under 60 characters",
         "kind": "HOUSE (a change to the home), BUILD (make something, often 3D printed), FIX (repair or upkeep), GEAR (something to buy), APP, PROJECT, THOUGHT or LEARN",
         "place": "room or area if you can tell, else empty",
         "tags": ["one or two words each, at most 4"]}
    """.trimIndent()

    fun prompt(t: Thought): String = buildString {
        appendLine("Their words: ${t.text.ifBlank { "(none, just the picture)" }}")
        if (t.place.isNotBlank()) appendLine("They said it goes: ${t.place}")
        if (t.photos.isNotEmpty()) appendLine("${t.photos.size} picture(s) attached.")
    }

    fun parse(text: String): CardGuess? {
        val o = Ai.jsonObjectIn(text) ?: return null
        val title = o.optString("title").trim().take(80)
        if (title.isEmpty()) return null
        val kindWord = o.optString("kind").trim().uppercase().substringBefore(' ')
        val tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optString(it).trim() } }
            .orEmpty().filter { it.isNotEmpty() }.take(4)
        return CardGuess(title, Kind.entries.firstOrNull { it.name == kindWord }, o.optString("place").trim(), tags)
    }

    /** Puts the guess on the card: the title becomes the first line, the old words stay below it. */
    fun apply(t: Thought, g: CardGuess, source: String): Thought {
        val text = when {
            t.text.isBlank() -> g.title
            t.title.equals(g.title, ignoreCase = true) -> t.text
            else -> g.title + "\n" + t.text
        }
        return t.copy(
            text = text,
            kind = g.kind ?: t.kind,
            place = t.place.ifBlank { g.place },
            tags = (t.tags + g.tags).distinctBy { it.lowercase() },
            aiSource = source,
        )
    }

    fun read(t: Thought, images: List<ByteArray>): Pair<CardGuess, String> {
        val answer = Ai.ask(system, prompt(t), images, maxTokens = 600, good = { parse(it) != null })
        return parse(answer.text)!! to answer.source
    }
}
