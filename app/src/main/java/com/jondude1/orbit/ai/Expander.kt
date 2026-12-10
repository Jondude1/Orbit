package com.jondude1.orbit.ai

import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Money
import com.jondude1.orbit.data.Part
import com.jondude1.orbit.data.Size
import com.jondude1.orbit.data.Step
import com.jondude1.orbit.data.Thought
import org.json.JSONArray
import org.json.JSONObject

/** What AI proposes for a physical idea. Nothing here is applied until it lands on the card as a suggestion. */
data class Expansion(
    val summary: String = "",
    val parts: List<Part> = emptyList(),
    val tools: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val toPrint: List<String> = emptyList(),
    val questions: List<String> = emptyList(),
    val size: Size? = null,
) {
    val useful: Boolean get() = parts.isNotEmpty() || steps.isNotEmpty()
}

/** Expand: turns a one-line physical idea into parts with rough cost, tools, steps and what to print. */
object Expander {
    val system = """
        You help a hands-on homeowner plan real-world projects around their house: home changes,
        things to build (they own a Kobra S1 3D printer and use it often), repairs and gear to buy.
        Given one idea, plan it practically. Prices are rough US estimates in dollars for one unit.
        If photos are attached, use what you can see in them.

        Reply with JSON only, no other text, in exactly this shape:
        {"summary": "one or two plain sentences on what it is and how it'd be done",
         "parts": [{"name": "Zigbee motion sensor", "quantity": 1, "each_usd": 20, "store": "Amazon"}],
         "tools": ["drill"],
         "steps": ["short imperative step"],
         "print": ["things worth 3D printing for it"],
         "questions": ["only what you can't know and they must decide"],
         "size": "EXPANDED or PROJECT"}

        Use PROJECT when it needs more than about 6 steps or a weekend; otherwise EXPANDED.
        Keep steps to at most 10, parts to the ones that matter, and don't repeat parts or steps
        already on the card.
    """.trimIndent()

    fun prompt(t: Thought): String = buildString {
        appendLine("Kind: ${t.kind.label}")
        appendLine("Idea: ${t.title}")
        if (t.body.isNotBlank()) appendLine("More: ${t.body}")
        if (t.place.isNotBlank()) appendLine("Where it goes: ${t.place}")
        if (t.notes.isNotBlank()) appendLine("Notes: ${t.notes}")
        if (t.parts.isNotEmpty()) appendLine("Parts already on the card: ${t.parts.joinToString { it.name }}")
        if (t.steps.isNotEmpty()) appendLine("Steps already on the card: ${t.steps.joinToString { it.text }}")
        if (t.tools.isNotEmpty()) appendLine("Tools already listed: ${t.tools.joinToString()}")
        if (t.kind == Kind.BUILD) appendLine("They'd like to 3D print what makes sense.")
    }

    fun parse(text: String): Expansion? {
        val o = Ai.jsonObjectIn(text) ?: return null
        fun strings(key: String): List<String> {
            val arr = o.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { arr.opt(it) }
                .map { if (it is JSONObject) it.optString("name", it.optString("text")) else it?.toString().orEmpty() }
                .map { it.trim() }.filter { it.isNotEmpty() }
        }
        val parts = (o.optJSONArray("parts") ?: JSONArray()).let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val p = arr.optJSONObject(i) ?: return@mapNotNull arr.optString(i).trim()
                    .takeIf { it.isNotEmpty() }?.let { Part(name = it) }
                val name = p.optString("name").trim()
                if (name.isEmpty()) return@mapNotNull null
                val each = when (val v = p.opt("each_usd") ?: p.opt("cost_usd") ?: p.opt("price")) {
                    is Number -> Money.parse(v.toString())
                    is String -> Money.parse(v)
                    else -> null
                }
                Part(
                    name = name,
                    quantity = p.optInt("quantity", 1).coerceIn(1, 999),
                    costCents = each,
                    store = p.optString("store").trim(),
                )
            }
        }
        return Expansion(
            summary = o.optString("summary").trim(),
            parts = parts,
            tools = strings("tools"),
            steps = strings("steps"),
            toPrint = strings("print"),
            questions = strings("questions"),
            size = when (o.optString("size").uppercase()) {
                "PROJECT" -> Size.PROJECT
                "EXPANDED" -> Size.EXPANDED
                else -> null
            },
        )
    }

    /**
     * Lays an expansion onto the card. New parts and steps come in marked as
     * suggestions; anything already there (by name) is left alone.
     */
    fun apply(t: Thought, e: Expansion, source: String, now: Long = System.currentTimeMillis()): Thought {
        val haveParts = t.parts.map { it.name.trim().lowercase() }.toSet()
        val haveSteps = t.steps.map { it.text.trim().lowercase() }.toSet()
        val newParts = e.parts.filter { it.name.trim().lowercase() !in haveParts }
            .distinctBy { it.name.trim().lowercase() }
            .map { it.copy(suggested = true, costDate = if (it.costCents != null) now else 0L) }
        val newSteps = e.steps.filter { it.trim().lowercase() !in haveSteps }
            .distinctBy { it.trim().lowercase() }
            .map { Step(text = it, suggested = true) }
        val grown = when {
            e.size == Size.PROJECT -> Size.PROJECT
            t.size == Size.SPARK -> Size.EXPANDED
            else -> t.size
        }
        return t.copy(
            parts = t.parts + newParts,
            steps = t.steps + newSteps,
            tools = (t.tools + e.tools).distinctBy { it.lowercase() },
            toPrint = (t.toPrint + e.toPrint).distinctBy { it.lowercase() },
            questions = e.questions,
            notes = if (t.notes.isBlank() && e.summary.isNotBlank()) e.summary else t.notes,
            size = if (t.size == Size.PROJECT) Size.PROJECT else grown,
            aiSource = source,
        )
    }

    /** Blocking. Asks Nexus first, Claude if Nexus's answer isn't usable. */
    fun expand(t: Thought, images: List<ByteArray>): Pair<Expansion, String> {
        val answer = Ai.ask(system, prompt(t), images, maxTokens = 2500, good = { parse(it)?.useful == true })
        return parse(answer.text)!! to answer.source
    }
}
